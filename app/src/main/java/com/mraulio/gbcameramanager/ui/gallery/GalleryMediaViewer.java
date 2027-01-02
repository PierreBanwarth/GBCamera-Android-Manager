package com.mraulio.gbcameramanager.ui.gallery;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.VideoView;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;

import androidx.appcompat.app.AlertDialog;
import androidx.media3.common.util.UnstableApi;

import com.canhub.cropper.CropImageView;
import com.google.android.material.slider.RangeSlider;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;
import com.mraulio.gbcameramanager.gbxcart.LiveCameraRecording;
import com.mraulio.gbcameramanager.gbxcart.LiveRawVideoRenderer;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.GbcPalette;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import com.mraulio.gbcameramanager.utils.AppTask;
import com.mraulio.gbcameramanager.utils.Utils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;

@UnstableApi
final class GalleryMediaViewer {
    interface Listener {
        void onPhotoReady(GbcImage image, View editor, ImageView preview);
        void onExtractVideo(LiveVideoLibrary.Video video, long timeUs);
        void onDeletePhoto(GbcImage image, Runnable success, DeleteFailure failure);
        void onDeleteMedia(GalleryTimeline.Item item, Runnable success, DeleteFailure failure);
        void onShowGrid();
    }

    interface DeleteFailure {
        void onFailure(Throwable error);
    }

    private final Activity activity;
    private final List<GalleryTimeline.Item> items;
    private final Listener listener;
    private final View root;
    private final ImageView imageView;
    private final ImageView neighborView;
    private final VideoView videoView;
    private final ProgressBar progressBar;
    private final TextView titleView;
    private final View photoToolsScroll;
    private final ViewGroup photoTools;
    private final View mediaActions;
    private final View extractButton;
    private final View recolorButton;
    private final View playButton;
    private final View editButton;
    private final View shareButton;
    private final View publishButton;
    private final View gridButton;
    private final View cameraButton;
    private final View closeEditorButton;
    private final View deleteButton;
    private final CropImageView cropView;
    private final View saveCropButton;
    private final GallerySwipeFrameLayout mediaContainer;
    private final View videoEditor;
    private final RangeSlider trimRange;
    private final TextView trimLabel;
    private final Spinner speedSpinner;
    private final CheckBox removeAudio;
    private final View videoSaveButton;
    private final Handler playbackHandler = new Handler(Looper.getMainLooper());
    private final float[] speeds = {0.5f, 0.75f, 1f, 1.5f, 2f, 5f, 10f};
    private MediaController videoController;
    private MediaPlayer videoPlayer;
    private VideoEditExport videoExport;
    private int videoDurationMs;
    private int videoRestorePositionMs;
    private final Runnable enforceTrim = new Runnable() {
        @Override public void run() {
            if (!editing || currentItem() == null || !currentItem().isVideo()) return;
            if (videoView.isPlaying() && videoView.getCurrentPosition() >= trimEndMs()) {
                videoView.pause();
                videoView.seekTo(trimStartMs());
            }
            playbackHandler.postDelayed(this, 100);
        }
    };
    private boolean editing;
    private boolean busy;
    private int currentIndex;
    private int renderGeneration;
    private Bitmap previousPreview;
    private Bitmap nextPreview;
    private float swipeOffset;
    private ValueAnimator swipeAnimator;

