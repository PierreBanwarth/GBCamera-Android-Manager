package com.mraulio.gbcameramanager.ui.gallery;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.checkFilterPass;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.fusionBitmap;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.paletteChanger;
import static com.mraulio.gbcameramanager.utils.StaticValues.dateLocale;
import static com.mraulio.gbcameramanager.utils.StaticValues.exportSize;
import static com.mraulio.gbcameramanager.utils.StaticValues.exportSquare;
import static com.mraulio.gbcameramanager.utils.StaticValues.filterByDate;
import static com.mraulio.gbcameramanager.utils.StaticValues.showEditMenuButton;
import static com.mraulio.gbcameramanager.gbxcart.GBxCartConstants.BAUDRATE;
import static com.mraulio.gbcameramanager.ui.gallery.CollageMaker.addPadding;
import static com.mraulio.gbcameramanager.ui.gallery.CollageMaker.applyBorderToIV;
import static com.mraulio.gbcameramanager.ui.gallery.CollageMaker.createCollage;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.averageImages;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.encodeData;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.frameChange;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.makeSquareImage;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.mediaScanner;

import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.showFilterDialog;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.sortImages;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.sortByDate;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.sortByTitle;

import static com.mraulio.gbcameramanager.ui.gallery.PaperUtils.paperDialog;
import static com.mraulio.gbcameramanager.utils.StaticValues.showGbStorage;
import static com.mraulio.gbcameramanager.utils.Utils.gbcImagesList;
import static com.mraulio.gbcameramanager.utils.Utils.getHiddenTags;
import static com.mraulio.gbcameramanager.utils.Utils.getSelectedTags;
import static com.mraulio.gbcameramanager.utils.Utils.imageBitmapCache;
import static com.mraulio.gbcameramanager.utils.Utils.retrieveTags;
import static com.mraulio.gbcameramanager.utils.Utils.rotateBitmap;
import static com.mraulio.gbcameramanager.utils.Utils.showNotification;
import static com.mraulio.gbcameramanager.utils.Utils.sortPalettes;
import static com.mraulio.gbcameramanager.utils.Utils.tagsHash;
import static com.mraulio.gbcameramanager.utils.Utils.toast;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;

import android.graphics.Color;
import android.graphics.Matrix;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaMetadataRetriever;

import android.os.Bundle;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.util.Log;
import android.util.Size;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.RadioButton;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.PopupMenu;
import androidx.activity.OnBackPressedCallback;
import androidx.fragment.app.Fragment;
import androidx.core.content.ContextCompat;
import androidx.navigation.fragment.NavHostFragment;
import androidx.media3.common.util.UnstableApi;

import com.flask.colorpicker.ColorPickerView;
import com.flask.colorpicker.builder.ColorPickerClickListener;
import com.flask.colorpicker.builder.ColorPickerDialogBuilder;
import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;
import com.hoho.android.usbserial.util.SerialInputOutputManager;
import com.mraulio.gbcameramanager.MainActivity;
import com.mraulio.gbcameramanager.gbxcart.LiveCameraRecording;
import com.mraulio.gbcameramanager.sessions.CaptureSessionManager;
import com.mraulio.gbcameramanager.sessions.CaptureSessionManager.CaptureSession;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import com.mraulio.gbcameramanager.ui.gbstorage.GbStorageSyncManager;
import com.mraulio.gbcameramanager.ui.usbserial.PrintOverArduino;
import com.mraulio.gbcameramanager.utils.AnimatedGifEncoder;
import com.mraulio.gbcameramanager.utils.AppTask;
import com.mraulio.gbcameramanager.utils.DiskCache;
import com.mraulio.gbcameramanager.utils.HorizontalNumberPicker;
import com.mraulio.gbcameramanager.utils.LoadingDialog;
import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.TouchImageView;
import com.mraulio.gbcameramanager.utils.Utils;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.PanoramaFrame;
import com.mraulio.gbcameramanager.model.PanoramaSession;

import org.json.JSONException;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


import pl.droidsonroids.gif.GifDrawable;

