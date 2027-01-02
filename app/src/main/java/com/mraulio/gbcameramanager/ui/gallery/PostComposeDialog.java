package com.mraulio.gbcameramanager.ui.gallery;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.util.LruCache;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.utils.AppTask;
import com.mraulio.gbcameramanager.utils.Utils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Instagram-style COMPOSE dialog for publishing from the media viewer
 * ("a post is a COLLECTION of media, not one media"): the currently
 * viewed photo/video is item 1 of a draft post; an "add media" affordance
 * opens a picker over the phone gallery's publishable media (photos and
 * live videos, multi-select like the gallery grid) capped at
 * {@link PostComposeDraft#MAX_ITEMS} items; the draft shows as a
 * swipeable strip (ViewPager2) with page dots and a remove affordance
 * for the current item. Publish hands the whole draft (photos + videos
 * + shared credit fields) back through {@link Listener#onPublishDraft};
 * the caller routes it through
 * {@link GalleryBatchPublisher#publishSelection} so it leaves as ONE post.
 *
 * <p>The cap, duplicate and size-guard logic lives in the pure
 * {@link PostComposeDraft}; the page/dot rules in {@link CarouselPages}.</p>
 */
@UnstableApi
final class PostComposeDialog {

    /** Publish button of the compose dialog: the whole draft as one post. */
    interface Listener {
        void onPublishDraft(List<GbcImage> photos, List<LiveVideoLibrary.Video> videos,
                            String title, String pseudo);
    }

    private final Activity activity;
    private final List<GalleryTimeline.Item> galleryItems;
    private final PostComposeDraft draft = new PostComposeDraft();
    private final AlertDialog dialog;
    private final ViewPager2 pager;
    private final CarouselDots dots;
    private final ImageButton removeButton;
    private final Button addMediaButton;
    private final TextView mediaCount;
    private final StripAdapter stripAdapter;
    /** Small per-dialog thumbnail cache for the picker tiles. */
    private final LruCache<String, Bitmap> pickerThumbCache =
            new LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };

    private PostComposeDialog(Activity activity, List<GalleryTimeline.Item> galleryItems,
                              GalleryTimeline.Item current, Listener listener) {
        this.activity = activity;
        this.galleryItems = galleryItems;
        draft.add(entryOf(current));

        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_compose_post, null);
        pager = view.findViewById(R.id.composeMediaPager);
        dots = new CarouselDots(view.findViewById(R.id.composeMediaDots));
        removeButton = view.findViewById(R.id.btnComposeRemove);
        addMediaButton = view.findViewById(R.id.btnComposeAddMedia);
        mediaCount = view.findViewById(R.id.tvComposeMediaCount);
        TextView titleInput = view.findViewById(R.id.editPublishTitle);
        TextView pseudoInput = view.findViewById(R.id.editPublishPseudo);
        pseudoInput.setText(PublishedPhotosStore.loadDisplayName(activity));
        stripAdapter = new StripAdapter();
        pager.setAdapter(stripAdapter);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                refreshDraftUi();
            }
        });
        removeButton.setOnClickListener(v -> removeCurrent());
        addMediaButton.setOnClickListener(v -> showAddMediaPicker());

        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.gallery_compose_title)
                .setView(view)
                .setPositiveButton(R.string.gallery_publish_button, (d, which) -> {
                    String pseudo = GalleryPublisher.normalizeDisplayName(
                            pseudoInput.getText().toString());
                    listener.onPublishDraft(draft.photos(), draft.videos(),
                            titleInput.getText().toString(), pseudo);
                })
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.setOnShowListener(d -> refreshDraftUi());
    }

    /**
     * Opens the compose dialog with the currently viewed media as item 1
     * of the draft post. The timeline items feed the add-media picker.
     */
    static void show(Activity activity, List<GalleryTimeline.Item> viewerItems,
                     GalleryTimeline.Item current, Listener listener) {
        if (current == null || (current.image == null && !current.isVideo())) return;
        List<GalleryTimeline.Item> publishable = new ArrayList<>();
        for (GalleryTimeline.Item item : viewerItems) {
            if (item.image != null || item.isVideo()) publishable.add(item);
        }
        new PostComposeDialog(activity, publishable, current, listener).dialog.show();
    }

    /** Draft entry of one timeline item (video sizes checked up front). */
    private PostComposeDraft.Entry entryOf(GalleryTimeline.Item item) {
        if (item.isVideo()) {
            return PostComposeDraft.Entry.of(item.video,
                    GalleryPostPublisher.uriSizeBytes(activity, item.video.uri));
        }
        return PostComposeDraft.Entry.of(item.image);
    }

    /** Refreshes every draft-driven piece of the dialog's UI. */
    private void refreshDraftUi() {
        int position = CarouselPages.clampPosition(pager.getCurrentItem(), draft.size());
        if (draft.size() > 0 && pager.getCurrentItem() != position) {
            pager.setCurrentItem(position, false);
        }
        stripAdapter.notifyDataSetChanged();
        dots.update(draft.size(), position);
        removeButton.setVisibility(draft.size() > 1 ? View.VISIBLE : View.GONE);
        addMediaButton.setEnabled(!draft.isFull());
        mediaCount.setText(draft.size() + "/" + PostComposeDraft.MAX_ITEMS);
        Button publish = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (publish != null) publish.setEnabled(!draft.isEmpty());
    }

    /** Removes the draft item currently shown in the strip. */
    private void removeCurrent() {
        if (draft.size() <= 1) return;
        int next = draft.removeAt(pager.getCurrentItem());
        pager.setCurrentItem(next, false);
        refreshDraftUi();
    }

    // ------------------------------------------------------------------
    // Draft strip (ViewPager2): one page per draft item, previews only.
    // ------------------------------------------------------------------

    private final class StripAdapter extends RecyclerView.Adapter<StripPageHolder> {

        @NonNull
        @Override
        public StripPageHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View page = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_compose_media_page, parent, false);
            page.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return new StripPageHolder(page);
        }

        @Override
        public void onBindViewHolder(@NonNull StripPageHolder holder, int position) {
            PostComposeDraft.Entry entry = draft.get(position);
            holder.videoBadge.setVisibility(entry.isVideo() ? View.VISIBLE : View.GONE);
            holder.image.setTag(position);
            holder.image.setContentDescription(activity.getString(
                    R.string.gallery_compose_page, position + 1, draft.size()));
            loadStripThumbnail(entry, position, holder.image);
        }

        @Override
        public int getItemCount() {
            return draft.size();
        }
    }

    private final class StripPageHolder extends RecyclerView.ViewHolder {
        final ImageView image;
        final View videoBadge;

        StripPageHolder(View itemView) {
            super(itemView);
            image = itemView.findViewById(R.id.composePageImage);
            videoBadge = itemView.findViewById(R.id.composePageVideoBadge);
        }
    }

    /** Loads one draft item's preview (photo or video poster) into the strip. */
    private void loadStripThumbnail(final PostComposeDraft.Entry entry, final int position,
                                    final ImageView imageView) {
        Context appContext = activity.getApplicationContext();
        new AppTask<Void, Void, Bitmap>() {
            @Override
            protected Bitmap doInBackground(Void... params) {
                if (entry.isVideo()) {
                    return GalleryFragment.loadVideoThumbnail(appContext, entry.video.uri);
                }
                Bitmap bitmap = Utils.imageBitmapCache.get(entry.photo.getHashCode());
                if (bitmap == null || bitmap.isRecycled()) {
                    bitmap = GalleryUtils.loadBitmap(entry.photo);
                }
                return bitmap == null ? null : Utils.rotateBitmap(bitmap, entry.photo);
            }

            @Override
            protected void onPostExecute(Bitmap bitmap) {
                if (bitmap == null || bitmap.isRecycled()) return;
                if (imageView.getTag() instanceof Integer
                        && !((Integer) imageView.getTag()).equals(position)) return;
                imageView.setImageBitmap(bitmap);
            }

            @Override
            protected void onError(Throwable error) {
                Log.w("PostComposeDialog", "Could not load draft media preview", error);
            }
        }.execute();
    }

    // ------------------------------------------------------------------
    // Add-media picker: multi-select grid over the phone gallery's
    // publishable media, same look as the gallery grid tiles.
    // ------------------------------------------------------------------

    private void showAddMediaPicker() {
        if (draft.isFull()) {
            Utils.toast(activity, activity.getString(R.string.gallery_publish_post_max_items,
                    PostComposeDraft.MAX_ITEMS, draft.size()));
            return;
        }
        final List<GalleryTimeline.Item> candidates = new ArrayList<>();
        for (GalleryTimeline.Item item : galleryItems) {
            if (!draft.contains(entryOf(item))) candidates.add(item);
        }
        if (candidates.isEmpty()) return;
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_compose_picker, null);
        TextView hint = view.findViewById(R.id.tvComposePickerHint);
        hint.setText(activity.getString(R.string.gallery_compose_picker_hint,
                draft.remaining(), PostComposeDraft.MAX_ITEMS));
        GridView grid = view.findViewById(R.id.composePickerGrid);
        final PickerAdapter adapter = new PickerAdapter(candidates);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, cell, position, id) -> adapter.toggle(position));
        new AlertDialog.Builder(activity)
                .setTitle(R.string.gallery_compose_picker_title)
                .setView(view)
                .setPositiveButton(R.string.gallery_compose_picker_add, (d, which) -> {
                    for (GalleryTimeline.Item picked : adapter.pickedInOrder()) {
                        draft.add(entryOf(picked));
                    }
                    refreshDraftUi();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Multi-select grid of one candidate media per tile (photos + videos). */
    private final class PickerAdapter extends BaseAdapter {
        private final List<GalleryTimeline.Item> items;
        /** Tapped candidates in tap order (draft order on confirm). */
        private final Set<Integer> picked = new LinkedHashSet<>();

        PickerAdapter(List<GalleryTimeline.Item> items) {
            this.items = items;
        }

        List<GalleryTimeline.Item> pickedInOrder() {
            List<GalleryTimeline.Item> result = new ArrayList<>();
            for (int position : picked) result.add(items.get(position));
            return result;
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public GalleryTimeline.Item getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        /** Toggles one candidate, enforcing the post's item cap up front. */
        void toggle(int position) {
            if (picked.contains(position)) {
                picked.remove(position);
                notifyDataSetChanged();
                return;
            }
            if (draft.size() + picked.size() >= PostComposeDraft.MAX_ITEMS) {
                Utils.toast(activity, activity.getString(
                        R.string.gallery_publish_post_max_items,
                        PostComposeDraft.MAX_ITEMS, draft.size() + picked.size()));
                return;
            }
            GalleryTimeline.Item item = getItem(position);
            if (item.isVideo()) {
                long size = GalleryPostPublisher.uriSizeBytes(activity, item.video.uri);
                if (size > GalleryPostPublisher.MAX_VIDEO_BYTES) {
                    Utils.toast(activity, activity.getString(
                            R.string.gallery_publish_video_too_large,
                            item.video.name == null ? "" : item.video.name));
                    return;
                }
            }
            picked.add(position);
            notifyDataSetChanged();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View tile = convertView == null ? LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_compose_picker_tile, parent, false) : convertView;
            GalleryTimeline.Item item = getItem(position);
            boolean selected = picked.contains(position);
            tile.findViewById(R.id.composePickerOverlay)
                    .setVisibility(selected ? View.VISIBLE : View.GONE);
            tile.findViewById(R.id.composePickerCheck)
                    .setVisibility(selected ? View.VISIBLE : View.GONE);
            tile.findViewById(R.id.composePickerVideoBadge)
                    .setVisibility(item.isVideo() ? View.VISIBLE : View.GONE);
            ImageView thumbnail = tile.findViewById(R.id.composePickerThumbnail);
            thumbnail.setTag(position);
            loadPickerThumbnail(item, position, thumbnail);
            return tile;
        }
    }

    /** Loads one picker tile's small thumbnail (per-dialog cache first). */
    private void loadPickerThumbnail(final GalleryTimeline.Item item, final int position,
                                     final ImageView imageView) {
        final String cacheKey = item.isVideo() ? "video:" + item.video.uri
                : "photo:" + item.image.getHashCode();
        Bitmap cached = pickerThumbCache.get(cacheKey);
        if (cached != null) {
            imageView.setImageBitmap(cached);
            return;
        }
        Context appContext = activity.getApplicationContext();
        new AppTask<Void, Void, Bitmap>() {
            @Override
            protected Bitmap doInBackground(Void... params) {
                Bitmap bitmap;
                if (item.isVideo()) {
                    bitmap = GalleryFragment.loadVideoThumbnail(appContext, item.video.uri);
                } else {
                    bitmap = Utils.imageBitmapCache.get(item.image.getHashCode());
                    if (bitmap == null || bitmap.isRecycled()) {
                        bitmap = GalleryUtils.loadBitmap(item.image);
                    }
                    if (bitmap != null) bitmap = Utils.rotateBitmap(bitmap, item.image);
                }
                if (bitmap == null) return null;
                int target = Math.round(192
                        * appContext.getResources().getDisplayMetrics().density);
                if (bitmap.getWidth() > target) {
                    float scale = target / (float) bitmap.getWidth();
                    bitmap = Bitmap.createScaledBitmap(bitmap, target,
                            Math.round(bitmap.getHeight() * scale), false);
                }
                return bitmap;
            }

            @Override
            protected void onPostExecute(Bitmap bitmap) {
                if (bitmap == null || bitmap.isRecycled()) return;
                pickerThumbCache.put(cacheKey, bitmap);
                if (imageView.getTag() instanceof Integer
                        && !((Integer) imageView.getTag()).equals(position)) return;
                imageView.setImageBitmap(bitmap);
            }

            @Override
            protected void onError(Throwable error) {
                Log.w("PostComposeDialog", "Could not load picker thumbnail", error);
            }
        }.execute();
    }
}