    GalleryMediaViewer(Activity activity, View root, List<GalleryTimeline.Item> items,
                       int initialIndex, Listener listener) {
        this.activity = activity;
        this.root = root;
        this.items = new ArrayList<>(items);
        this.currentIndex = initialIndex;
        this.listener = listener;

        titleView = root.findViewById(R.id.tvGalleryViewerTitle);
        imageView = root.findViewById(R.id.galleryViewerImage);
        neighborView = root.findViewById(R.id.galleryViewerNeighbor);
        videoView = root.findViewById(R.id.galleryViewerVideo);
        progressBar = root.findViewById(R.id.galleryViewerProgress);
        photoToolsScroll = root.findViewById(R.id.galleryViewerPhotoToolsScroll);
        photoTools = root.findViewById(R.id.galleryViewerPhotoTools);
        mediaActions = root.findViewById(R.id.galleryViewerMediaActions);
        extractButton = root.findViewById(R.id.btnGalleryVideoExtract);
        recolorButton = root.findViewById(R.id.btnGalleryVideoRecolor);
        recolorButton.setOnClickListener(view -> showRecolorDialog());
        playButton = root.findViewById(R.id.btnGalleryPlayVideo);
        editButton = root.findViewById(R.id.btnGalleryViewerEdit);
        shareButton = root.findViewById(R.id.btnGalleryViewerShare);
        publishButton = root.findViewById(R.id.btnGalleryViewerPublish);
        gridButton = root.findViewById(R.id.btnGalleryViewerGrid);
        cameraButton = root.findViewById(R.id.btnGalleryViewerCamera);
        closeEditorButton = root.findViewById(R.id.btnGalleryViewerCloseEditor);
        deleteButton = root.findViewById(R.id.btnGalleryViewerDelete);
        cropView = root.findViewById(R.id.galleryViewerCrop);
        saveCropButton = root.findViewById(R.id.btnGallerySaveCrop);
        videoEditor = root.findViewById(R.id.galleryVideoEditor);
        trimRange = root.findViewById(R.id.videoTrimRange);
        trimLabel = root.findViewById(R.id.videoTrimLabel);
        speedSpinner = root.findViewById(R.id.videoSpeed);
        removeAudio = root.findViewById(R.id.videoRemoveAudio);
        videoSaveButton = root.findViewById(R.id.btnGalleryVideoSave);
        ArrayAdapter<String> speedAdapter = new ArrayAdapter<>(activity,
                R.layout.gallery_video_speed_selected,
                new String[]{"0.5×", "0.75×", "1×", "1.5×", "2×", "5×", "10×"});
        speedAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        speedSpinner.setAdapter(speedAdapter);
        speedSpinner.setSelection(2);
        speedSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (editing && currentItem() != null && currentItem().isVideo()) applyPreviewSpeed();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        trimRange.addOnChangeListener((slider, value, fromUser) -> {
            if (!fromUser || videoDurationMs <= 0) return;
            updateTrimLabel();
            videoView.pause();
            int position = Math.round(value * videoDurationMs / 1000f);
            videoView.seekTo(Math.min(position, Math.max(trimStartMs(), trimEndMs() - 1)));
        });
        videoSaveButton.setOnClickListener(view -> saveVideoCopy());

        gridButton.setOnClickListener(view -> {
            hideForGrid();
            listener.onShowGrid();
        });
        closeEditorButton.setOnClickListener(view -> closeEditor());
        editButton.setOnClickListener(view -> openEditor());
        shareButton.setOnClickListener(view -> shareCurrentMedia());
        publishButton.setOnClickListener(view -> showPublishDialog());
        deleteButton.setOnClickListener(view -> confirmDelete());
        saveCropButton.setOnClickListener(view -> saveCrop());
        extractButton.setOnClickListener(view -> {
            GalleryTimeline.Item item = currentItem();
            if (item != null && item.isVideo()) {
                int position = videoView.getCurrentPosition();
                videoView.pause();
                listener.onExtractVideo(item.video, position * 1000L);
            }
        });
        playButton.setOnClickListener(view -> {
            videoView.start();
            playButton.setVisibility(GONE);
        });

        mediaContainer = root.findViewById(R.id.galleryViewerMediaContainer);
        mediaContainer.setOnSwipeListener(new GallerySwipeFrameLayout.OnSwipeListener() {
            @Override
            public void onSwipeLeft() {
                finishSwipe(currentIndex + 1);
            }

            @Override
            public void onSwipeRight() {
                finishSwipe(currentIndex - 1);
            }

            @Override
            public void onSwipeMove(float deltaX) {
                if (!editing && !busy && swipeAnimator == null) {
                    boolean hasNeighbor = deltaX < 0 ? currentIndex + 1 < items.size() : currentIndex > 0;
                    updateSwipe(hasNeighbor ? deltaX : deltaX * 0.2f);
                }
            }

            @Override
            public void onSwipeCancel() {
                animateSwipe(0f, -1);
            }
        });
    }

    void show() {
        root.setVisibility(VISIBLE);
        showMedia(currentIndex);
    }

    void hideForGrid() {
        renderGeneration++;
        resetSwipe();
        if (videoExport != null) {
            videoExport.cancel();
            videoExport = null;
        }
        if (editing) {
            busy = false;
            closeEditor();
        }
        videoView.stopPlayback();
        videoPlayer = null;
        root.setVisibility(GONE);
    }

    private void showMedia(int index) {
        if (index < 0 || index >= items.size()) return;
        Bitmap preview = index == currentIndex - 1 ? previousPreview
                : index == currentIndex + 1 ? nextPreview : null;
        resetSwipe();
        currentIndex = index;
        int generation = ++renderGeneration;
        previousPreview = null;
        nextPreview = null;
        loadNeighborPreview(index - 1, generation);
        loadNeighborPreview(index + 1, generation);
        GalleryTimeline.Item item = currentItem();
        videoView.stopPlayback();
        videoPlayer = null;
        videoView.setVisibility(GONE);
        playButton.setVisibility(GONE);
        if (preview != null && !preview.isRecycled()) {
            imageView.setImageBitmap(preview);
            imageView.setVisibility(VISIBLE);
        } else {
            imageView.setVisibility(GONE);
        }
        imageView.setMaxHeight(Integer.MAX_VALUE);
        imageView.setOnClickListener(null);
        imageView.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        photoTools.removeAllViews();
        photoToolsScroll.setVisibility(GONE);
        mediaActions.setVisibility(VISIBLE);
        editButton.setVisibility(GONE);
        deleteButton.setVisibility(VISIBLE);
        publishButton.setVisibility(GONE);
        shareButton.setEnabled(item.image == null);
        progressBar.setVisibility(GONE);
        titleView.setVisibility(GONE);
        extractButton.setVisibility(GONE);
        String name = item.isVideo() ? item.video.name
                : item.isPanoramaImage() ? activity.getString(R.string.panorama_gallery_badge)
                : item.image.getName();
        titleView.setText(activity.getString(R.string.gallery_viewer_position,
                index + 1, items.size(), name == null ? "" : name));

        if (item.isVideo()) {
            showVideo(item.video, generation);
        } else {
            showImage(item, generation);
        }
    }

    private void loadNeighborPreview(int index, int generation) {
        if (index < 0 || index >= items.size()) return;
        GalleryTimeline.Item item = items.get(index);
        Context context = activity.getApplicationContext();
        new AppTask<Void, Void, Bitmap>() {
            @Override protected Bitmap doInBackground(Void... params) {
                if (item.isVideo()) return GalleryFragment.loadVideoThumbnail(context, item.video.uri);
                if (item.isPanoramaImage()) {
                    return GalleryFragment.loadPanoramaThumbnail(context, Uri.parse(item.panoramaUri));
                }
                Bitmap bitmap = Utils.imageBitmapCache.get(item.image.getHashCode());
                if (bitmap == null || bitmap.isRecycled()) {
                    bitmap = GalleryUtils.loadBitmap(item.image);
                }
                return bitmap == null ? null : Utils.rotateBitmap(bitmap, item.image);
            }

            @Override protected void onPostExecute(Bitmap bitmap) {
                if (generation != renderGeneration || root.getVisibility() != VISIBLE) return;
                if (index < currentIndex) previousPreview = bitmap;
                else nextPreview = bitmap;
                if (swipeOffset != 0f) updateSwipe(swipeOffset);
            }

            @Override protected void onError(Throwable error) {
                Log.w("GalleryMediaViewer", "Could not load neighboring media preview", error);
            }
        }.execute();
    }