@UnstableApi // uses GalleryMediaViewer, which is media3-unstable
public class GalleryFragment extends Fragment implements SerialInputOutputManager.Listener {
    public static final String ARG_OPEN_LATEST_MEDIA = "openLatestMedia";
    private int liveVideoLoadGeneration;
    private boolean openLatestMediaRequested;
    private boolean galleryPhotosReady;
    private boolean galleryVideosReady;
    private View galleryGridContent;
    private View galleryFloatingControls;
    private View galleryViewerRoot;
    private GalleryMediaViewer galleryMediaViewer;
    private OnBackPressedCallback galleryViewerBackCallback;
    private static GalleryFragment activeGallery;
    private static List<LiveVideoLibrary.Video> liveVideos = new ArrayList<>();
    private static List<GalleryTimeline.Item> galleryTimeline = new ArrayList<>();
    private static List<PanoramaSession> panoramaSessions = new ArrayList<>();
    private static List<PanoramaFrame> panoramaFrames = new ArrayList<>();
    private static HashSet<String> panoramaSourceMediaIds = new HashSet<>();
    private static int galleryLoadGeneration;
    private static int galleryPreparationGeneration;
    private static final ExecutorService galleryThumbnailExecutor = Executors.newSingleThreadExecutor();
    private static final HashSet<String> loadingThumbnailKeys = new HashSet<>();
    private static final LruCache<String, Bitmap> liveVideoThumbnailCache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private final BroadcastReceiver liveVideoSavedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (getView() != null) loadLiveVideoLibrary();
        }
    };
    private static final String MP4_MIME_TYPE = MediaFormat.MIMETYPE_VIDEO_AVC;
    private static final long MP4_CODEC_TIMEOUT_US = 10_000L;
    private static final int MAX_GIF_EXPORT_FRAMES = 200;
    private static final int MAX_ANIMATION_PREVIEW_FRAMES = 60;
    static UsbManager manager = MainActivity.manager;
    SerialInputOutputManager usbIoManager;
    static UsbDeviceConnection connection;
    static UsbSerialPort port = null;
    public static GridView gridView;
    static LoadingDialog loadDialog;
    static SharedPreferences.Editor editor = StaticValues.sharedPreferences.edit();
    static HashSet<String> selectedFilterTags = new HashSet<>();
    static HashSet<String> hiddenFilterTags = new HashSet<>();
    public static List<GbcImage> filteredGbcImages = Collections.synchronizedList(new ArrayList<>());
    static boolean updatingFromChangeImage = false;
    static List<Integer> selectedImages = new ArrayList<>();
    /** Live videos selected in multi-select mode (posts v2): parallel to
     * selectedImages, which keeps photo indexes for the other batch tools. */
    static List<LiveVideoLibrary.Video> selectedVideos = new ArrayList<>();
    static int itemsPerPage = StaticValues.imagesPage;
    static int startIndex = 0;
    static int endIndex = 0;
    static Activity galleryActivity;
    public static int currentPage;
    static int lastPage = 0;
    public static TextView tvResponseBytes;
    static boolean crop = false;
    boolean showPalettes = true;
    public static boolean showInfo = false;
    boolean keepFrame = false;
    public static CustomGridViewAdapterImage customGridViewAdapterImage;
    static List<Bitmap> imagesForPage;
    static List<GbcImage> gbcImagesForPage;
    public static TextView tv;
        private TextView activeCaptureSessionLabel;
    DisplayMetrics displayMetrics;
    public static DiskCache diskCache;

    public static synchronized DiskCache getDiskCache(Context context) {
        if (diskCache == null) {
            diskCache = new DiskCache(context.getApplicationContext());
        }
        return diskCache;
    }

    public static boolean[] selectionMode = {false};
    static boolean alreadyMultiSelect = false;
    static AlertDialog deleteDialog;

    public GalleryFragment() {
    }

    @Override
    public void onStart() {
        super.onStart();
        ((MainActivity) requireActivity()).setGalleryAppearance(true);
        ContextCompat.registerReceiver(requireContext(), liveVideoSavedReceiver,
                new IntentFilter(LiveCameraRecording.ACTION_VIDEO_SAVED), ContextCompat.RECEIVER_NOT_EXPORTED);
        if (getView() != null) {
            if (MainActivity.doneLoading) updateFromMain(requireContext());
            loadLiveVideoLibrary();
        }
    }

    @Override
    public void onStop() {
        requireContext().unregisterReceiver(liveVideoSavedReceiver);
        ((MainActivity) requireActivity()).setGalleryAppearance(false);
        super.onStop();
    }

    public View onCreateView(@NonNull LayoutInflater inflater,
                             ViewGroup container, Bundle savedInstanceState) {
        galleryActivity = getActivity();

        sortPalettes();
        StaticValues.currentFragment = StaticValues.CURRENT_FRAGMENT.GALLERY;
        View view = inflater.inflate(R.layout.fragment_gallery, container, false);
        activeGallery = this;
        openLatestMediaRequested = getArguments() != null
                && getArguments().getBoolean(ARG_OPEN_LATEST_MEDIA, false);
        MainActivity.pressBack = true;
        displayMetrics = new DisplayMetrics();
        getActivity().getWindowManager().getDefaultDisplay().getMetrics(displayMetrics);
        tv = view.findViewById(R.id.text_gallery);
        gridView = view.findViewById(R.id.gridView);
        galleryGridContent = view.findViewById(R.id.galleryGridContent);
        galleryFloatingControls = view.findViewById(R.id.galleryFloatingControls);
        galleryViewerRoot = view.findViewById(R.id.galleryMediaViewer);
        view.findViewById(R.id.galleryFloatingNavigation).setOnClickListener(v ->
                ((MainActivity) requireActivity()).openGalleryNavigation());
        view.findViewById(R.id.galleryFloatingCamera).setOnClickListener(v -> openLiveCamera());
        view.findViewById(R.id.btnGalleryViewerCamera).setOnClickListener(v -> openLiveCamera());
        bindFloatingAction(view, R.id.galleryFloatingInfo, R.id.action_toggle_info);
        bindFloatingAction(view, R.id.galleryFloatingFilter, R.id.action_filter_tags);
        bindFloatingAction(view, R.id.galleryFloatingSort, R.id.action_sort);
        bindFloatingAction(view, R.id.galleryFloatingMultiEdit, R.id.action_multi_edit);
        view.findViewById(R.id.galleryFloatingTools).setOnClickListener(this::showFloatingTools);
        updateFloatingControls();
        galleryViewerBackCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                if (galleryMediaViewer != null && galleryMediaViewer.closeEditor()) return;
                if (galleryMediaViewer != null) galleryMediaViewer.hideForGrid();
                galleryGridContent.setVisibility(VISIBLE);
                galleryFloatingControls.setVisibility(VISIBLE);
                if (StaticValues.fab != null && selectionMode[0]) StaticValues.fab.show();
                setEnabled(false);
                renderGalleryPage();
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), galleryViewerBackCallback);
        activeCaptureSessionLabel = view.findViewById(R.id.tvActiveCaptureSession);
        updateCaptureSessionLabel(activeCaptureSessionLabel);
        loadDialog = new LoadingDialog(getContext(), null);
        setHasOptionsMenu(true);

        getDiskCache(getContext());

        /**
         * Dialog when clicking an image
         */
        gridView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                GalleryTimeline.Item item = galleryTimelineItem(position);
                if (item == null) return;
                if (item.isSessionHeader()) {
                    CaptureSession session = CaptureSessionManager.findById(requireContext(), item.sessionId);
                    if (session != null) showEditCaptureSessionDialog(session);
                    return;
                }
                if (item.isSessionHeaderFiller() || item.isSessionGap() || item.isSpacer()) return;
                if (!selectionMode[0]) {
                    openGalleryViewer(item);
                    return;
                }
                if (item.isVideo()) {
                    toggleVideoSelection(item.video);
                    return;
                }
                if (item.isPanoramaImage()) return;
                int globalImageIndex = item.photoIndex;
                toggleGallerySelection(globalImageIndex);
            }
        });
        //LongPress on an image start selection Mode
        gridView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {

            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                GalleryTimeline.Item item = galleryTimelineItem(position);
                if (item == null || item.isPanoramaImage() || item.isSessionHeader()
                    || item.isSessionHeaderFiller() || item.isSessionGap() || item.isSpacer()) return true;
                if (item.isVideo()) {
                    toggleVideoSelection(item.video);
                    return true;
                }
                toggleGallerySelection(item.photoIndex);
                return true;
            }
        });

        return view;
    }

    private void openLiveCamera() {
        Bundle arguments = new Bundle();
        arguments.putBoolean("openLiveCamera", true);
        NavHostFragment.findNavController(this).navigate(R.id.nav_camera, arguments);
    }

    private void bindFloatingAction(View root, int buttonId, int actionId) {
        root.findViewById(buttonId).setOnClickListener(button -> {
            PopupMenu popup = new PopupMenu(requireContext(), button);
            popup.inflate(R.menu.gallery_menu);
            onOptionsItemSelected(popup.getMenu().findItem(actionId));
            updateFloatingControls();
        });
    }

    private void showFloatingTools(View anchor) {
        PopupMenu popup = new PopupMenu(requireContext(), anchor);
        popup.inflate(R.menu.gallery_menu);
        popup.getMenu().findItem(R.id.action_multi_edit).setVisible(false);
        popup.getMenu().findItem(R.id.action_toggle_info).setVisible(false);
        popup.getMenu().findItem(R.id.action_filter_tags).setVisible(false);
        popup.getMenu().findItem(R.id.action_sort).setVisible(false);
        popup.getMenu().findItem(R.id.action_gbstorage_sync)
                .setVisible(showGbStorage && selectionMode[0] && !selectedImages.isEmpty());
        popup.getMenu().findItem(R.id.action_publish_community)
                .setVisible(selectionMode[0]
                        && (!selectedImages.isEmpty() || !selectedVideos.isEmpty()));
        popup.setOnMenuItemClickListener(this::onOptionsItemSelected);
        popup.show();
    }

    private void updateFloatingControls() {
        if (galleryFloatingControls == null) return;
        galleryFloatingControls.findViewById(R.id.galleryFloatingMultiEdit)
                .setVisibility(showEditMenuButton ? VISIBLE : View.GONE);
        ImageView info = galleryFloatingControls.findViewById(R.id.galleryFloatingInfo);
        info.setImageResource(showInfo ? R.drawable.ic_visibility_off : R.drawable.ic_visibility_on);
    }

    private void loadLiveVideoLibrary() {
        Context context = requireContext().getApplicationContext();
        int generation = ++liveVideoLoadGeneration;
        galleryVideosReady = false;
        View view = getView();
        if (view == null) return;
        new AppTask<Void, Void, List<LiveVideoLibrary.Video>>() {
            @Override
            protected List<LiveVideoLibrary.Video> doInBackground(Void... params) {
                try {
                    return LiveVideoLibrary.load(context);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }

            @Override
            protected void onPostExecute(List<LiveVideoLibrary.Video> result) {
                if (!isAdded() || getView() != view || generation != liveVideoLoadGeneration) return;
                liveVideos = result;
                galleryVideosReady = true;
                updateGridView();
                maybeOpenRequestedLatestMedia();
            }

            @Override
            protected void onError(Throwable error) {
                Log.e("GalleryFragment", "Could not load live videos", error);
                if (isAdded() && getView() == view && generation == liveVideoLoadGeneration) {
                    liveVideos = new ArrayList<>();
                    galleryVideosReady = true;
                    updateGridView();
                    maybeOpenRequestedLatestMedia();
                    toast(context, getString(R.string.live_videos_load_error,
                            error.getCause() == null ? error.getMessage() : error.getCause().getMessage()));
                }
            }
        }.execute();
    }

    private static GalleryTimeline.Item galleryTimelineItem(int position) {
        return position >= 0 && position < galleryTimeline.size() ? galleryTimeline.get(position) : null;
    }

    private static int setPhotoPage(int globalImageIndex) {
        int pageSize = Math.max(1, StaticValues.imagesPage);
        lastPage = filteredGbcImages.isEmpty() ? 0 : (filteredGbcImages.size() - 1) / pageSize;
        currentPage = globalImageIndex / pageSize;
        int pageStart = currentPage * pageSize;
        itemsPerPage = Math.min(pageSize, filteredGbcImages.size() - pageStart);
        return globalImageIndex - pageStart;
    }

    private void openGalleryPhoto(int globalImageIndex) {
        openGalleryPhoto(globalImageIndex, null);
    }

    private void openGalleryPhoto(int globalImageIndex, Runnable onEditorDismissed) {
        if (globalImageIndex < 0 || globalImageIndex >= filteredGbcImages.size()) return;
        GbcImage image = filteredGbcImages.get(globalImageIndex);
        Bitmap cached = imageBitmapCache.get(image.getHashCode());
        if (cached != null && !cached.isRecycled()) {
            showGalleryPhoto(globalImageIndex, onEditorDismissed);
            return;
        }

        loadDialog.showDialog();
        // Capture before the background task: the static is nulled in
        // onDestroyView, which can run while the load is in flight.
        final LoadingDialog dialog = loadDialog;
        new AppTask<Void, Void, Bitmap>() {
            @Override
            protected Bitmap doInBackground(Void... params) {
                return GalleryUtils.loadBitmap(image);
            }

            @Override
            protected void onPostExecute(Bitmap bitmap) {
                dialog.dismissDialog();
                if (!isAdded() || getView() == null || bitmap == null) return;
                int currentIndex = filteredGbcImages.indexOf(image);
                if (currentIndex >= 0) showGalleryPhoto(currentIndex, onEditorDismissed);
            }

            @Override
            protected void onError(Throwable error) {
                dialog.dismissDialog();
                Log.e("GalleryFragment", "Could not load photo for editor", error);
            }
        }.execute();
    }

    private void showGalleryPhoto(int globalImageIndex, Runnable onEditorDismissed) {
        int photoPosition = setPhotoPage(globalImageIndex);
        MainImageDialog mainImageDialog = new MainImageDialog(gridView, keepFrame, lastPage, photoPosition,
                filteredGbcImages, getContext(), displayMetrics, showPalettes, getActivity(),
                port, usbIoManager, tvResponseBytes, connection, tv, manager, null, null);
        mainImageDialog.setOnDismissCallback(onEditorDismissed);
        mainImageDialog.showImageDialog();
    }

    private void openGalleryViewer(GalleryTimeline.Item selectedItem) {
        JSONObject viewedPayload = new JSONObject();
        try {
            viewedPayload.put("media_type", selectedItem.isVideo() ? "video"
                    : selectedItem.isPanoramaImage() ? "panorama" : "photo");
        } catch (JSONException ignored) {
        }
        Telemetry.record("gallery_photo_viewed", viewedPayload);
        List<GalleryTimeline.Item> viewerItems = GalleryTimeline.newestFirst(galleryTimeline);
        int selectedIndex = viewerItems.indexOf(selectedItem);
        if (selectedIndex < 0 || !isAdded()) return;
        galleryGridContent.setVisibility(View.GONE);
        galleryFloatingControls.setVisibility(View.GONE);
        if (StaticValues.fab != null) StaticValues.fab.hide();
        galleryViewerBackCallback.setEnabled(true);
        galleryMediaViewer = new GalleryMediaViewer(requireActivity(), galleryViewerRoot, viewerItems,
                selectedIndex, new GalleryMediaViewer.Listener() {
            @Override
            public void onPhotoReady(GbcImage image, View editor, ImageView preview) {
                int imageIndex = filteredGbcImages.indexOf(image);
                if (imageIndex < 0) {
                    toast(requireContext(), getString(R.string.gallery_viewer_load_error, image.getName()));
                    return;
                }
                int photoPosition = setPhotoPage(imageIndex);
                MainImageDialog photoEditor = new MainImageDialog(gridView, keepFrame, lastPage,
                        photoPosition, filteredGbcImages, getContext(), displayMetrics, showPalettes,
                        getActivity(), port, usbIoManager, tvResponseBytes, connection, tv, manager, null, null);
                photoEditor.showInlineEditor(editor, preview);
            }

            @Override
            public void onExtractVideo(LiveVideoLibrary.Video video, long timeUs) {
                Context context = requireContext().getApplicationContext();
                new AppTask<Void, Void, String>() {
                    @Override
                    protected String doInBackground(Void... params) {
                        try {
                            return LiveVideoFrameExporter.export(context, video.uri, timeUs);
                        } catch (IOException error) {
                            throw new IllegalStateException(error);
                        }
                    }

                    @Override
                    protected void onPostExecute(String location) {
                        JSONObject extractPayload = new JSONObject();
                        try {
                            extractPayload.put("success", true);
                        } catch (JSONException ignored) {
                        }
                        Telemetry.record("live_video_frame_extracted", extractPayload);
                        toast(context, context.getString(R.string.live_video_frame_saved, location));
                    }

                    @Override
                    protected void onError(Throwable error) {
                        JSONObject extractFailPayload = new JSONObject();
                        try {
                            extractFailPayload.put("success", false);
                        } catch (JSONException ignored) {
                        }
                        Telemetry.record("live_video_frame_extracted", extractFailPayload);
                        Log.e("GalleryFragment", "Could not extract video frame", error);
                        Throwable cause = error.getCause() == null ? error : error.getCause();
                        toast(context, context.getString(R.string.live_video_frame_error, cause.getMessage()));
                    }
                }.execute();
            }

            @Override
            public void onDeletePhoto(GbcImage image, Runnable success, GalleryMediaViewer.DeleteFailure failure) {
                new AppTask<Void, Void, Void>() {
                    @Override
                    protected Void doInBackground(Void... params) {
                        StaticValues.db.runInTransaction(() -> {
                            com.mraulio.gbcameramanager.model.ImageData data =
                                    StaticValues.db.imageDataDao().getImageDataByid(image.getHashCode());
                            if (data != null) StaticValues.db.imageDataDao().delete(data);
                            StaticValues.db.imageDao().delete(image);
                        });
                        return null;
                    }

                    @Override
                    protected void onPostExecute(Void ignored) {
                        Utils.gbcImagesList.remove(image);
                        Utils.imageBitmapCache.remove(image.getHashCode());
                        diskCache.remove(image.getHashCode());
                        StaticValues.lastSeenGalleryImage = 0;
                        GalleryUtils.reloadTags();
                        if (isAdded() && getView() != null) updateGridView();
                        success.run();
                    }

                    @Override
                    protected void onError(Throwable error) {
                        Log.e("GalleryFragment", "Could not delete gallery photo", error);
                        failure.onFailure(error);
                    }
                }.execute();
            }

            @Override
            public void onDeleteMedia(GalleryTimeline.Item item, Runnable success, GalleryMediaViewer.DeleteFailure failure) {
                Context context = requireContext().getApplicationContext();
                new AppTask<Void, Void, Void>() {
                    @Override
                    protected Void doInBackground(Void... params) {
                        try {
                            if (item.isVideo()) {
                                LiveVideoLibrary.deleteDisplayedVideo(context, item.video);
                            } else {
                                setPanoramaDeleted(context, item.sessionId, true);
                                try {
                                    if (context.getContentResolver().delete(Uri.parse(item.panoramaUri), null, null) != 1) {
                                        throw new IOException("Panorama file was not deleted");
                                    }
                                } catch (IOException | RuntimeException error) {
                                    try {
                                        setPanoramaDeleted(context, item.sessionId, false);
                                    } catch (IOException rollback) {
                                        error.addSuppressed(rollback);
                                    }
                                    throw error;
                                }
                            }
                            return null;
                        } catch (IOException error) {
                            throw new IllegalStateException(error);
                        }
                    }

                    @Override
                    protected void onPostExecute(Void ignored) {
                        if (item.isVideo()) liveVideos.remove(item.video);
                        else {
                            for (Iterator<PanoramaSession> it = panoramaSessions.iterator(); it.hasNext(); ) {
                                if (it.next().getSessionId().equals(item.sessionId)) it.remove();
                            }
                        }
                        if (isAdded() && getView() != null) updateGridView();
                        success.run();
                    }

                    @Override
                    protected void onError(Throwable error) {
                        Log.e("GalleryFragment", "Could not delete gallery media", error);
                        failure.onFailure(error.getCause() == null ? error : error.getCause());
                    }
                }.execute();
            }

            @Override
            public void onShowGrid() {
                galleryGridContent.setVisibility(VISIBLE);
                galleryFloatingControls.setVisibility(VISIBLE);
                if (StaticValues.fab != null && selectionMode[0]) StaticValues.fab.show();
                galleryViewerBackCallback.setEnabled(false);
                // The editor may have changed a photo (palette, frame,
                // inversion): re-render so the grid reflects what was
                // saved instead of its pre-viewer bitmaps.
                renderGalleryPage();
            }
        });
        galleryMediaViewer.show();
    }

    private void maybeOpenRequestedLatestMedia() {
        if (!openLatestMediaRequested || !galleryPhotosReady || !galleryVideosReady || !isAdded()
                || getView() == null) return;
        openLatestMediaRequested = false;
        if (getArguments() != null) getArguments().putBoolean(ARG_OPEN_LATEST_MEDIA, false);
        List<GalleryTimeline.Item> viewerItems = GalleryTimeline.newestFirst(galleryTimeline);
        if (!viewerItems.isEmpty()) openGalleryViewer(viewerItems.get(0));
    }

    static void renderGalleryPage() {
        if (gridView == null || galleryTimeline.isEmpty()) return;
        int firstVisiblePosition = gridView.getFirstVisiblePosition();
        View firstVisibleChild = gridView.getChildAt(0);
        int firstVisibleTop = firstVisibleChild == null ? 0 : firstVisibleChild.getTop();
        List<GalleryTimeline.Item> items = new ArrayList<>(galleryTimeline);
        int generation = ++galleryLoadGeneration;
        Context context = gridView.getContext();
        for (GalleryTimeline.Item item : items) {
                if (item.image != null && !item.isVideo() && !item.isSessionHeader() && !item.isSessionHeaderFiller()
                    && !item.isSessionGap() && !item.isSpacer()) {
                item.thumbnail = imageBitmapCache.get(item.image.getHashCode());
            }
        }
        List<Bitmap> photoBitmaps = new ArrayList<>(filteredGbcImages.size());
        for (GbcImage image : filteredGbcImages) {
            photoBitmaps.add(imageBitmapCache.get(image.getHashCode()));
        }
        customGridViewAdapterImage = new CustomGridViewAdapterImage(context, R.layout.row_items,
                filteredGbcImages, photoBitmaps, false, showInfo, true, selectedImages);
        UnifiedGalleryAdapter adapter = new UnifiedGalleryAdapter(context, items, customGridViewAdapterImage,
                new UnifiedGalleryAdapter.Listener() {
                    @Override
                    public void onVideoClick(LiveVideoLibrary.Video video) {
                        if (activeGallery == null) return;
                        if (selectionMode[0]) {
                            // Posts v2: live videos join the multi-select and
                            // can be published inside a community post.
                            activeGallery.toggleVideoSelection(video);
                            return;
                        }
                        for (GalleryTimeline.Item item : galleryTimeline) {
                            if (item.isVideo() && item.video == video) {
                                activeGallery.openGalleryViewer(item);
                                break;
                            }
                        }
                    }

                    @Override
                    public void onThumbnailNeeded(GalleryTimeline.Item item, int position) {
                        loadGalleryThumbnail(item, position, generation);
                    }

                    @Override
                    public boolean isVideoSelected(LiveVideoLibrary.Video video) {
                        return selectedVideos.contains(video);
                    }

                    @Override
                    public void onVideoLongClick(LiveVideoLibrary.Video video) {
                        if (activeGallery == null) return;
                        // Posts v2: long-press on a video tile enters the
                        // multi-select exactly like on a photo tile, so a
                        // video-only selection is reachable (the tile row
                        // consumes its gestures; the GridView's
                        // onItemLongClick never fires for videos).
                        activeGallery.toggleVideoSelection(video);
                    }
                });
        gridView.setAdapter(adapter);
        if (firstVisiblePosition > 0) {
            gridView.setSelectionFromTop(Math.min(firstVisiblePosition, items.size() - 1), firstVisibleTop);
        }
        updateTitleText();
    }

    private static void loadGalleryThumbnail(GalleryTimeline.Item item, int position, int generation) {
        String key = generation + ":" + (item.isVideo() ? "video:" + item.video.uri
                : item.isPanoramaImage() ? "panorama:" + item.panoramaUri
                : "photo:" + item.image.getHashCode());
        synchronized (loadingThumbnailKeys) {
            if (!loadingThumbnailKeys.add(key)) return;
        }
        galleryThumbnailExecutor.execute(() -> {
            Bitmap thumbnail;
            try {
                thumbnail = item.isVideo()
                        ? loadVideoThumbnail(gridView.getContext().getApplicationContext(), item.video.uri)
                        : item.isPanoramaImage()
                        ? loadPanoramaThumbnail(gridView.getContext().getApplicationContext(), Uri.parse(item.panoramaUri))
                        : GalleryUtils.loadBitmap(item.image);
            } catch (RuntimeException error) {
                Log.w("GalleryFragment", "Could not load gallery thumbnail " + key, error);
                thumbnail = null;
            } finally {
                synchronized (loadingThumbnailKeys) {
                    loadingThumbnailKeys.remove(key);
                }
            }
            if (thumbnail == null || gridView == null) return;
            item.thumbnail = thumbnail;
            Bitmap loadedThumbnail = thumbnail;
            gridView.post(() -> {
                if (gridView == null) return;
                if (!(gridView.getAdapter() instanceof UnifiedGalleryAdapter)) return;
                UnifiedGalleryAdapter adapter = (UnifiedGalleryAdapter) gridView.getAdapter();
                // The timeline may have been rebuilt while this thumbnail was
                // loading (new Item objects, bumped generation); re-locate the
                // same media in the current timeline instead of dropping the
                // callback, otherwise visible cells stay on the placeholder.
                GalleryTimeline.Item currentItem = null;
                for (GalleryTimeline.Item candidate : galleryTimeline) {
                    if (candidate.carriesSameMediaAs(item)) {
                        currentItem = candidate;
                        break;
                    }
                }
                // The media was dropped by the rebuild (filtered out, hidden
                // as a panorama source, deleted). Applying its stale
                // photoIndex would crash when the new photo list is shorter,
                // or corrupt another item's slot: drop the callback instead.
                if (currentItem == null) return;
                currentItem.thumbnail = loadedThumbnail;
                if (currentItem.image != null) {
                    adapter.setPhotoBitmap(currentItem.photoIndex, loadedThumbnail);
                }
                int currentPosition = galleryTimeline.indexOf(currentItem);
                int childPosition = currentPosition - gridView.getFirstVisiblePosition();
                if (childPosition < 0 || childPosition >= gridView.getChildCount()) return;
                View child = gridView.getChildAt(childPosition);
                ImageView imageView = child.findViewById(currentItem.isPanoramaImage()
                        ? R.id.galleryPanoramaThumbnail : currentItem.isVideo()
                        ? R.id.galleryVideoThumbnail : R.id.imageView);
                if (imageView != null) {
                    imageView.setImageBitmap(currentItem.image == null ? loadedThumbnail
                            : adapter.getPhotoBitmap(currentItem.photoIndex));
                }
            });
        });
    }

    static Bitmap loadPanoramaThumbnail(Context context, Uri uri) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return context.getContentResolver().loadThumbnail(uri, new Size(480, 320), null);
            }
            try (InputStream input = context.getContentResolver().openInputStream(uri)) {
                if (input == null) return null;
                Bitmap bitmap = BitmapFactory.decodeStream(input);
                if (bitmap == null) return null;
                float scale = Math.min(480f / bitmap.getWidth(), 320f / bitmap.getHeight());
                int width = Math.max(1, Math.round(bitmap.getWidth() * scale));
                int height = Math.max(1, Math.round(bitmap.getHeight() * scale));
                Bitmap thumbnail = Bitmap.createScaledBitmap(bitmap, width, height, true);
                if (thumbnail != bitmap) bitmap.recycle();
                return thumbnail;
            }
        } catch (IOException | RuntimeException error) {
            Log.w("GalleryFragment", "Could not load panorama thumbnail " + uri, error);
            return null;
        }
    }

    static Bitmap loadVideoThumbnail(Context context, Uri uri) {
        String key = uri.toString();
        Bitmap cached = liveVideoThumbnailCache.get(key);
        if (cached != null && !cached.isRecycled()) return cached;

        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        Bitmap frame = null;
        try {
            retriever.setDataSource(context, uri);
            frame = retriever.getFrameAtTime(0);
            if (frame == null) return null;
            float scale = Math.min(320f / frame.getWidth(), 224f / frame.getHeight());
            int width = Math.max(1, Math.round(frame.getWidth() * scale));
            int height = Math.max(1, Math.round(frame.getHeight() * scale));
            Bitmap thumbnail = Bitmap.createScaledBitmap(frame, width, height, true);
            if (thumbnail != frame) frame.recycle();
            liveVideoThumbnailCache.put(key, thumbnail);
            return thumbnail;
        } catch (IllegalArgumentException | SecurityException | IllegalStateException e) {
            Log.w("GalleryFragment", "Could not read video thumbnail " + uri, e);
            return null;
        } finally {
            try {
                retriever.release();
            } catch (IOException e) {
                Log.w("GalleryFragment", "Could not release video thumbnail reader", e);
            }
        }
    }

    private static void updateTitleText() {
        if (tv == null) return;
        if (galleryTimeline.isEmpty()) {
            boolean noMedia = Utils.gbcImagesList.isEmpty() && liveVideos.isEmpty();
            tv.setText(noMedia ? R.string.no_images : R.string.no_filtered_images);
            tv.setVisibility(VISIBLE);
            return;
        }
        if (!selectedImages.isEmpty() || !selectedVideos.isEmpty()) {
            tv.setText(tv.getContext().getString(R.string.selected_images)
                    + (selectedImages.size() + selectedVideos.size()));
            tv.setVisibility(VISIBLE);
        } else if (!selectedFilterTags.isEmpty() || !hiddenFilterTags.isEmpty() || filterByDate) {
            tv.setText(tv.getContext().getString(R.string.filtered_images) + filteredGbcImages.size());
            tv.setVisibility(VISIBLE);
        } else {
            tv.setText("");
            tv.setVisibility(GONE);
        }
    }

    private void updateCaptureSessionLabel(TextView label) {
        CaptureSession active = CaptureSessionManager.active(requireContext());
        if (active == null) {
            label.setVisibility(View.GONE);
        } else {
            boolean representedInGallery = false;
            for (GalleryTimeline.Item item : galleryTimeline) {
                if (active.id.equals(item.sessionId)) {
                    representedInGallery = true;
                    break;
                }
            }
            if (representedInGallery) {
                label.setVisibility(View.GONE);
                return;
            }
            label.setText(active.title);
            label.setContentDescription(getString(R.string.capture_session_active, active.title, active.prefix));
            label.setVisibility(View.VISIBLE);
        }
    }

    private void showCreateCaptureSessionDialog(TextView activeSessionLabel) {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_capture_session, null, false);
        EditText title = dialogView.findViewById(R.id.etCaptureSessionTitle);
        EditText tags = dialogView.findViewById(R.id.etCaptureSessionTags);
        EditText prefix = dialogView.findViewById(R.id.etCaptureSessionPrefix);
        TextView error = dialogView.findViewById(R.id.tvCaptureSessionError);
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.capture_session_new)
                .setView(dialogView)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.capture_session_create, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            try {
                CaptureSessionManager.create(requireContext(), title.getText().toString(),
                        prefix.getText().toString(), tags.getText().toString());
                updateCaptureSessionLabel(activeSessionLabel);
                updateGridView();
                dialog.dismiss();
            } catch (IllegalArgumentException e) {
                error.setText(e.getMessage());
                error.setVisibility(View.VISIBLE);
            }
        }));
        dialog.show();
    }

    private void showEditCaptureSessionDialog(CaptureSession session) {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_capture_session, null, false);
        EditText title = dialogView.findViewById(R.id.etCaptureSessionTitle);
        EditText tags = dialogView.findViewById(R.id.etCaptureSessionTags);
        EditText prefix = dialogView.findViewById(R.id.etCaptureSessionPrefix);
        TextView error = dialogView.findViewById(R.id.tvCaptureSessionError);
        title.setText(session.title);
        prefix.setVisibility(View.GONE);
        ArrayList<String> extraTags = new ArrayList<>();
        for (String tag : session.getTags()) {
            if (!tag.equals(session.title)) extraTags.add(tag);
        }
        tags.setText(String.join(", ", extraTags));

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.capture_session_edit)
                .setView(dialogView)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.capture_session_update, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            try {
                CaptureSession updated = CaptureSessionManager.update(requireContext(), session.id,
                        title.getText().toString(), tags.getText().toString());
                updateSessionImageTags(session, updated);
                updateCaptureSessionLabel(activeCaptureSessionLabel);
                updateGridView();
                dialog.dismiss();
            } catch (IllegalArgumentException e) {
                error.setText(e.getMessage());
                error.setVisibility(View.VISIBLE);
            }
        }));
        dialog.show();
    }

    private void updateSessionImageTags(CaptureSession oldSession, CaptureSession updatedSession) {
        for (GbcImage image : Utils.gbcImagesList) {
            String name = image.getName();
            if (name == null || !name.startsWith(oldSession.prefix + "_")) continue;
            HashSet<String> imageTags = image.getTags();
            imageTags.removeAll(oldSession.getTags());
            imageTags.addAll(updatedSession.getTags());
            new UpdateImageAsyncTask(image).execute();
        }
        if (selectedFilterTags.remove(oldSession.title)) selectedFilterTags.add(updatedSession.title);
        if (hiddenFilterTags.remove(oldSession.title)) hiddenFilterTags.add(updatedSession.title);
        retrieveTags(Utils.gbcImagesList);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case R.id.action_new_capture_session:
                showCreateCaptureSessionDialog(getView().findViewById(R.id.tvActiveCaptureSession));
                return true;

            case R.id.action_multi_edit:
                if (selectionMode[0] && selectedImages.size() > 1) {
                    MainImageDialog mainImageDialog = new MainImageDialog(gridView, keepFrame, lastPage, 0,
                            filteredGbcImages, getContext(), displayMetrics, showPalettes, getActivity(),
                            port, usbIoManager, tvResponseBytes, connection, tv, manager, selectedImages, customGridViewAdapterImage);
                    mainImageDialog.setOnDismissCallback(() -> renderGalleryPage());
                    mainImageDialog.showImageDialog();
                } else Utils.toast(getContext(), getString(R.string.select_minimum_toast));

                return true;

            case R.id.action_filter_tags:
                if (selectionMode[0]) {
                    Utils.toast(getContext(), getString(R.string.unselect_all_toast));
                } else {
                    showFilterDialog(getContext(), tagsHash, displayMetrics);
                }
                return true;

            case R.id.action_sort:
                if (selectionMode[0]) {
                    Utils.toast(getContext(), getString(R.string.unselect_all_toast));
                } else {
                    sortImages(getContext(), displayMetrics);
                }
                return true;

            case R.id.action_collage:
                if (!selectedImages.isEmpty()) {
                    //If there are too many images selected, the resulting image to show will be too big (because of the *6 in the ImageView)
                    int scaledCollage = 4;
                    int maxZoom = 10;
                    if (selectedImages.size() > 40) {
                        scaledCollage = 1;
                        maxZoom = 30;
                    }
                    if (selectedImages.size() > 200) {
                        toast(getContext(), getString(R.string.collage_too_many_images));
                        return true;
                    }

                    final Bitmap[] collagedImage = new Bitmap[1];
                    LayoutInflater inflater = LayoutInflater.from(getContext());
                    List<Bitmap> collageBitmapList = new ArrayList<>();
                    View collageView = inflater.inflate(R.layout.collage_dialog, null);
                    TouchImageView imageView = collageView.findViewById(R.id.iv_collage);
                    imageView.setMaxZoom(maxZoom);

                    Button btnReloadCollage = collageView.findViewById(R.id.btnReloadCollage);
                    Button btnSaveCollage = collageView.findViewById(R.id.save_btn_collage);
                    Button btnCancel = collageView.findViewById(R.id.cancel_button);

                    Button btnPrint = collageView.findViewById(R.id.print_button_collage);
                    Button btnPaperizeCollage = collageView.findViewById(R.id.btn_paperize_collage);

                    btnPrint.setVisibility(StaticValues.printingEnabled ? VISIBLE : GONE);
                    btnPaperizeCollage.setVisibility(StaticValues.showPaperizeButton ? VISIBLE : GONE);


                    Switch swCropCollage = collageView.findViewById(R.id.swCropCollage);
                    Switch swHorizontalOrientation = collageView.findViewById(R.id.sw_orientation);
                    Switch swHalfFrame = collageView.findViewById(R.id.sw_half_frame);
                    TextView tvExtraPadding = collageView.findViewById(R.id.tv_extra_padding);
                    SeekBar swExtraPadding = collageView.findViewById(R.id.sb_extra_padding);
                    ImageView ivPaddingColor = collageView.findViewById(R.id.iv_padding_color);
                    TextView tvNPCols = collageView.findViewById(R.id.tvNPCols);
                    HorizontalNumberPicker nPColsRows = collageView.findViewById(R.id.numberPickerCols);
                    nPColsRows.setMax(30);
                    nPColsRows.setMin(1);

                    final int[] colsRowsValue = {1};
                    final int[] lastPicked = {Color.parseColor("#FFFFFF")};
                    final int[] extraPaddingMultiplier = {0};

                    btnPrint.setOnClickListener(view -> {
                        Bitmap printBitmap = getPrintBitmap(colsRowsValue[0], lastPicked[0], swCropCollage.isChecked(), swHorizontalOrientation.isChecked(), swHalfFrame.isChecked(), extraPaddingMultiplier[0]);
                        if (printBitmap != null) {
                            try {
//                                imageView.setImageBitmap(Bitmap.createScaledBitmap(printBitmap, printBitmap.getWidth() * 5, printBitmap.getHeight() * 5, false));
                                if (!connect()) return;
                                usbIoManager.start();
                                port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);

                                AlertDialog.Builder builder = new AlertDialog.Builder(getContext());
                                View dialogView = getActivity().getLayoutInflater().inflate(R.layout.print_dialog, null);
                                tvResponseBytes = dialogView.findViewById(R.id.tvResponseBytes);
                                builder.setView(dialogView);

                                builder.setNegativeButton(getString(R.string.dialog_close_button), (dialog, which) -> {
                                });

                                AlertDialog dialog = builder.create();
                                dialog.show();

                                //PRINT IMAGE
                                PrintOverArduino printOverArduino = new PrintOverArduino();

                                printOverArduino.banner = false;
                                try {
                                    List<UsbSerialDriver> availableDrivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager);
                                    if (availableDrivers.isEmpty()) {
                                        return;
                                    }
                                    UsbSerialDriver driver = availableDrivers.get(0);
                                    List<byte[]> imageByteList = new ArrayList();

                                    imageByteList.add(Utils.encodeImage(printBitmap, "bw"));
                                    printOverArduino.sendThreadDelay(connection, driver.getDevice(), tvResponseBytes, imageByteList);
                                    JSONObject collagePrintPayload = new JSONObject();
                                    try {
                                        collagePrintPayload.put("count", selectedImages.size());
                                        collagePrintPayload.put("source", "collage");
                                        collagePrintPayload.put("success", true);
                                    } catch (JSONException ignored) {
                                    }
                                    Telemetry.record("photo_printed", collagePrintPayload);
                                } catch (Exception e) {
                                    tv.append(e.toString());
                                    Toast toast = Toast.makeText(getContext(), getContext().getString(R.string.error_print_image) + e.toString(), Toast.LENGTH_LONG);
                                    toast.show();
                                    JSONObject collagePrintFailPayload = new JSONObject();
                                    try {
                                        collagePrintFailPayload.put("count", selectedImages.size());
                                        collagePrintFailPayload.put("source", "collage");
                                        collagePrintFailPayload.put("success", false);
                                    } catch (JSONException ignored) {
                                    }
                                    Telemetry.record("photo_printed", collagePrintFailPayload);
                                }
                            } catch (Exception e) {
                                e.printStackTrace();
                            }
                        }
                    });

                    btnPaperizeCollage.setOnClickListener(view -> {
                        Bitmap printBitmap = getPrintBitmap(colsRowsValue[0], lastPicked[0], swCropCollage.isChecked(), swHorizontalOrientation.isChecked(), swHalfFrame.isChecked(), extraPaddingMultiplier[0]);
                        if (printBitmap != null) {
                            List<Bitmap> printHolder = new ArrayList<>();
                            printHolder.add(printBitmap);
                            paperDialog(printHolder, getContext());
                        }
                    });

                    ivPaddingColor.setOnClickListener(v -> ColorPickerDialogBuilder
                            .with(getContext())
                            .setTitle(getString(R.string.choose_color))
                            .initialColor(lastPicked[0])
                            .wheelType(ColorPickerView.WHEEL_TYPE.CIRCLE)
                            .density(12)
                            .showAlphaSlider(false)
                            .setOnColorSelectedListener(selectedColor -> Utils.toast(getContext(), getString(R.string.selected_color) + Integer.toHexString(selectedColor).substring(2).toUpperCase(Locale.ROOT)))
                            .setPositiveButton("OK", new ColorPickerClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int selectedColor, Integer[] allColors) {
                                    applyBorderToIV(ivPaddingColor, selectedColor);
                                    lastPicked[0] = selectedColor;

                                }
                            })
                            .setNegativeButton(getString(R.string.cancel), (dialog, which) -> {
                            })
                            .build()
                            .show());
                    Dialog dialog = new Dialog(getContext());

                    tvExtraPadding.setText(getString(R.string.tv_extra_padding) + extraPaddingMultiplier[0]);
                    swExtraPadding.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                        @Override
                        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                            extraPaddingMultiplier[0] = progress;
                            tvExtraPadding.setText(getString(R.string.tv_extra_padding) + extraPaddingMultiplier[0]);
                        }

                        @Override
                        public void onStartTrackingTouch(SeekBar seekBar) {
                        }

                        @Override
                        public void onStopTrackingTouch(SeekBar seekBar) {
                        }
                    });

                    swHorizontalOrientation.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            if (swHorizontalOrientation.isChecked()) {
                                tvNPCols.setText("Rows");
                            } else {
                                tvNPCols.setText("Cols");
                            }
                        }
                    });
                    int finalScaledCollage = scaledCollage;
                    btnReloadCollage.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            colsRowsValue[0] = nPColsRows.getValue();
                            collagedImage[0] = createCollage(collageBitmapList, colsRowsValue[0], swCropCollage.isChecked(), swHorizontalOrientation.isChecked(), swHalfFrame.isChecked(), extraPaddingMultiplier[0], lastPicked[0]);
                            Bitmap bitmap = Bitmap.createScaledBitmap(collagedImage[0], collagedImage[0].getWidth() * finalScaledCollage, collagedImage[0].getHeight() * finalScaledCollage, false);
                            imageView.setImageBitmap(bitmap);
                        }
                    });

                    List<Integer> indexesToLoad = new ArrayList<>();
                    for (int i : selectedImages) {
                        String hashCode = filteredGbcImages.get(i).getHashCode();
                        if (imageBitmapCache.get(hashCode) == null) {
                            indexesToLoad.add(i);
                        }
                    }

                    btnSaveCollage.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            LocalDateTime now = null;
                            Date nowDate = new Date();
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                now = LocalDateTime.now();
                            }
                            File file = null;
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                DateTimeFormatter dtf = DateTimeFormatter.ofPattern(dateLocale + "_HH-mm-ss");

                                file = new File(Utils.IMAGES_FOLDER, "Collage_" + dtf.format(now) + ".png");
                            } else {
                                SimpleDateFormat sdf = new SimpleDateFormat(dateLocale + "_HH-mm-ss", Locale.getDefault());
                                file = new File(Utils.IMAGES_FOLDER, "Collage_" + sdf.format(nowDate) + ".png");
                            }
                            try (FileOutputStream out = new FileOutputStream(file)) {
                                // Cap the export: a wide collage at export
                                // size 10 could request ~1.8 GB of bitmap,
                                // and OutOfMemoryError is not an IOException.
                                int collageBaseWidth = collagedImage[0].getWidth();
                                int collageBaseHeight = collagedImage[0].getHeight();
                                int collageExportSize = exportSize;
                                while (collageExportSize > 1
                                        && (collageBaseWidth * collageExportSize > 8192
                                        || collageBaseHeight * collageExportSize > 8192)) {
                                    collageExportSize--;
                                }
                                Bitmap bitmap = Bitmap.createScaledBitmap(collagedImage[0], collageBaseWidth * collageExportSize, collageBaseHeight * collageExportSize, false);
                                //Make square if checked in settings
                                if (exportSquare) {
                                    bitmap = makeSquareImage(bitmap);
                                }
                                JSONObject collagePayload = new JSONObject();
                                try {
                                    collagePayload.put("count", selectedImages.size());
                                    collagePayload.put("cols_rows", colsRowsValue[0]);
                                    collagePayload.put("horizontal", swHorizontalOrientation.isChecked());
                                    collagePayload.put("half_frame", swHalfFrame.isChecked());
                                    collagePayload.put("crop", swCropCollage.isChecked());
                                    collagePayload.put("extra_padding", extraPaddingMultiplier[0]);
                                } catch (JSONException ignored) {
                                }
                                Telemetry.record("collage_created", collagePayload);
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
                                Toast toast = Toast.makeText(getContext(), getString(R.string.toast_saved) + " " + getString(R.string.collage), Toast.LENGTH_LONG);
                                toast.show();
                                mediaScanner(file, getContext());
                                showNotification(getContext(), file);
                            } catch (IOException | OutOfMemoryError e) {
                                Toast.makeText(getContext(), getString(R.string.gallery_image_save_error), Toast.LENGTH_LONG).show();
                                e.printStackTrace();
                            }
                        }
                    });
                    btnCancel.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            dialog.dismiss();
                        }
                    });

                    loadDialog.showDialog();
                    LoadBitmapCacheAsyncTask asyncTask = new LoadBitmapCacheAsyncTask(indexesToLoad, new AsyncTaskCompleteListener<Void>() {
                        @Override
                        public void onTaskComplete(Void result) {

                            for (int i : selectedImages) {
                                Bitmap source = GalleryUtils.getOrLoadBitmap(filteredGbcImages.get(i));
                                if (source == null) continue;
                                Bitmap image = rotateBitmap(source, filteredGbcImages.get(i));
                                collageBitmapList.add(image);
                            }
                            try {
                                collagedImage[0] = createCollage(collageBitmapList, colsRowsValue[0], swCropCollage.isChecked(), swHorizontalOrientation.isChecked(), swHalfFrame.isChecked(), extraPaddingMultiplier[0], lastPicked[0]);
                                Bitmap bitmap = Bitmap.createScaledBitmap(collagedImage[0], collagedImage[0].getWidth() * finalScaledCollage, collagedImage[0].getHeight() * finalScaledCollage, false);
                                imageView.setImageBitmap(bitmap);
                                dialog.setContentView(collageView);
                                int screenHeight = displayMetrics.heightPixels;
                                int desiredHeight = screenHeight;
                                Window window = dialog.getWindow();
                                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, desiredHeight);
                                lastPicked[0] = collagedImage[0].getPixel(0, 0);
                                applyBorderToIV(ivPaddingColor, lastPicked[0]);
                                dialog.show();
                            } catch (IllegalArgumentException e) {
                                Utils.toast(getContext(), getString(R.string.sizes_exception));
                                e.printStackTrace();
                            } catch (Exception e) {
                                e.printStackTrace();
                            }

                            loadDialog.dismissDialog();
                        }
                    });
                    asyncTask.execute();
                } else
                    Utils.toast(getContext(), getString(R.string.no_selected));
                return true;

            case R.id.action_duplicate:
                if (selectionMode[0]) {
                    JSONObject duplicatePayload = new JSONObject();
                    try {
                        duplicatePayload.put("count", selectedImages.size());
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("photos_duplicated", duplicatePayload);
                    DuplicateDialog duplicateDialog = new DuplicateDialog(getContext(), selectedImages, customGridViewAdapterImage, filteredGbcImages, getActivity());
                    duplicateDialog.createDuplicateDialog();
                }
                return true;

            case R.id.action_delete:
                if (!selectedImages.isEmpty()) {
                    Collections.sort(selectedImages);
                    AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), R.style.DestructiveAlertDialog);
                    builder.setTitle(getString(R.string.delete_all_title));

                    GridView deleteImageGridView = new GridView(getContext());
                    deleteImageGridView.setNumColumns(4);
                    deleteImageGridView.setPadding(30, 10, 30, 10);
                    List<Bitmap> deleteBitmapList = new ArrayList<>();
                    List<GbcImage> deleteGbcImage = new ArrayList<>();
                    List<Integer> indexesToLoad = new ArrayList<>();
                    for (int i : selectedImages) {
                        String hashCode = filteredGbcImages.get(i).getHashCode();
                        if (imageBitmapCache.get(hashCode) == null) {
                            indexesToLoad.add(i);
                        }
                        deleteGbcImage.add(filteredGbcImages.get(i));
                    }

                    builder.setPositiveButton(getString(R.string.delete), new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            loadDialog.showDialog();
                            loadDialog.setLoadingDialogText("");
                            new DeleteImageAsyncTask(selectedImages, getActivity(), loadDialog).execute();
                            // Telemetry: deletion task launched, its own result is not observable here
                            JSONObject deletePayload = new JSONObject();
                            try {
                                deletePayload.put("count", selectedImages.size());
                                deletePayload.put("success", true);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("gallery_photos_deleted", deletePayload);
                        }
                    });
                    builder.setNegativeButton(getString(R.string.cancel), new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            loadDialog.dismissDialog();
                        }
                    });
                    loadDialog.showDialog();
                    LoadBitmapCacheAsyncTask asyncTask = new LoadBitmapCacheAsyncTask(indexesToLoad, new AsyncTaskCompleteListener<Void>() {
                        @Override
                        public void onTaskComplete(Void result) {
                            loadDialog.dismissDialog();
                            for (int i : selectedImages) {
                                deleteBitmapList.add(imageBitmapCache.get(filteredGbcImages.get(i).getHashCode()));
                            }
                            deleteImageGridView.setAdapter(new CustomGridViewAdapterImage(gridView.getContext(), R.layout.row_items, deleteGbcImage, deleteBitmapList, false, showInfo, false, null));
                            builder.setView(deleteImageGridView);
                            deleteDialog = builder.create();
                            deleteDialog.show();

                        }
                    });
                    asyncTask.execute();

                } else
                    Utils.toast(getContext(), getString(R.string.no_selected));
                return true;
            case R.id.action_average:
                if (!selectedImages.isEmpty()) {
                    crop = false;
                    final Bitmap[] averaged = new Bitmap[1];
                    LayoutInflater inflater = LayoutInflater.from(getContext());

                    View averageView = inflater.inflate(R.layout.average_dialog, null);
                    AlertDialog.Builder builder = new AlertDialog.Builder(getContext());

                    builder.setView(averageView);

                    CheckBox cbAverageCrop = averageView.findViewById(R.id.cb_average_crop);
                    TouchImageView imageView = averageView.findViewById(R.id.iv_average);
                    cbAverageCrop.setOnClickListener(v -> {
                        if (!crop) {
                            crop = true;
                        } else {
                            crop = false;
                        }
                    });
                    builder.setTitle("HDR");

                    imageView.setPadding(10, 10, 10, 10);
                    List<Integer> indexesToLoad = new ArrayList<>();
                    for (int i : selectedImages) {
                        String hashCode = filteredGbcImages.get(i).getHashCode();
                        if (imageBitmapCache.get(hashCode) == null) {
                            indexesToLoad.add(i);
                        }
                    }
                    builder.setPositiveButton(getString(R.string.btn_save), (dialog, which) -> {
                        LocalDateTime now = null;
                        Date nowDate = new Date();
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            now = LocalDateTime.now();
                        }
                        File file = null;
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            DateTimeFormatter dtf = DateTimeFormatter.ofPattern(dateLocale + "_HH-mm-ss");

                            file = new File(Utils.IMAGES_FOLDER, "HDR_" + dtf.format(now) + ".png");
                        } else {
                            SimpleDateFormat sdf = new SimpleDateFormat(dateLocale + "_HH-mm-ss", Locale.getDefault());
                            file = new File(Utils.IMAGES_FOLDER, "HDR_" + sdf.format(nowDate) + ".png");

                        }
                        //Regular image
                        if (averaged[0].getHeight() == 144 && averaged[0].getWidth() == 160 && crop) {
                            averaged[0] = Bitmap.createBitmap(averaged[0], 16, 16, 128, 112);
                        }
                        //Rotated image
                        else if (averaged[0].getHeight() == 160 && averaged[0].getWidth() == 144 && crop) {
                            averaged[0] = Bitmap.createBitmap(averaged[0], 16, 16, 112, 128);
                        }
                        //Regular Wild frame
                        else if (averaged[0].getHeight() == 224 && averaged[0].getWidth() == 160 && crop) {
                            averaged[0] = Bitmap.createBitmap(averaged[0], 16, 40, 128, 112);
                        }
                        //Rotated Wild frame
                        else if (averaged[0].getHeight() == 160 && averaged[0].getWidth() == 224 && crop) {
                            averaged[0] = Bitmap.createBitmap(averaged[0], 40, 16, 112, 128);
                        }
                        try (FileOutputStream out = new FileOutputStream(file)) {
                            Bitmap savedAveraged = Bitmap.createScaledBitmap(averaged[0], averaged[0].getWidth() * exportSize, averaged[0].getHeight() * exportSize, false);
                            JSONObject hdrPayload = new JSONObject();
                            try {
                                hdrPayload.put("count", selectedImages.size());
                                hdrPayload.put("crop", crop);
                                hdrPayload.put("export_size", exportSize);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("hdr_created", hdrPayload);
                            savedAveraged.compress(Bitmap.CompressFormat.PNG, 100, out);
                            Toast toast = Toast.makeText(getContext(), getString(R.string.toast_saved) + " HDR!", Toast.LENGTH_LONG);
                            toast.show();
                            mediaScanner(file, getContext());
                            showNotification(getContext(), file);

                        } catch (IOException e) {
                            e.printStackTrace();
                        }
                    });
                    builder.setNegativeButton(getString(R.string.cancel), (dialog, which) -> {
                    });
                    loadDialog.setLoadingDialogText("");
                    loadDialog.showDialog();
                    LoadBitmapCacheAsyncTask asyncTask = new LoadBitmapCacheAsyncTask(indexesToLoad, new AsyncTaskCompleteListener<Void>() {
                        @Override
                        public void onTaskComplete(Void result) {
                            List<Bitmap> listBitmaps = new ArrayList<>();

                            for (int i : selectedImages) {
                                Bitmap image = GalleryUtils.getOrLoadBitmap(filteredGbcImages.get(i));
                                if (image == null) continue;
                                image = rotateBitmap(image, (filteredGbcImages.get(i)));
                                listBitmaps.add(image);

                            }
                            try {
                                Bitmap bitmap = averageImages(getContext(), listBitmaps);
                                averaged[0] = bitmap;
                                imageView.setImageBitmap(Bitmap.createScaledBitmap(bitmap, bitmap.getWidth() * 6, bitmap.getHeight() * 6, false));

                                AlertDialog dialog = builder.create();
                                dialog.show();
                            } catch (IllegalArgumentException e) {
                                Utils.toast(getContext(), getString(R.string.sizes_exception));
                            }
                            loadDialog.dismissDialog();
                        }
                    });
                    asyncTask.execute();
                } else
                    Utils.toast(getContext(), getString(R.string.no_selected));
                return true;
            case R.id.action_gif:
                //Using this library https://github.com/nbadal/android-gif-encoder

                if (!selectedImages.isEmpty()) {
                    Activity animationActivity = getActivity();
                    Context animationContext = getContext();
                    if (animationActivity == null || animationContext == null) {
                        return true;
                    }

                    AlertDialog.Builder builder = new AlertDialog.Builder(getContext());
                    builder.setTitle(getString(R.string.animate_item));

                    LayoutInflater inflater = LayoutInflater.from(getContext());
                    View dialogView = inflater.inflate(R.layout.animation_dialog, null);

                    builder.setView(dialogView);
                    TextView tv_animation = dialogView.findViewById(R.id.tv_animation);
                    Button reload_anim = dialogView.findViewById(R.id.btnReload);
                    Switch swLoop = dialogView.findViewById(R.id.swLoop);
                    Switch swBounce = dialogView.findViewById(R.id.swBounce);
                    Switch swSort = dialogView.findViewById(R.id.swSort);
                    Switch swCrop = dialogView.findViewById(R.id.swCrop);
                    Switch swMp4 = dialogView.findViewById(R.id.swMp4);

                        updateAnimationExportSwitch(swMp4,
                            buildAnimationFrameSequence(new ArrayList<>(selectedImages), swSort.isChecked(), swBounce.isChecked()).size(),
                            true);

                        swBounce.setOnCheckedChangeListener((buttonView, isChecked) -> updateAnimationExportSwitch(
                            swMp4,
                            buildAnimationFrameSequence(new ArrayList<>(selectedImages), swSort.isChecked(), swBounce.isChecked()).size(),
                            true));

                    ImageView imageView = dialogView.findViewById(R.id.animation_image);
                    imageView.setAdjustViewBounds(true);
                    imageView.setPadding(30, 10, 30, 10);
                    SeekBar seekBar = dialogView.findViewById(R.id.animation_seekbar);
                    final int[] fps = {10};
                    seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                        @Override
                        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                            fps[0] = progress;
                            tv_animation.setText(fps[0] + " fps");

                        }

                        @Override
                        public void onStartTrackingTouch(SeekBar seekBar) {
                        }

                        @Override
                        public void onStopTrackingTouch(SeekBar seekBar) {
                        }
                    });

                    builder.setPositiveButton(getString(R.string.btn_save), new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            List<Integer> frameSequence = buildAnimationFrameSequence(new ArrayList<>(selectedImages), swSort.isChecked(), swBounce.isChecked());
                            boolean gifAllowed = frameSequence.size() <= MAX_GIF_EXPORT_FRAMES;
                            boolean exportMp4 = swMp4.isChecked() || !gifAllowed;
                            boolean loopAnimation = swLoop.isChecked();
                            boolean cropAnimation = swCrop.isChecked();
                            boolean bounceAnimation = swBounce.isChecked();
                            int frameRate = fps[0];

                            if (!exportMp4 && !gifAllowed) {
                                Utils.toast(animationContext, getString(R.string.animation_mp4_only_limit));
                                return;
                            }

                            loadDialog.setLoadingDialogText("");
                            loadDialog.showDialog();

                            new Thread(() -> {
                                File tempAnimationFile = null;
                                final String savedToast = getString(R.string.toast_saved) + (exportMp4 ? " MP4!" : " GIF!");
                                final String failedToast = getString(R.string.animation_export_failed);
                                try {
                                    String fileName = buildAnimationFileName(exportMp4 ? "ANIM_" : "GIF_", exportMp4 ? ".mp4" : ".gif");
                                    String mimeType = exportMp4 ? "video/mp4" : "image/gif";
                                    tempAnimationFile = File.createTempFile("gbcam_export_", exportMp4 ? ".mp4" : ".gif", animationContext.getCacheDir());

                                    if (exportMp4) {
                                        writeMp4Animation(tempAnimationFile, frameSequence, cropAnimation, frameRate);
                                    } else {
                                        writeGifAnimation(tempAnimationFile, frameSequence, cropAnimation, frameRate, loopAnimation);
                                    }

                                    Utils.SavedExportEntry savedExportEntry = Utils.saveExportToConfiguredLocation(
                                            animationContext,
                                            tempAnimationFile,
                                            fileName,
                                            mimeType,
                                            false
                                    );

                                    JSONObject animPayload = new JSONObject();
                                    try {
                                        animPayload.put("format", exportMp4 ? "mp4" : "gif");
                                        animPayload.put("frame_count", frameSequence.size());
                                        animPayload.put("fps", frameRate);
                                        animPayload.put("loop", loopAnimation);
                                        animPayload.put("bounce", bounceAnimation);
                                        animPayload.put("crop", cropAnimation);
                                        animPayload.put("success", true);
                                    } catch (JSONException ignored) {
                                    }
                                    Telemetry.record("animation_exported", animPayload);

                                    animationActivity.runOnUiThread(() -> {
                                        if (animationActivity.isFinishing() || animationActivity.isDestroyed()) return;
                                        loadDialog.dismissDialog();
                                        showNotification(animationContext, savedExportEntry);
                                        Utils.toast(animationContext, savedToast);
                                    });
                                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                                    // MediaCodec failures (IllegalStateException) and
                                    // a gallery rebuilt mid-export (index shifts)
                                    // are not IOExceptions; without this the raw
                                    // thread crashed the app and stranded the dialog.
                                    e.printStackTrace();
                                    JSONObject animFailPayload = new JSONObject();
                                    try {
                                        animFailPayload.put("format", exportMp4 ? "mp4" : "gif");
                                        animFailPayload.put("frame_count", frameSequence.size());
                                        animFailPayload.put("fps", frameRate);
                                        animFailPayload.put("loop", loopAnimation);
                                        animFailPayload.put("bounce", bounceAnimation);
                                        animFailPayload.put("crop", cropAnimation);
                                        animFailPayload.put("success", false);
                                    } catch (JSONException ignored) {
                                    }
                                    Telemetry.record("animation_exported", animFailPayload);
                                    animationActivity.runOnUiThread(() -> {
                                        if (animationActivity.isFinishing() || animationActivity.isDestroyed()) return;
                                        loadDialog.dismissDialog();
                                        Utils.toast(animationContext, failedToast);
                                    });
                                } finally {
                                    if (tempAnimationFile != null && tempAnimationFile.exists()) {
                                        tempAnimationFile.delete();
                                    }
                                }
                            }).start();

                        }
                    });
                    builder.setNegativeButton(getString(R.string.cancel), new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                        }
                    });

                    AlertDialog animationDialog = builder.create();
                    Runnable renderPreview = () -> {
                        List<Integer> frameSequence = buildAnimationFrameSequence(new ArrayList<>(selectedImages), swSort.isChecked(), swBounce.isChecked());
                        updateAnimationExportSwitch(swMp4, frameSequence.size(), false);
                        List<Integer> previewSequence = buildPreviewFrameSequence(frameSequence);

                        loadDialog.setLoadingDialogText("");
                        loadDialog.showDialog();
                        new Thread(() -> {
                            try {
                                GifDrawable gifDrawable = new GifDrawable(buildGifBytes(previewSequence, fps[0], swLoop.isChecked(), swCrop.isChecked()));
                                gifDrawable.start();
                                animationActivity.runOnUiThread(() -> {
                                    if (animationActivity.isFinishing() || animationActivity.isDestroyed()) return;
                                    imageView.setImageDrawable(gifDrawable);
                                    loadDialog.dismissDialog();
                                    if (!animationDialog.isShowing()) {
                                        animationDialog.show();
                                    }
                                });
                            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                                e.printStackTrace();
                                animationActivity.runOnUiThread(() -> {
                                    if (animationActivity.isFinishing() || animationActivity.isDestroyed()) return;
                                    loadDialog.dismissDialog();
                                    if (!animationDialog.isShowing()) {
                                        animationDialog.show();
                                    }
                                    Utils.toast(animationContext, getString(R.string.animation_export_failed));
                                });
                            }
                        }).start();
                    };

                    reload_anim.setOnClickListener(v -> renderPreview.run());
                    renderPreview.run();

                } else
                    Utils.toast(getContext(), getString(R.string.no_selected));
                return true;
            case R.id.action_json:
                if (!selectedImages.isEmpty()) {
                    Collections.sort(selectedImages);
                    JSONObject jsonObject = new JSONObject();
                    List<Integer> indexesToLoad = new ArrayList<>();
                    for (int i : selectedImages) {
                        String hashCode = filteredGbcImages.get(i).getHashCode();
                        if (imageBitmapCache.get(hashCode) == null) {
                            indexesToLoad.add(i);
                        }
                    }
                    loadDialog.showDialog();
                    LoadBitmapCacheAsyncTask asyncTask = new LoadBitmapCacheAsyncTask(indexesToLoad, result -> {
                        try {
                            JSONObject stateObject = new JSONObject();
                            JSONArray imagesArray = new JSONArray();
                            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss:SSS", Locale.US);
                            for (int i = 0; i < selectedImages.size(); i++) {
                                GbcImage gbcImage = filteredGbcImages.get(selectedImages.get(i));
                                JSONObject imageObject = new JSONObject();
                                imageObject.put("hash", gbcImage.getHashCode());
                                imageObject.put("created", sdf.format(gbcImage.getCreationDate()));
                                imageObject.put("title", gbcImage.getName());
                                imageObject.put("tags", new JSONArray(gbcImage.getTags()));
                                imageObject.put("palette", gbcImage.getPaletteId());
                                imageObject.put("framePalette", gbcImage.getFramePaletteId());
                                imageObject.put("invertFramePalette", gbcImage.isInvertFramePalette());
                                imageObject.put("frame", gbcImage.getFrameId());
                                imageObject.put("invertPalette", gbcImage.isInvertPalette());
                                imageObject.put("lockFrame", gbcImage.isLockFrame());
                                imageObject.put("rotation", gbcImage.getRotation());
                                JSONObject metaObject = new JSONObject();
                                LinkedHashMap lhm = gbcImage.getImageMetadata();

                                if (lhm != null) { //Last seen images don't have metadata
                                    for (Object key : lhm.keySet()) {
                                        if (key.equals("frameIndex")) continue;
                                        Object value = lhm.get(key);
                                        if (value == null) {
                                            continue;
                                        }
                                        if (value instanceof Boolean) {
                                            metaObject.put((String) key, (Boolean) value);
                                        } else if (key.equals("isCopy") || key.equals("cpuFast")) {
                                            metaObject.put((String) key, Boolean.parseBoolean(String.valueOf(value)));
                                        } else {
                                            metaObject.put((String) key, String.valueOf(value));
                                        }
                                    }
                                }
                                imageObject.put("meta", metaObject);
                                imagesArray.put(imageObject);
                            }
                            stateObject.put("images", imagesArray);
                            stateObject.put("lastUpdateUTC", System.currentTimeMillis() / 1000);
                            jsonObject.put("state", stateObject);
                            for (int i = 0; i < selectedImages.size(); i++) {
                                GbcImage gbcImage = filteredGbcImages.get(selectedImages.get(i));
                                String txt = Utils.bytesToHex(gbcImage.getImageBytes());//Sending the original image bytes, not the one with the actual frame
                                StringBuilder sb = new StringBuilder();
                                for (int j = 0; j < txt.length(); j++) {
                                    if (j > 0 && j % 32 == 0) {
                                        sb.append("\n");
                                    }
                                    sb.append(txt.charAt(j));
                                }
                                String tileData = sb.toString();
                                String deflated = encodeData(tileData);
                                jsonObject.put(gbcImage.getHashCode(), deflated);

                            }
                            String jsonString = jsonObject.toString(2);
                            SimpleDateFormat dateFormat = new SimpleDateFormat(dateLocale + "_HH-mm-ss", Locale.getDefault());

                            String fileName = "imagesJson" + dateFormat.format(new Date()) + ".json";

                            if (!Utils.IMAGES_JSON.exists()) {
                                Utils.IMAGES_JSON.mkdirs();
                            }
                            File file = new File(Utils.IMAGES_JSON, fileName);

                            try (FileWriter fileWriter = new FileWriter(file)) {
                                fileWriter.write(jsonString);
                                JSONObject jsonBackupPayload = new JSONObject();
                                try {
                                    jsonBackupPayload.put("count", selectedImages.size());
                                    jsonBackupPayload.put("success", true);
                                } catch (JSONException ignored) {
                                }
                                Telemetry.record("json_backup_exported", jsonBackupPayload);
                                Utils.toast(getContext(), getString(R.string.json_backup_saved) + "\n" + file.getAbsolutePath());
                                showNotification(getContext(), file);
                            } catch (IOException e) {
                                e.printStackTrace();
                                JSONObject jsonBackupFailPayload = new JSONObject();
                                try {
                                    jsonBackupFailPayload.put("count", selectedImages.size());
                                    jsonBackupFailPayload.put("success", false);
                                } catch (JSONException ignored) {
                                }
                                Telemetry.record("json_backup_exported", jsonBackupFailPayload);
                                Utils.toast(getContext(), getString(R.string.json_backup_failed) + "\n" + e.getMessage());
                            }
                        } catch (Exception e) {
                            e.printStackTrace();
                            JSONObject jsonBackupFailPayload = new JSONObject();
                            try {
                                jsonBackupFailPayload.put("count", selectedImages.size());
                                jsonBackupFailPayload.put("success", false);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("json_backup_exported", jsonBackupFailPayload);
                            Utils.toast(getContext(), getString(R.string.json_backup_failed) + "\n" + e.getMessage());
                        }
                        loadDialog.dismissDialog();

                    });
                    asyncTask.execute();
                } else
                    Utils.toast(getContext(), getString(R.string.no_selected));
                return true;
            case R.id.action_gbstorage_sync:
                if (selectionMode[0] && !selectedImages.isEmpty()) {
                    JSONObject syncPayload = new JSONObject();
                    try {
                        syncPayload.put("count", selectedImages.size());
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("gbstorage_selection_sync_started", syncPayload);
                    GbStorageSyncManager.startSelectionSync(getActivity(), selectedImages, filteredGbcImages);
                } else {
                    Utils.toast(getContext(), getString(R.string.no_selected));
                }
                return true;
            case R.id.action_publish_community:
                if (selectionMode[0] && (!selectedImages.isEmpty() || !selectedVideos.isEmpty())) {
                    publishSelectedToCommunity();
                } else {
                    Utils.toast(getContext(), getString(R.string.no_selected));
                }
                return true;
            case R.id.action_rgb:
                if (!selectedImages.isEmpty()) {
                    if (RgbUtils.shouldUseLegacyRgbDialog(selectedImages.size()) || RgbUtils.isBatchRgbSelectionValid(RgbUtils.MODE_RGB, selectedImages.size())) {
                        launchRgbComposition(RgbUtils.MODE_RGB);
                    } else {
                        Utils.toast(getContext(), getString(R.string.select_rgb_batch));
                    }
                } else
                    Utils.toast(getContext(), getString(R.string.no_selected));
                return true;
            case R.id.action_average_rgb:
                if (!selectedImages.isEmpty()) {
                    if (RgbUtils.isBatchRgbSelectionValid(RgbUtils.MODE_AVERAGE_RGB, selectedImages.size())) {
                        launchRgbComposition(RgbUtils.MODE_AVERAGE_RGB);
                    } else {
                        Utils.toast(getContext(), getString(R.string.select_average_rgb));
                    }
                } else
                    Utils.toast(getContext(), getString(R.string.no_selected));
                return true;
            case R.id.action_toggle_info:
                if (showInfo) {
                    showInfo = false;
                } else {
                    showInfo = true;
                }
                updateGridView();
                getActivity().invalidateOptionsMenu();

                return true;
            case R.id.action_fusion:
                if (selectionMode[0]) {
                    if (selectedImages.size() != 2) {
                        Utils.toast(getContext(), getString(R.string.toast_select_two_images));
                    } else {
                        List<Integer> indexesToLoad = new ArrayList<>();
                        for (int i : selectedImages) {
                            String hashCode = filteredGbcImages.get(i).getHashCode();
                            if (imageBitmapCache.get(hashCode) == null) {
                                indexesToLoad.add(i);
                            }
                        }

                        LoadBitmapCacheAsyncTask asyncTask = new LoadBitmapCacheAsyncTask(indexesToLoad, result -> {
                            if (getContext() == null) return;
                            List<Bitmap> bitmapList = new ArrayList<>();

                            for (int i : selectedImages) {
                                Bitmap cachedBitmap = imageBitmapCache.get(filteredGbcImages.get(i).getHashCode());
                                if (cachedBitmap == null) return;
                                Bitmap bitmap = cachedBitmap.copy(cachedBitmap.getConfig(), true);
                                bitmap = rotateBitmap(bitmap, (filteredGbcImages.get(i)));
                                bitmapList.add(bitmap);
                            }

                            AlertDialog.Builder builder = new AlertDialog.Builder(getContext());
                            builder.setTitle(getContext().getString(R.string.menu_fusion));
                            LayoutInflater inflater = LayoutInflater.from(getContext());
                            View dialogView = inflater.inflate(R.layout.dialog_fun, null);

                            builder.setView(dialogView);

                            Button btnSave = dialogView.findViewById(R.id.btn_save_fun);
                            Button btnCancel = dialogView.findViewById(R.id.btn_cancel_fun);
                            RadioButton rb1x1 = dialogView.findViewById(R.id.rb_1x1);
                            RadioButton rbHoriz = dialogView.findViewById(R.id.rb_horiz);
                            RadioButton rbVert = dialogView.findViewById(R.id.rb_vert);
                            Switch swAddGallery = dialogView.findViewById(R.id.sw_add_gallery);

                            final int[] mode = {0};
                            final Bitmap[] mergedBitmap = new Bitmap[1];

                            try {
                                mergedBitmap[0] = fusionBitmap(bitmapList, 0);

                                ImageView ivFun = dialogView.findViewById(R.id.iv_fun);

                                rb1x1.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        mode[0] = 0;
                                        mergedBitmap[0] = fusionBitmap(bitmapList, mode[0]);
                                        ivFun.setImageBitmap(Bitmap.createScaledBitmap(mergedBitmap[0], mergedBitmap[0].getWidth() * 4, mergedBitmap[0].getHeight() * 4, false));

                                    }
                                });
                                rbHoriz.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        mode[0] = 1;
                                        mergedBitmap[0] = fusionBitmap(bitmapList, mode[0]);
                                        ivFun.setImageBitmap(Bitmap.createScaledBitmap(mergedBitmap[0], mergedBitmap[0].getWidth() * 4, mergedBitmap[0].getHeight() * 4, false));

                                    }
                                });
                                rbVert.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        mode[0] = 2;
                                        mergedBitmap[0] = fusionBitmap(bitmapList, mode[0]);
                                        ivFun.setImageBitmap(Bitmap.createScaledBitmap(mergedBitmap[0], mergedBitmap[0].getWidth() * 4, mergedBitmap[0].getHeight() * 4, false));

                                    }
                                });
                                AlertDialog dialog = builder.create();

                                ivFun.setImageBitmap(Bitmap.createScaledBitmap(mergedBitmap[0], mergedBitmap[0].getWidth() * 4, mergedBitmap[0].getHeight() * 4, false));

                                btnCancel.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        dialog.dismiss();
                                    }
                                });
                                GbcImage gbcImage = new GbcImage();
                                final Bitmap[] fusedImage = {null};

                                btnSave.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {

                                        if (swAddGallery.isChecked()) {
                                            // Need to change all images to B&W and redo the collage first for the encoding to work
                                            List<Bitmap> bwBitmapsFun = new ArrayList<>();
                                            for (int i : selectedImages) {
                                                GbcImage gbcImage = filteredGbcImages.get(i);
                                                //Need to change the palette to bw so the encodeImage method works
                                                Bitmap image;
                                                try {
                                                    image = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), gbcImage.isLockFrame(), false);
                                                } catch (IOException e) {
                                                    Log.e("Gallery", "Fusion frame change failed", e);
                                                    toast(getContext(), getContext().getString(R.string.gallery_image_save_error));
                                                    return;
                                                }
                                                image = rotateBitmap(image, gbcImage);
                                                bwBitmapsFun.add(image);
                                            }

                                            fusedImage[0] = fusionBitmap(bwBitmapsFun, mode[0]);
                                            byte[] imageBytes;

                                            try {
                                                if (fusedImage[0].getWidth() != 160 && fusedImage[0].getHeight() == 160) {
                                                    Matrix matrix = new Matrix();
                                                    matrix.postRotate(270);
                                                    fusedImage[0] = Bitmap.createBitmap(fusedImage[0], 0, 0, fusedImage[0].getWidth(), fusedImage[0].getHeight(), matrix, false);
                                                    gbcImage.setRotation(1);
                                                }
                                                imageBytes = Utils.encodeImage(fusedImage[0], "bw");
                                                gbcImage.setImageBytes(imageBytes);
                                                fusedImage[0] = paletteChanger(gbcImage.getPaletteId(), imageBytes, gbcImage.isInvertPalette());
                                                byte[] hash = MessageDigest.getInstance("SHA-256").digest(imageBytes);
                                                String hashHex = Utils.bytesToHex(hash);

                                                boolean alreadyIncluded = false;
                                                for (GbcImage image : gbcImagesList) {
                                                    if (image.getHashCode().equals(hashHex)) {
                                                        alreadyIncluded = true;
                                                        break;
                                                    }
                                                }

                                                //If the image already exists I don't save it. It could be duplicated or add here a method to have different hash for same images
                                                if (!alreadyIncluded) {
                                                    gbcImage.setHashCode(hashHex);
                                                    gbcImage.setName("Fused");

                                                    HashSet tags = new HashSet();
                                                    tags.add("Fusion");
                                                    gbcImage.setTags(tags);
                                                    List<GbcImage> gbcImages = new ArrayList<>();
                                                    List<Bitmap> bitmaps = new ArrayList<>();
                                                    bitmaps.add(fusedImage[0]);
                                                    gbcImages.add(gbcImage);
                                                    new SaveImageAsyncTask(gbcImages, bitmaps, getContext(), null, 0, customGridViewAdapterImage, loadDialog).execute();
                                                    JSONObject fusionAddPayload = new JSONObject();
                                                    try {
                                                        fusionAddPayload.put("mode", mode[0] == 0 ? "1x1" : mode[0] == 1 ? "horizontal" : "vertical");
                                                        fusionAddPayload.put("added_to_gallery", true);
                                                        fusionAddPayload.put("success", true);
                                                    } catch (JSONException ignored) {
                                                    }
                                                    Telemetry.record("fusion_created", fusionAddPayload);
                                                } else {
                                                    toast(getContext(), getContext().getString(R.string.image_exists));
                                                }

                                            } catch (IOException e) {
                                                Log.e("Gallery", "Fusion save failed", e);
                                                toast(getContext(), getContext().getString(R.string.gallery_image_save_error));
                                                return;
                                            } catch (NoSuchAlgorithmException e) {
                                                Log.e("Gallery", "Fusion hashing failed", e);
                                                toast(getContext(), getContext().getString(R.string.gallery_image_save_error));
                                                return;
                                            }
                                        }

                                        LocalDateTime now = null;
                                        Date nowDate = new Date();
                                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                            now = LocalDateTime.now();
                                        }
                                        File file = null;
                                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                            DateTimeFormatter dtf = DateTimeFormatter.ofPattern(dateLocale + "_HH-mm-ss");

                                            file = new File(Utils.IMAGES_FOLDER, "Fusion_" + dtf.format(now) + ".png");
                                        } else {
                                            SimpleDateFormat sdf = new SimpleDateFormat(dateLocale + "_HH-mm-ss", Locale.getDefault());
                                            file = new File(Utils.IMAGES_FOLDER, "Fusion_" + sdf.format(nowDate) + ".png");
                                        }
                                        try (FileOutputStream out = new FileOutputStream(file)) {
                                            Bitmap bitmap = Bitmap.createScaledBitmap(mergedBitmap[0], mergedBitmap[0].getWidth() * exportSize, mergedBitmap[0].getHeight() * exportSize, false);
                                            //Make square if checked in settings
                                            if (exportSquare) {
                                                bitmap = makeSquareImage(bitmap);
                                            }
                                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
                                            JSONObject fusionPayload = new JSONObject();
                                            try {
                                                fusionPayload.put("mode", mode[0] == 0 ? "1x1" : mode[0] == 1 ? "horizontal" : "vertical");
                                                fusionPayload.put("added_to_gallery", swAddGallery.isChecked());
                                                fusionPayload.put("success", true);
                                            } catch (JSONException ignored) {
                                            }
                                            Telemetry.record("fusion_created", fusionPayload);
                                            Toast toast = Toast.makeText(getContext(), getString(R.string.toast_saved) + " Fusion", Toast.LENGTH_LONG);
                                            toast.show();
                                            mediaScanner(file, getContext());
                                            showNotification(getContext(), file);
                                        } catch (IOException e) {
                                            e.printStackTrace();
                                            JSONObject fusionFailPayload = new JSONObject();
                                            try {
                                                fusionFailPayload.put("mode", mode[0] == 0 ? "1x1" : mode[0] == 1 ? "horizontal" : "vertical");
                                                fusionFailPayload.put("added_to_gallery", swAddGallery.isChecked());
                                                fusionFailPayload.put("success", false);
                                            } catch (JSONException ignored) {
                                            }
                                            Telemetry.record("fusion_created", fusionFailPayload);
                                        }
                                    }
                                });


                                dialog.show();
                            } catch (IllegalArgumentException iae) {
                                Utils.toast(getContext(), getString(R.string.sizes_exception));
                                iae.printStackTrace();
                            } catch (Exception e) {
                                e.printStackTrace();
                            }
                        });
                        asyncTask.execute();
                    }
                } else
                    Utils.toast(getContext(), getString(R.string.no_selected));
                return true;
            default:
                break;
        }
        return false;
    }

    @Override
    public void onPrepareOptionsMenu(android.view.Menu menu) {
        super.onPrepareOptionsMenu(menu);
        updateFloatingControls();
        if (galleryViewerRoot != null && galleryViewerRoot.getVisibility() == VISIBLE
                && StaticValues.fab != null) StaticValues.fab.hide();
        MenuItem syncItem = menu.findItem(R.id.action_gbstorage_sync);
        if (syncItem != null) {
            syncItem.setVisible(showGbStorage && selectionMode[0] && !selectedImages.isEmpty());
        }
    }

    private void launchRgbComposition(String mode) {
        List<Integer> indexesToLoad = new ArrayList<>();
        for (int index : selectedImages) {
            String hashCode = filteredGbcImages.get(index).getHashCode();
            if (imageBitmapCache.get(hashCode) == null) {
                indexesToLoad.add(index);
            }
        }

        loadDialog.setLoadingDialogText("");
        loadDialog.showDialog();
        LoadBitmapCacheAsyncTask asyncTask = new LoadBitmapCacheAsyncTask(indexesToLoad, result -> {
            List<Bitmap> bitmapList = new ArrayList<>();
            List<GbcImage> gbcImages = new ArrayList<>();

            for (int index : selectedImages) {
                Bitmap cachedBitmap = imageBitmapCache.get(filteredGbcImages.get(index).getHashCode());
                if (cachedBitmap == null) {
                    Utils.toast(getContext(), getString(R.string.no_selected));
                    loadDialog.dismissDialog();
                    return;
                }

                Bitmap.Config config = cachedBitmap.getConfig() == null ? Bitmap.Config.ARGB_8888 : cachedBitmap.getConfig();
                Bitmap bitmap = cachedBitmap.copy(config, true);
                bitmap = rotateBitmap(bitmap, filteredGbcImages.get(index));
                bitmapList.add(bitmap);
                gbcImages.add(filteredGbcImages.get(index));
            }

            if (!RgbUtils.hasMatchingDimensions(bitmapList)) {
                Utils.toast(getContext(), getString(R.string.sizes_exception));
            } else if (RgbUtils.MODE_RGB.equals(mode) && RgbUtils.shouldUseLegacyRgbDialog(bitmapList.size())) {
                RgbUtils rgbUtils = new RgbUtils(getContext(), bitmapList, false, gbcImages);
                rgbUtils.showRgbDialog(null);
            } else {
                RgbUtils.showBatchComposeDialog(getContext(), bitmapList, false, mode, null);
            }

            loadDialog.dismissDialog();
        });
        asyncTask.execute();
    }


    public static void prevPage() {
        if (currentPage > 0) {
            currentPage--;
            updateGridView();
            editor.putInt("current_page", currentPage);
            editor.apply();
        }
    }

    public static void nextPage() {
        if (currentPage < lastPage) {
            currentPage++;
            updateGridView();
            editor.putInt("current_page", currentPage);
            editor.apply();
        }
    }

    public void updateFromMain(Context context) {
        GalleryFragment target = activeGallery;
        if (target == null || target.getView() == null) return;

        int generation = ++galleryPreparationGeneration;
        galleryPhotosReady = false;
        tv.setText(R.string.loading);
        tv.setVisibility(VISIBLE);
        new AppTask<Void, Void, GalleryData>() {
            @Override
            protected GalleryData doInBackground(Void... params) {
                List<GbcImage> images = new ArrayList<>(Utils.gbcImagesList);
                if (StaticValues.sortModeEnum == StaticValues.SORT_MODE.IMPORT_DATE) {
                    images = new ArrayList<>(StaticValues.db.imageDao().getAll());
                    if (StaticValues.sortDescending) Collections.reverse(images);
                } else if (StaticValues.sortModeEnum == StaticValues.SORT_MODE.TITLE) {
                    sortByTitle(images, StaticValues.sortDescending);
                } else {
                    sortByDate(images, StaticValues.sortDescending);
                }

                LinkedHashSet<String> tags = new LinkedHashSet<>();
                for (GbcImage image : images) {
                    if (image.getTags() != null) tags.addAll(image.getTags());
                }
                List<PanoramaSession> savedPanoramaSessions = StaticValues.db.panoramaSessionDao().getAllSessions();
                List<PanoramaFrame> savedPanoramaFrames = StaticValues.db.panoramaSessionDao().getSavedMediaFrames();
                recoverLegacyPanoramaOutputUris(context, savedPanoramaSessions);
                return new GalleryData(images, tags, savedPanoramaSessions, savedPanoramaFrames);
            }

            @Override
            protected void onPostExecute(GalleryData data) {
                if (generation != galleryPreparationGeneration || activeGallery == null
                        || activeGallery.getView() == null) return;
                Utils.gbcImagesList = Collections.synchronizedList(data.images);
                Utils.tagsHash.clear();
                Utils.tagsHash.addAll(data.tags);
                panoramaSessions = data.panoramaSessions;
                panoramaFrames = data.panoramaFrames;
                HashSet<String> sessionsWithOutput = new HashSet<>();
                for (PanoramaSession session : panoramaSessions) {
                    if (session.getOutputUri() != null) sessionsWithOutput.add(session.getSessionId());
                }
                panoramaSourceMediaIds = new HashSet<>();
                for (PanoramaFrame frame : panoramaFrames) {
                    if (PanoramaFrame.STATUS_SAVED.equals(frame.getCaptureStatus())
                            && frame.getMediaId() != null && sessionsWithOutput.contains(frame.getSessionId())) {
                        panoramaSourceMediaIds.add(frame.getMediaId());
                    }
                }
                for (Iterator<PanoramaSession> it = panoramaSessions.iterator(); it.hasNext(); ) {
                    if (isPanoramaDeleted(context, it.next().getSessionId())) it.remove();
                }
                selectedFilterTags = getSelectedTags();
                hiddenFilterTags = getHiddenTags();
                updateGridView();
                // Telemetry: gallery contents are ready, report the opening
                JSONObject galleryOpenPayload = new JSONObject();
                try {
                    galleryOpenPayload.put("photo_count", Utils.gbcImagesList.size());
                    galleryOpenPayload.put("sort_mode", StaticValues.sortModeEnum.name());
                } catch (JSONException ignored) {
                }
                Telemetry.record("gallery_open", galleryOpenPayload);
                galleryPhotosReady = true;
                maybeOpenRequestedLatestMedia();
            }

            @Override
            protected void onError(Throwable error) {
                Log.e("GalleryFragment", "Could not prepare gallery", error);
                if (generation == galleryPreparationGeneration && activeGallery != null
                        && activeGallery.getView() != null) {
                    tv.setText(R.string.no_images);
                    tv.setVisibility(VISIBLE);
                    galleryPhotosReady = true;
                    maybeOpenRequestedLatestMedia();
                    toast(context, error.getMessage());
                }
            }
        }.execute();
    }

    public static void updateActiveFromMain(Context context) {
        if (activeGallery != null && activeGallery.getView() != null) {
            activeGallery.updateFromMain(context);
        }
    }

    private static final class GalleryData {
        final List<GbcImage> images;
        final LinkedHashSet<String> tags;
        final List<PanoramaSession> panoramaSessions;
        final List<PanoramaFrame> panoramaFrames;

        GalleryData(List<GbcImage> images, LinkedHashSet<String> tags,
                List<PanoramaSession> panoramaSessions, List<PanoramaFrame> panoramaFrames) {
            this.images = images;
            this.tags = tags;
            this.panoramaSessions = panoramaSessions;
            this.panoramaFrames = panoramaFrames;
        }
    }

    private static void recoverLegacyPanoramaOutputUris(Context context, List<PanoramaSession> sessions) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        boolean hasMissingOutputs = false;
        for (PanoramaSession session : sessions) {
            if (isPanoramaDeleted(context, session.getSessionId())) continue;
            if (session.getOutputUri() == null) {
                hasMissingOutputs = true;
                break;
            }
        }
        if (!hasMissingOutputs) return;

        Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String picturesPath = Environment.DIRECTORY_PICTURES + "/GBCamera Manager/";
        LinkedHashMap<String, Uri> panoramaFiles = new LinkedHashMap<>();
        try (Cursor cursor = context.getContentResolver().query(collection,
                new String[]{MediaStore.Images.Media._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.RELATIVE_PATH},
                MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                new String[]{picturesPath}, MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            if (cursor == null) return;
            int idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID);
            int nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME);
            int pathColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH);
            while (cursor.moveToNext()) {
                String name = cursor.getString(nameColumn);
                if (name == null || !name.startsWith("Panorama_") || !name.endsWith(".png")
                        || !picturesPath.equals(cursor.getString(pathColumn))) continue;
                Uri uri = Uri.withAppendedPath(collection, Long.toString(cursor.getLong(idColumn)));
                panoramaFiles.put(name, uri);
            }
        } catch (RuntimeException error) {
            Log.w("GalleryFragment", "Could not locate earlier panorama PNG exports", error);
            return;
        }

        HashSet<String> claimedUris = new HashSet<>();
        for (PanoramaSession session : sessions) {
            if (isPanoramaDeleted(context, session.getSessionId())) continue;
            if (session.getOutputUri() != null) {
                claimedUris.add(session.getOutputUri());
                continue;
            }
            String prefix = "Panorama_" + safePanoramaTitle(session.getTitle()) + "_";
            for (Map.Entry<String, Uri> export : panoramaFiles.entrySet()) {
                String uri = export.getValue().toString();
                if (claimedUris.contains(uri) || !export.getKey().startsWith(prefix)) continue;
                session.setOutputUri(uri);
                StaticValues.db.panoramaSessionDao().setOutputUri(session.getSessionId(), uri,
                        System.currentTimeMillis());
                claimedUris.add(uri);
                break;
            }
        }
    }

    private static boolean isPanoramaDeleted(Context context, String sessionId) {
        return context.getSharedPreferences("gallery_deleted_panoramas", Context.MODE_PRIVATE)
                .getBoolean(sessionId, false);
    }

    private static void setPanoramaDeleted(Context context, String sessionId, boolean deleted) throws IOException {
        if (!context.getSharedPreferences("gallery_deleted_panoramas", Context.MODE_PRIVATE)
                .edit().putBoolean(sessionId, deleted).commit()) {
            throw new IOException("Unable to save deleted panorama state");
        }
    }

    private static String safePanoramaTitle(String title) {
        String safe = title == null ? "Session" : title.trim().replaceAll("[^A-Za-z0-9._-]+", "_");
        safe = safe.replaceAll("^[._-]+|[._-]+$", "");
        return safe.isEmpty() ? "Session" : safe;
    }

    //Method to update the gallery gridview
    public static void updateGridView() {
        // The view statics are released in onDestroyView; a delete or save task
        // finishing after that must not dereference them.
        if (gridView == null || tv == null) return;
        filteredGbcImages = Collections.synchronizedList(new ArrayList<>());
        List<GbcImage> galleryPhotos = new ArrayList<>(Utils.gbcImagesList.size());
        for (GbcImage image : Utils.gbcImagesList) {
            if (!panoramaSourceMediaIds.contains(image.getHashCode())) galleryPhotos.add(image);
        }

        if (selectedFilterTags.isEmpty() && hiddenFilterTags.isEmpty() && !filterByDate) {
            filteredGbcImages = Collections.synchronizedList(galleryPhotos);
        } else {
            for (GbcImage gbcImageToFilter : galleryPhotos) {
                if (checkFilterPass(gbcImageToFilter)) {
                    filteredGbcImages.add(gbcImageToFilter);
                }
            }
        }

        imagesForPage = new ArrayList<>();
        int photoPageSize = Math.max(1, StaticValues.imagesPage);
        itemsPerPage = photoPageSize;
        if (filteredGbcImages.isEmpty()) {
            currentPage = 0;
            lastPage = 0;
            startIndex = 0;
            endIndex = 0;
        } else {
            lastPage = (filteredGbcImages.size() - 1) / photoPageSize;
            currentPage = Math.max(0, Math.min(currentPage, lastPage));
            startIndex = currentPage * photoPageSize;
            endIndex = Math.min(startIndex + photoPageSize, filteredGbcImages.size());
            itemsPerPage = endIndex - startIndex;
        }

        boolean hasPhotoFilters = !selectedFilterTags.isEmpty() || !hiddenFilterTags.isEmpty() || filterByDate;
        galleryTimeline = GalleryTimeline.merge(filteredGbcImages,
            hasPhotoFilters ? Collections.emptyList() : liveVideos,
            CaptureSessionManager.sessions(gridView.getContext()), panoramaSessions, panoramaFrames);
        if (activeGallery != null && activeGallery.activeCaptureSessionLabel != null) {
            activeGallery.updateCaptureSessionLabel(activeGallery.activeCaptureSessionLabel);
        }

        if (galleryTimeline.isEmpty()) {
            if (Utils.gbcImagesList.isEmpty() && liveVideos.isEmpty()) {
                tv.setText(tv.getContext().getString(R.string.no_images));
            } else {
                tv.setText(tv.getContext().getString(R.string.no_filtered_images));
            }
            galleryLoadGeneration++;
            gridView.setAdapter(null);
            updateTitleText();
            return;
        }

        renderGalleryPage();
        updateTitleText();
    }

    @Override
    public void onDestroyView() {
        if (activeGallery == this) {
            activeGallery = null;
            galleryLoadGeneration++;
        }
        try {
            if (usbIoManager != null) {
                usbIoManager.stop();
                usbIoManager = null;
            }
        } catch (Exception ignored) {
        }
        try {
            if (port != null && port.isOpen()) port.close();
        } catch (Exception ignored) {
        }
        try {
            if (connection != null) connection.close();
        } catch (Exception ignored) {
        }
        port = null;
        connection = null;
        if (galleryMediaViewer != null) galleryMediaViewer.hideForGrid();
        if (galleryViewerBackCallback != null) galleryViewerBackCallback.setEnabled(false);
        galleryViewerBackCallback = null;
        galleryMediaViewer = null;
        galleryGridContent = null;
        galleryViewerRoot = null;
        galleryFloatingControls = null;
        // Release the view and activity statics: the late onPostExecute
        // of a delete/save task would otherwise touch dead views and keep
        // the destroyed activity reachable for the life of the process.
        // Users of these statics null-check them.
        tv = null;
        gridView = null;
        galleryActivity = null;
        // Same leak class as above: dialogs and adapters created with the
        // activity context would keep it reachable through these statics.
        // They are all re-created in onCreateView.
        loadDialog = null;
        if (deleteDialog != null) {
            try {
                deleteDialog.dismiss();
            } catch (RuntimeException ignored) {
                // The window may already be gone.
            }
            deleteDialog = null;
        }
        tvResponseBytes = null;
        customGridViewAdapterImage = null;
        super.onDestroyView();
    }

    private boolean connect() {
        manager = (UsbManager) getActivity().getSystemService(Context.USB_SERVICE);
        SerialConnectHelper.OpenedPort opened =
                SerialConnectHelper.openFirstSerialPort(getActivity(), tv, this);
        if (opened.outcome == SerialConnectHelper.OpenedPort.OPEN_FAILED) {
            connection = null;
        } else if (opened.outcome == SerialConnectHelper.OpenedPort.PORT_ERROR) {
            port = null;
            connection = null;
            usbIoManager = null;
        }
        if (opened.outcome != SerialConnectHelper.OpenedPort.OK) return false;
        port = opened.port;
        connection = opened.connection;
        usbIoManager = opened.ioManager;
        return true;
    }

    public static void hideSelectionOptions(Activity activity) {
        showEditMenuButton = false;
        selectedImages.clear();
        selectedVideos.clear();
        selectionMode[0] = false;
        alreadyMultiSelect = false;
        notifyGalleryTimelineAdapter();
        if (StaticValues.fab != null) StaticValues.fab.hide();
        updateTitleText();
        if (activity != null) activity.invalidateOptionsMenu();
    }

    private static void notifyGalleryTimelineAdapter() {
        if (gridView != null && gridView.getAdapter() instanceof UnifiedGalleryAdapter) {
            ((UnifiedGalleryAdapter) gridView.getAdapter()).notifyDataSetChanged();
        }
    }

    /**
     * Publish of the multi-selected media (photos AND live videos) to the
     * community gallery as ONE post (posts v2, GalleryBatchPublisher). The
     * credit fields (title, pseudo) are asked once for the whole post; each
     * photo keeps its own palette credit. When the collector predates the
     * posts endpoint, the publisher falls back to the legacy sequential
     * single-photo publishes (with per-item progress).
     */
    private void publishSelectedToCommunity() {
        List<GbcImage> batch = new ArrayList<>();
        List<Integer> orderedSelection = new ArrayList<>(selectedImages);
        Collections.sort(orderedSelection);
        for (int index : orderedSelection) {
            if (index >= 0 && index < filteredGbcImages.size()) {
                batch.add(filteredGbcImages.get(index));
            }
        }
        List<LiveVideoLibrary.Video> videos = new ArrayList<>(selectedVideos);
        if (batch.isEmpty() && videos.isEmpty()) return;

        // Client-side post limits, with a clear message before anything is
        // rendered or uploaded (the publisher re-checks server-side limits).
        int itemCount = batch.size() + videos.size();
        if (itemCount > GalleryPostPublisher.MAX_POST_ITEMS) {
            Utils.toast(getContext(), getString(R.string.gallery_publish_post_max_items,
                    GalleryPostPublisher.MAX_POST_ITEMS, itemCount));
            return;
        }
        for (LiveVideoLibrary.Video video : videos) {
            long size = GalleryPostPublisher.uriSizeBytes(requireContext(), video.uri);
            if (size > GalleryPostPublisher.MAX_VIDEO_BYTES) {
                Utils.toast(getContext(), getString(R.string.gallery_publish_video_too_large,
                        video.name == null ? "" : video.name));
                return;
            }
        }

        View dialogView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_publish_gallery, null);
        EditText titleInput = dialogView.findViewById(R.id.editPublishTitle);
        EditText pseudoInput = dialogView.findViewById(R.id.editPublishPseudo);
        pseudoInput.setText(PublishedPhotosStore.loadDisplayName(requireContext()));
        TextView consent = dialogView.findViewById(R.id.textPublishConsent);
        consent.setText(getString(R.string.gallery_publish_batch_consent));
        JSONObject openedPayload = new JSONObject();
        try {
            openedPayload.put("batch", true);
            openedPayload.put("count", itemCount);
            openedPayload.put("video_count", videos.size());
        } catch (JSONException ignored) {
        }
        Telemetry.record("gallery_publish_opened", openedPayload);
        final List<GbcImage> publishBatch = batch;
        final List<LiveVideoLibrary.Video> publishVideos = videos;
        new AlertDialog.Builder(requireContext())
                .setTitle(getString(R.string.gallery_publish_batch_title, itemCount))
                .setView(dialogView)
                .setPositiveButton(R.string.gallery_publish_button, (dialog, which) -> {
                    String pseudo = GalleryPublisher.normalizeDisplayName(pseudoInput.getText().toString());
                    // Persist the voluntary pseudo only when the user actually publishes.
                    PublishedPhotosStore.saveDisplayName(requireContext(), pseudo);
                    startSelectionPublish(publishBatch, publishVideos,
                            titleInput.getText().toString(), pseudo);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void startSelectionPublish(List<GbcImage> photos, List<LiveVideoLibrary.Video> videos,
                                       String title, String pseudo) {
        int itemCount = photos.size() + videos.size();
        LoadingDialog progress = new LoadingDialog(requireContext(),
                getString(R.string.gallery_publish_post_progress));
        progress.showDialog();
        List<String> failures = new ArrayList<>();
        GalleryBatchPublisher.publishSelection(requireContext(), photos, videos, title, pseudo,
                new GalleryBatchPublisher.SelectionListener() {
                    @Override
                    public void onPostPublished(String postId, String deleteToken) {
                        if (!isAdded()) return;
                        progress.dismissDialog();
                        // Record the post so "My photos" can open/share and
                        // above all DELETE it (the delete token is shown
                        // once and never leaves this store otherwise).
                        PublishedPhotosStore.add(requireContext(), new PublishedPhotosStore.Entry(
                                postId, title, pseudo, deleteToken,
                                PublishedPhotosStore.Entry.KIND_POST, System.currentTimeMillis()));
                        hideSelectionOptions(getActivity());
                        JSONObject payload = new JSONObject();
                        try {
                            payload.put("count", itemCount);
                            payload.put("photo_count", photos.size());
                            payload.put("video_count", videos.size());
                            payload.put("mode", "post");
                            payload.put("success", true);
                        } catch (JSONException ignored) {
                        }
                        Telemetry.record("gallery_publish_batch", payload);
                        showPostPublishedDialog(GalleryPostPublisher.postPageUrl(postId));
                    }

                    @Override
                    public void onItemDone(int done, int total, String itemName,
                                           String photoId, String errorMessage) {
                        if (!isAdded()) return;
                        progress.setLoadingDialogText(getString(
                                R.string.gallery_publish_batch_progress, done, total));
                        if (errorMessage != null) {
                            failures.add(itemName + " — " + errorMessage);
                        }
                    }

                    @Override
                    public void onFinished(int published, int failed) {
                        if (!isAdded()) return;
                        progress.dismissDialog();
                        JSONObject batchPayload = new JSONObject();
                        try {
                            batchPayload.put("count", itemCount);
                            batchPayload.put("success_count", published);
                            batchPayload.put("failed_count", failed);
                            batchPayload.put("mode", "legacy");
                        } catch (JSONException ignored) {
                        }
                        Telemetry.record("gallery_publish_batch", batchPayload);
                        if (failed == 0) {
                            hideSelectionOptions(getActivity());
                        }
                        showBatchPublishSummary(published, failed, failures);
                    }

                    @Override
                    public void onFailure(String message) {
                        if (!isAdded()) return;
                        progress.dismissDialog();
                        Utils.toast(getContext(), getString(R.string.gallery_publish_failed,
                                message == null ? "" : message));
                    }
                });
    }

    /** One-post success dialog: view the post online, share its link, close. */
    private void showPostPublishedDialog(String url) {
        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.gallery_publish_post_success)
                .setMessage(getString(R.string.gallery_publish_post_summary))
                .setPositiveButton(R.string.gallery_publish_view_online, (dialog, which) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (ActivityNotFoundException | SecurityException error) {
                        Utils.toast(getContext(), getString(R.string.gallery_publish_open_error,
                                error.getMessage() == null ? error.getClass().getSimpleName()
                                        : error.getMessage()));
                    }
                })
                .setNegativeButton(R.string.gallery_publish_share_link, (dialog, which) -> {
                    Intent intent = new Intent(Intent.ACTION_SEND);
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_TEXT,
                            getString(R.string.gallery_publish_share_text_post) + " " + url);
                    try {
                        startActivity(Intent.createChooser(intent, getString(R.string.share)));
                    } catch (ActivityNotFoundException error) {
                        Utils.toast(getContext(), getString(R.string.gallery_publish_open_error,
                                error.getMessage() == null ? error.getClass().getSimpleName()
                                        : error.getMessage()));
                    }
                })
                .setNeutralButton(R.string.gallery_publish_dismiss, null);
        builder.show();
    }

    /** End-of-batch summary: total published, with per-item failure details. */
    private void showBatchPublishSummary(int published, int failed, List<String> failures) {
        int total = published + failed;
        String summary = getString(R.string.gallery_publish_batch_summary, published, total);
        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext())
                .setTitle(failures.isEmpty() ? R.string.gallery_publish_success
                        : R.string.gallery_publish_batch_failed_title)
                .setMessage(summary)
                .setPositiveButton(R.string.gallery_publish_dismiss, null);
        if (!failures.isEmpty()) {
            StringBuilder message = new StringBuilder(summary);
            for (String failure : failures) message.append("\n• ").append(failure);
            builder.setMessage(message);
        }
        builder.show();
    }

    private void toggleGallerySelection(int globalImageIndex) {
        if (!selectionMode[0]) {
            selectedImages.clear();
            selectedVideos.clear();
            selectionMode[0] = true;
            alreadyMultiSelect = false;
        }
        if (selectedImages.contains(globalImageIndex)) {
            selectedImages.remove(Integer.valueOf(globalImageIndex));
        } else {
            selectedImages.add(globalImageIndex);
        }
        if (selectedImages.isEmpty() && selectedVideos.isEmpty()) {
            hideSelectionOptions(getActivity());
            return;
        }
        alreadyMultiSelect = selectedImages.size() + selectedVideos.size() > 1;
        showEditMenuButton = selectedImages.size() + selectedVideos.size() > 1;
        if (StaticValues.fab != null) StaticValues.fab.show();
        updateTitleText();
        if (getActivity() != null) getActivity().invalidateOptionsMenu();
        notifyGalleryTimelineAdapter();
    }

    /**
     * Toggles one live video in the multi-select mode (posts v2). Kept in a
     * parallel list: the other batch tools (delete, collage, sync…) still
     * operate on photo indexes only.
     */
    private void toggleVideoSelection(LiveVideoLibrary.Video video) {
        if (!selectionMode[0]) {
            selectedImages.clear();
            selectedVideos.clear();
            selectionMode[0] = true;
            alreadyMultiSelect = false;
        }
        if (selectedVideos.contains(video)) {
            selectedVideos.remove(video);
        } else {
            selectedVideos.add(video);
        }
        if (selectedImages.isEmpty() && selectedVideos.isEmpty()) {
            hideSelectionOptions(getActivity());
            return;
        }
        alreadyMultiSelect = selectedImages.size() + selectedVideos.size() > 1;
        showEditMenuButton = selectedImages.size() + selectedVideos.size() > 1;
        if (StaticValues.fab != null) StaticValues.fab.show();
        updateTitleText();
        if (getActivity() != null) getActivity().invalidateOptionsMenu();
        notifyGalleryTimelineAdapter();
    }

    @Override
    public void onNewData(byte[] data) {
        String finalHexString = SerialConnectHelper.toSpacedHexString(data);
        Activity activity = getActivity();
        if (!isAdded() || activity == null || tvResponseBytes == null) return;
        activity.runOnUiThread(() -> {
            if (tvResponseBytes != null) tvResponseBytes.append(finalHexString);
        });
    }

    @Override
    public void onRunError(Exception e) {

    }

    private List<Integer> buildAnimationFrameSequence(List<Integer> sourceSelection, boolean sortFrames, boolean bounceFrames) {
        List<Integer> frameSequence = new ArrayList<>(sourceSelection);
        if (sortFrames) {
            Collections.sort(frameSequence);
        }
        if (bounceFrames && frameSequence.size() > 2) {
            for (int i = frameSequence.size() - 2; i > 0; i--) {
                frameSequence.add(frameSequence.get(i));
            }
        }
        return frameSequence;
    }

    private List<Integer> buildPreviewFrameSequence(List<Integer> frameSequence) {
        if (frameSequence.size() <= MAX_ANIMATION_PREVIEW_FRAMES) {
            return new ArrayList<>(frameSequence);
        }

        List<Integer> previewSequence = new ArrayList<>();
        double step = (double) (frameSequence.size() - 1) / (MAX_ANIMATION_PREVIEW_FRAMES - 1);
        int lastIndex = -1;
        for (int i = 0; i < MAX_ANIMATION_PREVIEW_FRAMES; i++) {
            int sampledIndex = (int) Math.round(i * step);
            sampledIndex = Math.min(sampledIndex, frameSequence.size() - 1);
            if (sampledIndex != lastIndex) {
                previewSequence.add(frameSequence.get(sampledIndex));
                lastIndex = sampledIndex;
            }
        }
        return previewSequence;
    }

    private void updateAnimationExportSwitch(Switch swMp4, int frameCount, boolean notifyUser) {
        boolean mp4Only = frameCount > MAX_GIF_EXPORT_FRAMES;
        if (mp4Only) {
            boolean shouldNotify = notifyUser && (!swMp4.isChecked() || swMp4.isEnabled());
            swMp4.setChecked(true);
            swMp4.setEnabled(false);
            if (shouldNotify && getContext() != null) {
                Utils.toast(getContext(), getString(R.string.animation_mp4_only_limit));
            }
        } else {
            swMp4.setEnabled(true);
        }
    }

    private byte[] buildGifBytes(List<Integer> frameSequence, int fps, boolean loopAnimation, boolean cropFrames) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        AnimatedGifEncoder encoder = new AnimatedGifEncoder();
        encoder.setRepeat(loopAnimation ? 0 : -1);
        encoder.setFrameRate(Math.max(1, fps));
        if (!encoder.start(bos)) {
            throw new IOException("Unable to start GIF export");
        }
        for (int frameIndex : frameSequence) {
            Bitmap bitmap = renderAnimationBitmap(frameIndex, cropFrames);
            encoder.addFrame(bitmap);
        }
        if (!encoder.finish()) {
            throw new IOException("Unable to finish GIF export");
        }
        return bos.toByteArray();
    }

    private void writeGifAnimation(File outputFile, List<Integer> frameSequence, boolean cropFrames, int fps, boolean loopAnimation) throws IOException {
        try (FileOutputStream out = new FileOutputStream(outputFile)) {
            AnimatedGifEncoder encoder = new AnimatedGifEncoder();
            encoder.setRepeat(loopAnimation ? 0 : -1);
            encoder.setFrameRate(Math.max(1, fps));
            if (!encoder.start(out)) {
                throw new IOException("Unable to start GIF export");
            }
            for (int frameIndex : frameSequence) {
                Bitmap bitmap = renderAnimationBitmap(frameIndex, cropFrames);
                encoder.addFrame(bitmap);
            }
            if (!encoder.finish()) {
                throw new IOException("Unable to finish GIF export");
            }
        }
    }

    private String buildAnimationFileName(String prefix, String extension) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            LocalDateTime now = LocalDateTime.now();
            DateTimeFormatter dtf = DateTimeFormatter.ofPattern(dateLocale + "_HH-mm-ss");
            return prefix + dtf.format(now) + extension;
        }

        Date nowDate = new Date();
        SimpleDateFormat sdf = new SimpleDateFormat(dateLocale + "_HH-mm-ss", Locale.getDefault());
        return prefix + sdf.format(nowDate) + extension;
    }

    private void writeMp4Animation(File outputFile, List<Integer> frameSequence, boolean cropFrames, int fps) throws IOException {
        if (frameSequence.isEmpty()) {
            throw new IOException("No animation frames to encode");
        }

        Bitmap firstFrame = renderAnimationBitmap(frameSequence.get(0), cropFrames);
        int width = firstFrame.getWidth();
        int height = firstFrame.getHeight();
        if ((width & 1) != 0 || (height & 1) != 0) {
            throw new IOException("MP4 export requires even frame dimensions");
        }

        MediaCodec encoder = MediaCodec.createEncoderByType(MP4_MIME_TYPE);
        MediaMuxer muxer = new MediaMuxer(outputFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
        int[] trackIndexHolder = new int[]{-1};
        boolean[] muxerStartedHolder = new boolean[]{false};

        try {
            int colorFormat = selectMp4ColorFormat(encoder);
            MediaFormat format = MediaFormat.createVideoFormat(MP4_MIME_TYPE, width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat);
            format.setInteger(MediaFormat.KEY_BIT_RATE, calculateMp4Bitrate(width, height, fps));
            format.setInteger(MediaFormat.KEY_FRAME_RATE, Math.max(1, fps));
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();

            long frameDurationUs = 1_000_000L / Math.max(1, fps);
            long presentationTimeUs = 0L;

            for (int framePosition = 0; framePosition < frameSequence.size(); framePosition++) {
                Bitmap bitmap = framePosition == 0
                        ? firstFrame
                        : renderAnimationBitmap(frameSequence.get(framePosition), cropFrames);
                byte[] frameBytes = bitmapToYuv420(bitmap, colorFormat);
                boolean frameQueued = false;
                while (!frameQueued) {
                    int inputBufferIndex = encoder.dequeueInputBuffer(MP4_CODEC_TIMEOUT_US);
                    if (inputBufferIndex >= 0) {
                        ByteBuffer inputBuffer = encoder.getInputBuffer(inputBufferIndex);
                        if (inputBuffer == null) {
                            throw new IOException("Unable to access MP4 input buffer");
                        }
                        inputBuffer.clear();
                        inputBuffer.put(frameBytes);
                        encoder.queueInputBuffer(inputBufferIndex, 0, frameBytes.length, presentationTimeUs, 0);
                        presentationTimeUs += frameDurationUs;
                        frameQueued = true;
                    }
                    drainMp4Encoder(encoder, muxer, bufferInfo, trackIndexHolder, muxerStartedHolder);
                }
            }

            boolean endOfStreamQueued = false;
            boolean endOfStreamReached = false;
            while (!endOfStreamQueued) {
                int inputBufferIndex = encoder.dequeueInputBuffer(MP4_CODEC_TIMEOUT_US);
                if (inputBufferIndex >= 0) {
                    encoder.queueInputBuffer(inputBufferIndex, 0, 0, presentationTimeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    endOfStreamQueued = true;
                }
                endOfStreamReached = drainMp4Encoder(encoder, muxer, bufferInfo, trackIndexHolder, muxerStartedHolder);
            }

            while (!endOfStreamReached) {
                endOfStreamReached = drainMp4Encoder(encoder, muxer, bufferInfo, trackIndexHolder, muxerStartedHolder);
            }

            if (!muxerStartedHolder[0]) {
                throw new IOException("MP4 encoder did not produce a valid output track");
            }
        } finally {
            try {
                encoder.stop();
            } catch (Exception ignored) {
            }
            encoder.release();

            if (muxerStartedHolder[0]) {
                try {
                    muxer.stop();
                } catch (Exception ignored) {
                }
            }
            muxer.release();
        }
    }

    private int selectMp4ColorFormat(MediaCodec encoder) throws IOException {
        MediaCodecInfo.CodecCapabilities capabilities = encoder.getCodecInfo().getCapabilitiesForType(MP4_MIME_TYPE);
        int[] preferredFormats = new int[]{
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedPlanar,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        };
        for (int preferredFormat : preferredFormats) {
            for (int colorFormat : capabilities.colorFormats) {
                if (colorFormat == preferredFormat && isSupportedMp4ColorFormat(colorFormat)) {
                    return colorFormat;
                }
            }
        }
        throw new IOException("No supported YUV420 color format for MP4 export");
    }

    private boolean isSupportedMp4ColorFormat(int colorFormat) {
        return colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                || colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                || colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedPlanar
                || colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                || colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedSemiPlanar;
    }

    private int calculateMp4Bitrate(int width, int height, int fps) {
        return Math.max(width * height * Math.max(1, fps) * 2, 500_000);
    }

    private boolean drainMp4Encoder(MediaCodec encoder, MediaMuxer muxer, MediaCodec.BufferInfo bufferInfo,
                                    int[] trackIndexHolder, boolean[] muxerStartedHolder) throws IOException {
        while (true) {
            int outputBufferIndex = encoder.dequeueOutputBuffer(bufferInfo, MP4_CODEC_TIMEOUT_US);
            if (outputBufferIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                return false;
            } else if (outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (muxerStartedHolder[0]) {
                    throw new IOException("MP4 muxer format changed twice");
                }
                trackIndexHolder[0] = muxer.addTrack(encoder.getOutputFormat());
                muxer.start();
                muxerStartedHolder[0] = true;
            } else if (outputBufferIndex >= 0) {
                ByteBuffer outputBuffer = encoder.getOutputBuffer(outputBufferIndex);
                if (outputBuffer == null) {
                    throw new IOException("Unable to access MP4 output buffer");
                }

                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                    bufferInfo.size = 0;
                }

                if (bufferInfo.size > 0) {
                    if (!muxerStartedHolder[0]) {
                        throw new IOException("MP4 muxer has not started");
                    }

                    outputBuffer.position(bufferInfo.offset);
                    outputBuffer.limit(bufferInfo.offset + bufferInfo.size);
                    muxer.writeSampleData(trackIndexHolder[0], outputBuffer, bufferInfo);
                }

                encoder.releaseOutputBuffer(outputBufferIndex, false);

                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    return true;
                }
            }
        }
    }

    private Bitmap renderAnimationBitmap(int index, boolean cropFrames) throws IOException {
        // The sequence was built when the dialog opened; a background
        // gallery rebuild can shrink the list before the export reaches
        // this frame. Out-of-range becomes a handled IOException.
        if (index < 0 || index >= filteredGbcImages.size()) {
            throw new IOException("Frame index out of range: the gallery changed during export");
        }
        Bitmap sourceBitmap = loadAnimationSourceBitmap(index);
        Bitmap.Config config = sourceBitmap.getConfig() != null ? sourceBitmap.getConfig() : Bitmap.Config.ARGB_8888;
        Bitmap bitmap = sourceBitmap.copy(config, true);
        if (cropFrames) {
            if (bitmap.getHeight() == 144 && bitmap.getWidth() == 160) {
                bitmap = Bitmap.createBitmap(bitmap, 16, 16, 128, 112);
            } else if (bitmap.getHeight() == 224 && crop) {
                bitmap = Bitmap.createBitmap(bitmap, 16, 40, 128, 112);
            }
        }

        bitmap = rotateBitmap(bitmap, filteredGbcImages.get(index));
        return Bitmap.createScaledBitmap(bitmap, bitmap.getWidth() * exportSize, bitmap.getHeight() * exportSize, false);
    }

    private Bitmap loadAnimationSourceBitmap(int index) throws IOException {
        GbcImage gbcImage = filteredGbcImages.get(index);
        String imageHash = gbcImage.getHashCode();

        Bitmap memoryBitmap = imageBitmapCache.get(imageHash);
        if (memoryBitmap != null) {
            return memoryBitmap;
        }

        Bitmap diskBitmap = diskCache.get(imageHash);
        if (diskBitmap != null) {
            return diskBitmap;
        }

        byte[] imageBytes = StaticValues.db.imageDataDao().getDataByImageId(imageHash);
        if (imageBytes == null) {
            throw new IOException("Unable to load image data for animation");
        }

        gbcImage.setImageBytes(imageBytes);
        if (gbcImage.getFramePaletteId() == null) {
            gbcImage.setFramePaletteId("bw");
        }

        Bitmap bitmap = paletteChanger(gbcImage.getPaletteId(), imageBytes, gbcImage.isInvertPalette());
        if (bitmap.getHeight() == 144 && gbcImage.getFrameId() != null) {
            bitmap = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), gbcImage.isLockFrame(), false);
        }
        diskCache.put(imageHash, bitmap);
        return bitmap;
    }

    private byte[] bitmapToYuv420(Bitmap bitmap, int colorFormat) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] argb = new int[width * height];
        bitmap.getPixels(argb, 0, width, 0, 0, width, height);

        byte[] yuv = new byte[width * height * 3 / 2];
        boolean semiPlanar = colorFormat != MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                && colorFormat != MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420PackedPlanar;

        int yIndex = 0;
        int uvIndex = width * height;
        int uIndex = width * height;
        int vIndex = width * height + (width * height / 4);

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int color = argb[y * width + x];
                int r = (color >> 16) & 0xFF;
                int g = (color >> 8) & 0xFF;
                int b = color & 0xFF;

                int yValue = clampToByte(((66 * r + 129 * g + 25 * b + 128) >> 8) + 16);
                int uValue = clampToByte(((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128);
                int vValue = clampToByte(((112 * r - 94 * g - 18 * b + 128) >> 8) + 128);

                yuv[yIndex++] = (byte) yValue;

                if ((y & 1) == 0 && (x & 1) == 0) {
                    if (semiPlanar) {
                        yuv[uvIndex++] = (byte) uValue;
                        yuv[uvIndex++] = (byte) vValue;
                    } else {
                        yuv[uIndex++] = (byte) uValue;
                        yuv[vIndex++] = (byte) vValue;
                    }
                }
            }
        }

        return yuv;
    }

    private int clampToByte(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private Bitmap getPrintBitmap(int colsRowsValue, int lastPicked, boolean swCropCollageChecked, boolean swHorizontalOrientationChecked, boolean swHalfFrameChecked, int extraPaddingMultiplier) {
        final int PRINT_WIDTH = 160; //  Prints need to be 160px in width
        List<Bitmap> collageBwBitmaps = new ArrayList<>();

        // Need to change all images to B&W and redo the collage first for the encoding to work
        for (int i : selectedImages) {
            GbcImage gbcImage = filteredGbcImages.get(i);
            //Need to change the palette to bw so the encodeImage method works
            Bitmap image;
            try {
                image = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), gbcImage.isLockFrame(), false);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }

            image = rotateBitmap(image, gbcImage);

            collageBwBitmaps.add(image);

        }
        if (lastPicked != Color.parseColor("#000000")) {//If border is not black, make it always white.
            lastPicked = Color.parseColor("#FFFFFF");
        }

        Bitmap printBitmap = createCollage(collageBwBitmaps, colsRowsValue, swCropCollageChecked, swHorizontalOrientationChecked, swHalfFrameChecked, extraPaddingMultiplier, lastPicked);

        if (swHorizontalOrientationChecked) {
            Matrix matrix = new Matrix();
            matrix.postRotate(90);
            printBitmap = Bitmap.createBitmap(printBitmap, 0, 0, printBitmap.getWidth(), printBitmap.getHeight(), matrix, false);
        }

        if (printBitmap.getWidth() <= PRINT_WIDTH || (printBitmap.getWidth() > PRINT_WIDTH && colsRowsValue == 1)) {

            //If only 1 column or row, adjust the padding to fit the 160px wide
            int paddingMult = ((PRINT_WIDTH - printBitmap.getWidth()) / 8) / 2;
            if (paddingMult != 0) {
                //Add padding on each side to center it
                printBitmap = addPadding(printBitmap, paddingMult, Color.parseColor("#FFFFFF"));
            }
            return printBitmap;

        } else {
            // Calculate the proportional height
            int originalWidth = printBitmap.getWidth();
            int originalHeight = printBitmap.getHeight();
            float aspectRatio = (float) originalHeight / originalWidth;
            int desiredHeight = Math.round(160 * aspectRatio);

            // Adjust height to be multiple of 16
            while (desiredHeight % 16 != 0) {
                desiredHeight++;
            }
            // Scalate the bitmap to new size
            Bitmap scaledBitmap = Bitmap.createScaledBitmap(printBitmap, 160, desiredHeight, false);

            // If new size if not multiple of 16, add white pixels at the bottom
            if (desiredHeight % 16 != 0) {
                int extraHeight = 16 - (desiredHeight % 16);
                Bitmap adjustedBitmap = Bitmap.createBitmap(scaledBitmap.getWidth(), desiredHeight + extraHeight, scaledBitmap.getConfig());
                Canvas canvas = new Canvas(adjustedBitmap);
                canvas.drawColor(Color.WHITE);
                canvas.drawBitmap(scaledBitmap, 0, 0, null);
                return adjustedBitmap;
            } else {
                return scaledBitmap;
            }
        }

    }

}