    private void updateSwipe(float offset) {
        int width = mediaContainer.getWidth();
        if (width <= 0) return;
        float distance = width + 16f * activity.getResources().getDisplayMetrics().density;
        swipeOffset = Math.max(-distance, Math.min(distance, offset));
        imageView.setTranslationX(swipeOffset);
        videoView.setTranslationX(swipeOffset);
        playButton.setTranslationX(swipeOffset);
        boolean hasNeighbor = offset < 0 ? currentIndex + 1 < items.size() : currentIndex > 0;
        Bitmap preview = offset < 0 ? nextPreview : previousPreview;
        if (offset != 0 && hasNeighbor && preview != null && !preview.isRecycled()) {
            neighborView.setImageBitmap(preview);
            neighborView.setTranslationX(swipeOffset + (offset < 0 ? distance : -distance));
            neighborView.setVisibility(VISIBLE);
        } else {
            neighborView.setVisibility(GONE);
        }
    }

    private void finishSwipe(int targetIndex) {
        if (editing || busy || swipeAnimator != null) return;
        if (targetIndex < 0 || targetIndex >= items.size()) {
            animateSwipe(0f, -1);
            return;
        }
        float distance = mediaContainer.getWidth() + 16f * activity.getResources().getDisplayMetrics().density;
        animateSwipe(targetIndex > currentIndex ? -distance : distance, targetIndex);
    }

    private void animateSwipe(float target, int targetIndex) {
        if (swipeAnimator != null) return;
        ValueAnimator animator = ValueAnimator.ofFloat(swipeOffset, target);
        swipeAnimator = animator;
        animator.setDuration(180);
        animator.addUpdateListener(value -> updateSwipe((Float) value.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator animation) { cancelled = true; }
            @Override public void onAnimationEnd(Animator animation) {
                if (swipeAnimator == animator) swipeAnimator = null;
                if (cancelled) return;
                if (targetIndex >= 0) showMedia(targetIndex);
                else resetSwipe();
            }
        });
        animator.start();
    }

    private void resetSwipe() {
        if (swipeAnimator != null) {
            swipeAnimator.cancel();
            swipeAnimator = null;
        }
        swipeOffset = 0f;
        imageView.setTranslationX(0f);
        videoView.setTranslationX(0f);
        playButton.setTranslationX(0f);
        neighborView.setTranslationX(0f);
        neighborView.setVisibility(GONE);
        neighborView.setImageDrawable(null);
    }

    private void showVideo(LiveVideoLibrary.Video video, int generation) {
        videoView.setVisibility(VISIBLE);
        videoView.setMediaController(null);
        videoView.setOnClickListener(view -> {
            if (!editing && videoView.isPlaying()) {
                videoView.pause();
                playButton.setVisibility(VISIBLE);
            }
        });
        videoView.setOnErrorListener((player, what, extra) -> {
            Log.e("GalleryMediaViewer", "Video playback failed: " + video.name + " (" + what + "/" + extra + ")");
            Utils.toast(activity, activity.getString(R.string.live_videos_open_error,
                    "MediaPlayer " + what + "/" + extra));
            return true;
        });
        videoView.setOnPreparedListener(player -> {
            if (generation != renderGeneration || root.getVisibility() != VISIBLE) return;
            videoPlayer = player;
            imageView.setVisibility(GONE);
            videoDurationMs = videoView.getDuration();
            player.seekTo(editing ? videoRestorePositionMs : 1);
            editButton.setVisibility(VISIBLE);
            // Posts v2: a live video publishes as a one-video post from
            // the viewer too (same endpoint and guards as the grid path).
            publishButton.setVisibility(VISIBLE);
            if (editing) {
                videoView.setMediaController(videoController);
                applyPreviewSpeed();
            } else {
                playButton.setVisibility(VISIBLE);
            }
        });
        videoView.setOnCompletionListener(player -> {
            if (generation == renderGeneration && root.getVisibility() == VISIBLE && !editing) {
                playButton.setVisibility(VISIBLE);
            }
        });
        videoView.setVideoURI(video.uri);
    }

    private void showImage(GalleryTimeline.Item item, int generation) {
        progressBar.setVisibility(VISIBLE);
        new AppTask<Void, Void, Bitmap>() {
            @Override
            protected Bitmap doInBackground(Void... params) {
                if (item.image != null) {
                    Bitmap bitmap = Utils.imageBitmapCache.get(item.image.getHashCode());
                    if (bitmap == null || bitmap.isRecycled()) {
                        bitmap = GalleryUtils.loadBitmap(item.image);
                        if (bitmap == null) throw new IllegalStateException("Image data is unavailable");
                        Utils.imageBitmapCache.put(item.image.getHashCode(), bitmap);
                    }
                    return Utils.rotateBitmap(bitmap, item.image);
                }
                try (InputStream input = activity.getContentResolver()
                        .openInputStream(Uri.parse(item.panoramaUri))) {
                    if (input == null) throw new IllegalStateException("Panorama file is unavailable");
                    Bitmap bitmap = BitmapFactory.decodeStream(input);
                    if (bitmap == null) throw new IllegalStateException("Panorama image could not be decoded");
                    return bitmap;
                } catch (Exception error) {
                    throw new IllegalStateException(error);
                }
            }

            @Override
            protected void onPostExecute(Bitmap bitmap) {
                if (root.getVisibility() != VISIBLE || generation != renderGeneration) return;
                progressBar.setVisibility(GONE);
                imageView.setImageBitmap(bitmap);
                imageView.setVisibility(VISIBLE);
                if (item.image != null || item.isPanoramaImage()) {
                    editButton.setVisibility(VISIBLE);
                }
                if (item.image != null) {
                    shareButton.setEnabled(true);
                    publishButton.setVisibility(VISIBLE);
                }
            }

            @Override
            protected void onError(Throwable error) {
                if (root.getVisibility() != VISIBLE || generation != renderGeneration) return;
                progressBar.setVisibility(GONE);
                Log.e("GalleryMediaViewer", "Could not load gallery media", error);
                Throwable cause = error.getCause() == null ? error : error.getCause();
                Utils.toast(activity, activity.getString(R.string.gallery_viewer_load_error,
                        cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage()));
            }
        }.execute();
    }

    private void openEditor() {
        if (swipeAnimator != null) return;
        GalleryTimeline.Item item = currentItem();
        if (item == null) return;
        if (item.isVideo()) {
            if (videoDurationMs <= 0) {
                Utils.toast(activity, activity.getString(R.string.gallery_video_range_error));
                return;
            }
            playButton.setVisibility(GONE);
            videoController = new MediaController(activity);
            videoController.setAnchorView(videoView);
            videoView.setMediaController(videoController);
            trimRange.setValues(0f, 1000f);
            speedSpinner.setSelection(2);
            removeAudio.setChecked(false);
            updateTrimLabel();
            videoEditor.setVisibility(VISIBLE);
            videoView.requestFocus();
            videoController.show(0);
            recolorButton.setVisibility(GONE);
            checkRawArchive(item);
        } else if (imageView.getVisibility() != VISIBLE) {
            return;
        } else if (item.isPanoramaImage()) {
            if (!(imageView.getDrawable() instanceof BitmapDrawable)) return;
            Bitmap original = ((BitmapDrawable) imageView.getDrawable()).getBitmap();
            Bitmap copy = original.copy(Bitmap.Config.ARGB_8888, false);
            if (copy == null) {
                Utils.toast(activity, activity.getString(R.string.gallery_crop_error, "Could not copy image"));
                return;
            }
            cropView.setImageBitmap(copy);
            cropView.setVisibility(VISIBLE);
            imageView.setVisibility(GONE);
            saveCropButton.setVisibility(VISIBLE);
        } else if (item.image != null) {
            View editor = LayoutInflater.from(activity).inflate(
                    R.layout.image_main_dialog, photoTools, false);
            photoTools.addView(editor);
            listener.onPhotoReady(item.image, editor, imageView);
            imageView.setOnClickListener(null);
            imageView.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            photoToolsScroll.setVisibility(VISIBLE);
        } else return;
        editing = true;
        mediaContainer.setSwipeEnabled(false);
        gridButton.setVisibility(GONE);
        cameraButton.setVisibility(GONE);
        closeEditorButton.setVisibility(VISIBLE);
        titleView.setText(R.string.gallery_viewer_edit);
        mediaActions.setVisibility(GONE);
        if (item.isVideo()) {
            applyPreviewSpeed();
            playbackHandler.post(enforceTrim);
        }
    }

    boolean closeEditor() {
        if (busy) return true;
        if (!editing) return false;
        editing = false;
        mediaContainer.setSwipeEnabled(true);
        if (currentItem().isPanoramaImage()) {
            cropView.setVisibility(GONE);
            cropView.clearImage();
            imageView.setVisibility(VISIBLE);
            saveCropButton.setVisibility(GONE);
        }
        if (currentItem().isVideo()) {
            playbackHandler.removeCallbacks(enforceTrim);
            videoView.pause();
            if (videoController != null) videoController.hide();
            videoController = null;
            videoView.setMediaController(null);
            videoEditor.setVisibility(GONE);
            try {
                if (videoPlayer != null) videoPlayer.setPlaybackParams(new PlaybackParams().setSpeed(1f));
                videoView.pause();
            } catch (IllegalStateException | IllegalArgumentException error) {
                Log.w("GalleryMediaViewer", "Could not reset playback speed", error);
            }
            playButton.setVisibility(VISIBLE);
        }
        photoToolsScroll.setVisibility(GONE);
        photoTools.removeAllViews();
        Utils.sortPalettes();
        gridButton.setVisibility(VISIBLE);
        cameraButton.setVisibility(VISIBLE);
        closeEditorButton.setVisibility(GONE);
        mediaActions.setVisibility(VISIBLE);
        GalleryTimeline.Item item = currentItem();
        String name = item.isVideo() ? item.video.name
                : item.isPanoramaImage() ? activity.getString(R.string.panorama_gallery_badge)
                : item.image.getName();
        titleView.setText(activity.getString(R.string.gallery_viewer_position,
                currentIndex + 1, items.size(), name == null ? "" : name));
        return true;
    }

    /** Shows the recolor action only when the video has a raw capture archive. */
    private void checkRawArchive(GalleryTimeline.Item item) {
        Context appContext = activity.getApplicationContext();
        int generation = renderGeneration;
        new AppTask<Void, Void, Uri>() {
            @Override
            protected Uri doInBackground(Void... params) {
                return LiveVideoLibrary.findRawArchive(appContext, item.video.name);
            }

            @Override
            protected void onPostExecute(Uri uri) {
                if (!editing || root.getVisibility() != VISIBLE || generation != renderGeneration) return;
                if (currentItem() != item || uri == null) return;
                recolorButton.setVisibility(VISIBLE);
            }

            @Override
            protected void onError(Throwable error) {
                Log.w("GalleryMediaViewer", "Could not look up the raw archive of " + item.video.name, error);
            }
        }.execute();
    }

    private void showRecolorDialog() {
        GalleryTimeline.Item item = currentItem();
        if (busy || item == null || !item.isVideo()) return;
        Utils.sortPalettes();
        List<GbcPalette> palettes = new ArrayList<>(Utils.sortedPalettes);
        if (palettes.isEmpty()) {
            Utils.toast(activity, activity.getString(R.string.live_camera_no_palettes));
            return;
        }
        String[] names = new String[palettes.size()];
        for (int index = 0; index < palettes.size(); index++) {
            String name = palettes.get(index).getPaletteName();
            names[index] = name == null || name.isEmpty()
                    ? palettes.get(index).getPaletteId() : name;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.live_video_recolor_title)
                .setItems(names, (dialog, which) -> startRecolor(item, palettes.get(which)))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void startRecolor(GalleryTimeline.Item item, GbcPalette palette) {
        videoRestorePositionMs = videoView.getCurrentPosition();
        videoView.stopPlayback();
        videoPlayer = null;
        if (videoController != null) videoController.hide();
        busy = true;
        videoEditor.setVisibility(GONE);
        progressBar.setVisibility(VISIBLE);
        titleView.setText(R.string.live_video_recolor_progress);
        titleView.setVisibility(VISIBLE);
        Context appContext = activity.getApplicationContext();
        GBxCartCommands.LivePalette livePalette =
                new GBxCartCommands.LivePalette(palette.getPaletteId(), palette.getPaletteColorsInt());
        // Telemetry: identify the palette used for the recolor
        String recolorPaletteId = palette.getPaletteId() == null ? null
                : palette.getPaletteId().length() > 60 ? palette.getPaletteId().substring(0, 60) : palette.getPaletteId();
        int generation = renderGeneration;
        new AppTask<Void, Void, String>() {
            @Override
            protected String doInBackground(Void... params) {
                File archive = null;
                File output = null;
                try {
                    archive = File.createTempFile("gbcamera-raw-", ".gbcamraw", appContext.getCacheDir());
                    try (InputStream input = appContext.getContentResolver()
                            .openInputStream(LiveVideoLibrary.findRawArchive(appContext, item.video.name));
                         FileOutputStream copy = new FileOutputStream(archive)) {
                        if (input == null) throw new IOException("Raw archive is unavailable");
                        byte[] buffer = new byte[8192];
                        int count;
                        while ((count = input.read(buffer)) != -1) copy.write(buffer, 0, count);
                    }
                    output = File.createTempFile("gbcamera-recolor-", ".mp4", appContext.getCacheDir());
                    LiveRawVideoRenderer.render(archive, output, livePalette);
                    String name = "GBCamera_Live_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT)
                            .format(new Date()) + "_recolor_" + UUID.randomUUID().toString()
                            .substring(0, 8) + ".mp4";
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        try (FileInputStream saved = new FileInputStream(output)) {
                            Utils.saveLiveVideoToDeviceGallery(appContext, saved, name);
                        }
                        return Environment.DIRECTORY_MOVIES + "/GBCamera Manager/" + name;
                    }
                    File directory = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
                    if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) {
                        throw new IOException("Video directory is unavailable");
                    }
                    File destination = new File(directory, name);
                    try (FileInputStream saved = new FileInputStream(output);
                         FileOutputStream export = new FileOutputStream(destination)) {
                        byte[] buffer = new byte[8192];
                        int count;
                        while ((count = saved.read(buffer)) != -1) export.write(buffer, 0, count);
                    }
                    return destination.getAbsolutePath();
                } catch (IOException error) {
                    throw new IllegalStateException(error);
                } finally {
                    if (archive != null && !archive.delete()) {
                        Log.w("GalleryMediaViewer", "Could not delete temporary raw archive " + archive);
                    }
                    if (output != null && !output.delete()) {
                        Log.w("GalleryMediaViewer", "Could not delete temporary video " + output);
                    }
                }
            }

            @Override
            protected void onPostExecute(String location) {
                busy = false;
                JSONObject recolorPayload = new JSONObject();
                try {
                    recolorPayload.put("palette_id", recolorPaletteId);
                    recolorPayload.put("success", true);
                } catch (JSONException ignored) {
                }
                Telemetry.record("live_video_recolored", recolorPayload);
                if (root.getVisibility() != VISIBLE || generation != renderGeneration) return;
                progressBar.setVisibility(GONE);
                titleView.setVisibility(GONE);
                appContext.sendBroadcast(new Intent(LiveCameraRecording.ACTION_VIDEO_SAVED)
                        .setPackage(appContext.getPackageName()));
                Utils.toast(activity, activity.getString(R.string.live_video_recolor_saved, location));
                closeEditor();
            }

            @Override
            protected void onError(Throwable error) {
                busy = false;
                JSONObject recolorFailPayload = new JSONObject();
                try {
                    recolorFailPayload.put("palette_id", recolorPaletteId);
                    recolorFailPayload.put("success", false);
                } catch (JSONException ignored) {
                }
                Telemetry.record("live_video_recolored", recolorFailPayload);
                Log.e("GalleryMediaViewer", "Video recolor failed", error);
                if (root.getVisibility() != VISIBLE || generation != renderGeneration) return;
                progressBar.setVisibility(GONE);
                titleView.setVisibility(GONE);
                titleView.setText(R.string.gallery_viewer_edit);
                videoEditor.setVisibility(VISIBLE);
                showVideo(item.video, generation);
                Throwable cause = error.getCause() == null ? error : error.getCause();
                Utils.toast(activity, activity.getString(R.string.live_video_recolor_error,
                        cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage()));
            }
        }.execute();
    }

    private int trimStartMs() {
        return Math.round(trimRange.getValues().get(0) * videoDurationMs / 1000f);
    }

    private int trimEndMs() {
        return Math.round(trimRange.getValues().get(1) * videoDurationMs / 1000f);
    }

    private void updateTrimLabel() {
        trimLabel.setText(activity.getString(R.string.gallery_video_trim_label,
                formatTime(trimStartMs()), formatTime(trimEndMs()), formatTime(videoDurationMs)));
    }

    private static String formatTime(int milliseconds) {
        int seconds = milliseconds / 1000;
        return String.format(Locale.getDefault(), "%d:%02d.%01d",
                seconds / 60, seconds % 60, (milliseconds % 1000) / 100);
    }

    private void applyPreviewSpeed() {
        boolean playing = videoView.isPlaying();
        try {
            if (videoPlayer == null) return;
            videoPlayer.setPlaybackParams(new PlaybackParams().setSpeed(speeds[speedSpinner.getSelectedItemPosition()]));
            if (!playing) videoView.pause();
        } catch (IllegalStateException | IllegalArgumentException error) {
            Log.e("GalleryMediaViewer", "Could not change preview speed", error);
            Utils.toast(activity, activity.getString(R.string.gallery_video_preview_speed_error));
        }
    }

    private void saveVideoCopy() {
        GalleryTimeline.Item item = currentItem();
        if (busy || item == null || !item.isVideo()) return;
        int start = trimStartMs();
        int end = trimEndMs();
        if (end <= start) {
            Utils.toast(activity, activity.getString(R.string.gallery_video_range_error));
            return;
        }
        videoRestorePositionMs = videoView.getCurrentPosition();
        videoView.stopPlayback();
        videoPlayer = null;
        if (videoController != null) videoController.hide();
        busy = true;
        videoEditor.setVisibility(GONE);
        progressBar.setVisibility(VISIBLE);
        titleView.setText(R.string.gallery_video_saving);
        titleView.setVisibility(VISIBLE);
        int generation = renderGeneration;
        // Telemetry: capture the export settings actually used
        float exportSpeed = speeds[speedSpinner.getSelectedItemPosition()];
        boolean exportRemoveAudio = removeAudio.isChecked();
        videoExport = new VideoEditExport(activity, new VideoEditExport.Listener() {
            @Override public void onSaved(String location) {
                videoExport = null;
                busy = false;
                JSONObject videoEditPayload = new JSONObject();
                try {
                    videoEditPayload.put("trim_start_ms", start);
                    videoEditPayload.put("trim_end_ms", end);
                    videoEditPayload.put("speed", exportSpeed);
                    videoEditPayload.put("remove_audio", exportRemoveAudio);
                    videoEditPayload.put("success", true);
                } catch (JSONException ignored) {
                }
                Telemetry.record("live_video_edit_saved", videoEditPayload);
                if (root.getVisibility() != VISIBLE || generation != renderGeneration) return;
                progressBar.setVisibility(GONE);
                titleView.setVisibility(GONE);
                Utils.toast(activity, activity.getString(R.string.gallery_video_saved, location));
                closeEditor();
                showMedia(currentIndex);
            }
            @Override public void onError(Throwable error) {
                videoExport = null;
                busy = false;
                JSONObject videoEditFailPayload = new JSONObject();
                try {
                    videoEditFailPayload.put("trim_start_ms", start);
                    videoEditFailPayload.put("trim_end_ms", end);
                    videoEditFailPayload.put("speed", exportSpeed);
                    videoEditFailPayload.put("remove_audio", exportRemoveAudio);
                    videoEditFailPayload.put("success", false);
                } catch (JSONException ignored) {
                }
                Telemetry.record("live_video_edit_saved", videoEditFailPayload);
                Log.e("GalleryMediaViewer", "Video export failed", error);
                if (root.getVisibility() != VISIBLE || generation != renderGeneration) return;
                progressBar.setVisibility(GONE);
                titleView.setVisibility(GONE);
                titleView.setText(R.string.gallery_viewer_edit);
                videoEditor.setVisibility(VISIBLE);
                showVideo(item.video, generation);
                Utils.toast(activity, activity.getString(R.string.gallery_video_export_error,
                        error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
            }
        });
        try {
            videoExport.start(item.video.uri, start, end, speeds[speedSpinner.getSelectedItemPosition()],
                    removeAudio.isChecked());
        } catch (IOException | RuntimeException error) {
            videoExport = null;
            busy = false;
            progressBar.setVisibility(GONE);
            titleView.setVisibility(GONE);
            titleView.setText(R.string.gallery_viewer_edit);
            videoEditor.setVisibility(VISIBLE);
            showVideo(item.video, generation);
            Log.e("GalleryMediaViewer", "Could not start video export", error);
            Utils.toast(activity, activity.getString(R.string.gallery_video_export_error,
                    error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        }
    }

    private void saveCrop() {
        if (busy) return;
        Bitmap cropped = cropView.getCroppedImage();
        if (cropped == null) {
            Utils.toast(activity, activity.getString(R.string.gallery_crop_error, "No crop selected"));
            return;
        }
        Bitmap export = cropped.copy(Bitmap.Config.ARGB_8888, false);
        if (export == null) {
            Utils.toast(activity, activity.getString(R.string.gallery_crop_error, "Could not copy image"));
            return;
        }
        busy = true;
        saveCropButton.setEnabled(false);
        cropView.setEnabled(false);
        int generation = renderGeneration;
        Context context = activity.getApplicationContext();
        new AppTask<Void, Void, String>() {
            @Override
            protected String doInBackground(Void... params) {
                try {
                    return LiveVideoFrameExporter.savePngCopy(context, export, "GBCamera_Panorama_Crop_");
                } catch (java.io.IOException error) {
                    throw new IllegalStateException(error);
                } finally {
                    export.recycle();
                }
            }

            @Override
            protected void onPostExecute(String location) {
                busy = false;
                saveCropButton.setEnabled(true);
                cropView.setEnabled(true);
                JSONObject cropPayload = new JSONObject();
                try {
                    cropPayload.put("success", true);
                } catch (JSONException ignored) {
                }
                Telemetry.record("panorama_crop_saved", cropPayload);
                if (root.getVisibility() != VISIBLE || generation != renderGeneration) return;
                Utils.toast(activity, activity.getString(R.string.gallery_crop_saved, location));
                closeEditor();
            }

            @Override
            protected void onError(Throwable error) {
                busy = false;
                saveCropButton.setEnabled(true);
                cropView.setEnabled(true);
                JSONObject cropFailPayload = new JSONObject();
                try {
                    cropFailPayload.put("success", false);
                } catch (JSONException ignored) {
                }
                Telemetry.record("panorama_crop_saved", cropFailPayload);
                Log.e("GalleryMediaViewer", "Could not save cropped panorama", error);
                if (root.getVisibility() == VISIBLE && generation == renderGeneration) {
                    Throwable cause = error.getCause() == null ? error : error.getCause();
                    Utils.toast(activity, activity.getString(R.string.gallery_crop_error, cause.getMessage()));
                }
            }
        }.execute();
    }

    private void confirmDelete() {
        GalleryTimeline.Item item = currentItem();
        if (busy || item == null) return;
        new AlertDialog.Builder(activity, R.style.DestructiveAlertDialog)
                .setMessage(item.image != null ? R.string.gallery_delete_photo_confirm
                        : R.string.gallery_delete_media_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    busy = true;
                    mediaActions.setVisibility(GONE);
                    gridButton.setEnabled(false);
                    cameraButton.setEnabled(false);
                    Runnable success = () -> {
                        busy = false;
                        gridButton.setEnabled(true);
                        cameraButton.setEnabled(true);
                        int removedIndex = items.indexOf(item);
                        if (removedIndex < 0) return;
                        items.remove(removedIndex);
                        if (root.getVisibility() != VISIBLE) return;
                        if (items.isEmpty()) {
                            hideForGrid();
                            listener.onShowGrid();
                        } else {
                            showMedia(Math.min(removedIndex, items.size() - 1));
                        }
                    };
                    DeleteFailure failure = error -> {
                        busy = false;
                        gridButton.setEnabled(true);
                        cameraButton.setEnabled(true);
                        if (root.getVisibility() != VISIBLE) return;
                        mediaActions.setVisibility(VISIBLE);
                        Utils.toast(activity, activity.getString(item.image != null
                                        ? R.string.gallery_delete_photo_error : R.string.gallery_delete_media_error,
                                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
                    };
                    // Telemetry: deletion launched from the viewer
                    JSONObject viewerDeletePayload = new JSONObject();
                    try {
                        viewerDeletePayload.put("media_type", item.image != null ? "photo"
                                : item.isVideo() ? "video" : "panorama");
                        viewerDeletePayload.put("success", true);
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("gallery_viewer_media_deleted", viewerDeletePayload);
                    if (item.image != null) listener.onDeletePhoto(item.image, success, failure);
                    else listener.onDeleteMedia(item, success, failure);
                }).show();
    }

    private void showPublishDialog() {
        GalleryTimeline.Item item = currentItem();
        if (item == null || (item.image == null && !item.isVideo())) return;
        View dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_publish_gallery, null);
        EditText titleInput = dialogView.findViewById(R.id.editPublishTitle);
        EditText pseudoInput = dialogView.findViewById(R.id.editPublishPseudo);
        pseudoInput.setText(PublishedPhotosStore.loadDisplayName(activity));
        Telemetry.record("gallery_publish_opened", null);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.gallery_publish_title)
                .setView(dialogView)
                .setPositiveButton(R.string.gallery_publish_button, (dialog, which) -> {
                    String pseudo = GalleryPublisher.normalizeDisplayName(pseudoInput.getText().toString());
                    // Persist the voluntary pseudo only when the user actually publishes.
                    PublishedPhotosStore.saveDisplayName(activity, pseudo);
                    String title = titleInput.getText().toString();
                    if (item.isVideo()) {
                        // Posts v2: a one-video post via the posts endpoint,
                        // same guards and legacy fallback as the grid path.
                        publishVideoPost(item.video, title, pseudo);
                        return;
                    }
                    Utils.toast(activity, activity.getString(R.string.gallery_publish_progress));
                    GalleryPublisher.publish(activity, item.image, title, pseudo,
                            new GalleryPublisher.Listener() {
                                @Override
                                public void onPublished(String id, String deleteToken, boolean isPost) {
                                    if (root.getVisibility() != VISIBLE) return;
                                    // Posts v2: one photo publishes as a one-item
                                    // post (post share page), with automatic
                                    // fallback to the legacy photo page.
                                    showPublishedDialog(isPost
                                            ? GalleryPostPublisher.postPageUrl(id)
                                            : GalleryPublisher.photoPageUrl(id));
                                }

                                @Override
                                public void onPublished(String photoId, String deleteToken) {
                                    if (root.getVisibility() != VISIBLE) return;
                                    showPublishedDialog(GalleryPublisher.photoPageUrl(photoId));
                                }

                                @Override
                                public void onFailure(String message) {
                                    if (root.getVisibility() != VISIBLE) return;
                                    Utils.toast(activity, activity.getString(R.string.gallery_publish_failed,
                                            message == null ? "" : message));
                                }
                            });
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /**
     * Publishes one live video from the viewer as a one-video community
     * post (posts v2): the client-side size guard runs before any upload,
     * then {@link GalleryBatchPublisher#publishSelection} builds the
     * media, re-checks the post limits and POSTs to /api/gallery/posts.
     * An older collector (404, no posts endpoint) cannot take videos and
     * the per-item failure is reported; the legacy fallback stays
     * photo-only.
     */
    private void publishVideoPost(LiveVideoLibrary.Video video, String rawTitle, String pseudo) {
        final String title = GalleryPublisher.normalizeTitle(rawTitle);
        long size = GalleryPostPublisher.uriSizeBytes(activity, video.uri);
        if (size > GalleryPostPublisher.MAX_VIDEO_BYTES) {
            Utils.toast(activity, activity.getString(R.string.gallery_publish_video_too_large,
                    video.name == null ? "" : video.name));
            return;
        }
        Utils.toast(activity, activity.getString(R.string.gallery_publish_progress));
        final StringBuilder failure = new StringBuilder();
        GalleryBatchPublisher.publishSelection(activity, new ArrayList<>(),
                Collections.singletonList(video), title, pseudo,
                new GalleryBatchPublisher.SelectionListener() {
                    @Override
                    public void onPostPublished(String postId, String deleteToken) {
                        // Record the post so "My photos" can share and above
                        // all DELETE it (the token is shown once).
                        PublishedPhotosStore.add(activity, new PublishedPhotosStore.Entry(
                                postId, title, pseudo, deleteToken,
                                PublishedPhotosStore.Entry.KIND_POST, System.currentTimeMillis()));
                        JSONObject payload = new JSONObject();
                        try {
                            payload.put("count", 1);
                            payload.put("video_count", 1);
                            payload.put("mode", "post");
                            payload.put("success", true);
                        } catch (JSONException ignored) {
                        }
                        Telemetry.record("gallery_publish_batch", payload);
                        if (root.getVisibility() != VISIBLE) return;
                        showPublishedDialog(GalleryPostPublisher.postPageUrl(postId));
                    }

                    @Override
                    public void onItemDone(int done, int total, String itemName,
                                           String photoId, String errorMessage) {
                        // Legacy fallback: a video cannot be published
                        // through the old single-photo API.
                        if (errorMessage != null) failure.append(itemName == null ? "" : itemName)
                                .append(" — ").append(errorMessage);
                    }

                    @Override
                    public void onFinished(int published, int failed) {
                        if (root.getVisibility() != VISIBLE) return;
                        Utils.toast(activity, activity.getString(R.string.gallery_publish_failed,
                                failure.length() > 0 ? failure.toString()
                                        : activity.getString(R.string.gallery_publish_video_legacy)));
                    }

                    @Override
                    public void onFailure(String message) {
                        if (root.getVisibility() != VISIBLE) return;
                        Utils.toast(activity, activity.getString(R.string.gallery_publish_failed,
                                message == null ? "" : message));
                    }
                });
    }

    /**
     * Success dialog after a publish: view the photo online, share its
     * public link, or dismiss. The delete token is already stored by
     * GalleryPublisher (PublishedPhotosStore) and is never shown.
     */
    private void showPublishedDialog(String url) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.gallery_publish_success)
                .setPositiveButton(R.string.gallery_publish_view_online, (dialog, which) -> {
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (ActivityNotFoundException | SecurityException error) {
                        Log.e("GalleryMediaViewer", "Could not open published photo page", error);
                        Utils.toast(activity, activity.getString(R.string.gallery_publish_open_error,
                                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
                    }
                })
                .setNegativeButton(R.string.gallery_publish_share_link, (dialog, which) -> {
                    Intent intent = new Intent(Intent.ACTION_SEND);
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_TEXT, activity.getString(R.string.gallery_publish_share_text)
                            + " " + url);
                    try {
                        activity.startActivity(Intent.createChooser(intent, activity.getString(R.string.share)));
                    } catch (ActivityNotFoundException | SecurityException error) {
                        Log.e("GalleryMediaViewer", "Could not share published photo link", error);
                        Utils.toast(activity, activity.getString(R.string.gallery_publish_open_error,
                                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
                    }
                })
                .setNeutralButton(R.string.gallery_publish_dismiss, null)
                .show();
    }

    private void shareCurrentMedia() {
        GalleryTimeline.Item item = currentItem();
        if (item == null) return;
        if (item.image != null) {
            GalleryUtils.showExportOptionsDialog(activity, activity,
                    java.util.Collections.singletonList(item.image), false, true);
            return;
        }
        Uri uri = item.isVideo() ? item.video.uri : Uri.parse(item.panoramaUri);
        String mimeType = item.isVideo() ? "video/mp4" : "image/png";
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(mimeType);
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        JSONObject rawSharePayload = new JSONObject();
        try {
            rawSharePayload.put("media_type", item.isVideo() ? "video" : "panorama");
            rawSharePayload.put("mime", mimeType);
        } catch (JSONException ignored) {
        }
        Telemetry.record("gallery_media_shared_raw", rawSharePayload);
        try {
            activity.startActivity(Intent.createChooser(intent, activity.getString(R.string.share)));
        } catch (ActivityNotFoundException | SecurityException error) {
            Log.e("GalleryMediaViewer", "Could not share gallery media", error);
            Utils.toast(activity, activity.getString(R.string.gallery_viewer_share_error,
                    error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        }
    }

    private GalleryTimeline.Item currentItem() {
        return currentIndex >= 0 && currentIndex < items.size() ? items.get(currentIndex) : null;
    }
}
