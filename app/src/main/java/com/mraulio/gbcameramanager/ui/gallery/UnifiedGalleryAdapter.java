package com.mraulio.gbcameramanager.ui.gallery;

import androidx.cardview.widget.CardView;
import androidx.media3.common.util.UnstableApi;

import static com.mraulio.gbcameramanager.utils.StaticValues.FILTER_FAVOURITE;
import static com.mraulio.gbcameramanager.utils.StaticValues.FILTER_SUPER_FAVOURITE;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.AbsListView;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import com.mraulio.gbcameramanager.R;

import java.util.List;

@UnstableApi
final class UnifiedGalleryAdapter extends BaseAdapter {
    private static final int SESSION_HEADER_ROW_HEIGHT_DP = 56;
    private static final int COLUMN_COUNT = 3;

    interface Listener {
        void onVideoClick(LiveVideoLibrary.Video video);
        void onThumbnailNeeded(GalleryTimeline.Item item, int position);

        /** Multi-select state of one live video (posts v2). */
        default boolean isVideoSelected(LiveVideoLibrary.Video video) {
            return false;
        }

        /**
         * Long-press on one live video tile (posts v2): enters/extends the
         * multi-select. The video tile row owns its click listener
         * ({@link #onVideoClick}), so the GridView's onItemLongClick never
         * fires for videos — the row must also own the long-press, exactly
         * like it owns the tap.
         */
        default void onVideoLongClick(LiveVideoLibrary.Video video) {
        }
    }

    private final Context context;
    private final List<GalleryTimeline.Item> items;
    private final CustomGridViewAdapterImage photoAdapter;
    private final Listener listener;
    private int measuredPhotoWidth = -1;
    private int measuredPhotoHeight;

    UnifiedGalleryAdapter(Context context, List<GalleryTimeline.Item> items,
                          CustomGridViewAdapterImage photoAdapter, Listener listener) {
        this.context = context;
        this.items = items;
        this.photoAdapter = photoAdapter;
        this.listener = listener;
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
        GalleryTimeline.Item item = getItem(position);
        if (item.isSessionHeader()) return item.sessionId.hashCode();
        if (item.isPanoramaImage()) return item.panoramaUri.hashCode();
        return item.isVideo() ? item.video.name.hashCode() : item.photoIndex;
    }

    @Override
    public int getViewTypeCount() {
        return 7;
    }

    @Override
    public int getItemViewType(int position) {
        GalleryTimeline.Item item = getItem(position);
        return item.isPanoramaImage() ? 6 : item.isSessionGap() ? 5 : item.isSessionHeaderFiller() ? 4
            : item.isSpacer() ? 3 : item.isSessionHeader() ? 2 : item.isVideo() ? 1 : 0;
    }

    @Override
    public boolean isEnabled(int position) {
        GalleryTimeline.Item item = getItem(position);
        if (item.isSessionHeader()) return !item.isPanoramaSession();
        return !item.isSpacer() && !item.isSessionHeaderFiller() && !item.isSessionGap();
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        GalleryTimeline.Item item = getItem(position);
        if (item.isSpacer()) {
            View row = convertView == null ? new View(context) : convertView;
            setMediaRowHeight(row, position, parent);
            row.setContentDescription(null);
            return row;
        }
        if (item.isSessionGap()) {
            View row = convertView == null ? new View(context) : convertView;
            int height = Math.round(32 * context.getResources().getDisplayMetrics().density);
            row.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
            row.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            row.setContentDescription(null);
            return row;
        }
        if (item.isSessionHeaderFiller()) {
            View row = convertView == null ? createSessionRuleFiller() : convertView;
            int height = Math.round(SESSION_HEADER_ROW_HEIGHT_DP * context.getResources().getDisplayMetrics().density);
            row.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
            row.setContentDescription(null);
            return row;
        }
        if (item.isSessionHeader()) {
            View row = convertView == null
                ? LayoutInflater.from(context).inflate(R.layout.gallery_session_header, parent, false)
                : convertView;
            TextView title = row.findViewById(R.id.gallerySessionTitle);
            title.setText(item.headerTitle);
            int height = Math.round(SESSION_HEADER_ROW_HEIGHT_DP * context.getResources().getDisplayMetrics().density);
            row.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
            row.setContentDescription(context.getString(R.string.gallery_session_separator, item.headerTitle));
            return row;
        }
        if (item.isPanoramaImage()) {
            View row = convertView == null
                    ? LayoutInflater.from(context).inflate(R.layout.gallery_panorama_tile, parent, false)
                    : convertView;
            ImageView thumbnail = row.findViewById(R.id.galleryPanoramaThumbnail);
            TextView label = row.findViewById(R.id.galleryPanoramaLabel);
            label.setText(R.string.panorama_gallery_badge);
            thumbnail.setImageBitmap(item.thumbnail);
            int tileHeight = mediaThumbnailHeight();
            ViewGroup.LayoutParams thumbnailLayout = thumbnail.getLayoutParams();
            if (thumbnailLayout.height != tileHeight) {
                thumbnailLayout.height = tileHeight;
                thumbnail.setLayoutParams(thumbnailLayout);
            }
            setMediaRowHeight(row, position, parent);
            row.setContentDescription(context.getString(R.string.panorama_gallery_preview,
                    item.headerTitle == null ? context.getString(R.string.menu_camera) : item.headerTitle));
            return row;
        }
        if (!item.isVideo()) {
            View row = photoAdapter.getView(item.photoIndex, convertView, parent);
            // setCardBackgroundColor keeps the rounded CardView corners
            // (setBackgroundColor would replace the rounded card background)
            ((CardView) row).setCardBackgroundColor(context.getColor(R.color.primary_color));
            if (!item.image.getTags().contains(FILTER_FAVOURITE)
                    && !item.image.getTags().contains(FILTER_SUPER_FAVOURITE)) {
                row.findViewById(R.id.imageView).setBackgroundColor(context.getColor(R.color.primary_color));
            }
            setMediaRowHeight(row, position, parent);
            if (item.thumbnail == null) listener.onThumbnailNeeded(item, position);
            return row;
        }

        VideoHolder holder;
        View row = convertView;
        if (row == null) {
            row = LayoutInflater.from(context).inflate(R.layout.gallery_video_tile, parent, false);
            holder = new VideoHolder(row);
            row.setTag(holder);
        } else {
            holder = (VideoHolder) row.getTag();
        }
        if (item.thumbnail == null) {
            holder.thumbnail.setImageResource(R.drawable.gallery_media_placeholder);
            listener.onThumbnailNeeded(item, position);
        } else {
            holder.thumbnail.setImageBitmap(item.thumbnail);
        }
        boolean videoSelected = listener.isVideoSelected(item.video);
        holder.selectionOverlay.setVisibility(videoSelected ? View.VISIBLE : View.GONE);
        holder.selectionCheck.setVisibility(videoSelected ? View.VISIBLE : View.GONE);
        int tileHeight = mediaThumbnailHeight();
        ViewGroup.LayoutParams thumbnailLayout = holder.thumbnail.getLayoutParams();
        if (thumbnailLayout.height != tileHeight) {
            thumbnailLayout.height = tileHeight;
            holder.thumbnail.setLayoutParams(thumbnailLayout);
        }
        setMediaRowHeight(row, position, parent);
        row.setContentDescription(context.getString(R.string.live_video_thumbnail, item.video.name));
        row.setOnClickListener(view -> listener.onVideoClick(item.video));
        row.setOnLongClickListener(view -> {
            listener.onVideoLongClick(item.video);
            // Consumed: without a long-click consumer the row would fall
            // back to its click listener on release and open the viewer.
            return true;
        });
        return row;
    }

    private void setMediaRowHeight(View row, int position, ViewGroup parent) {
        int height = mediaThumbnailHeight();
        // GridView advances using one child's height, so every cell in a row must agree.
        int rowStart = position - position % COLUMN_COUNT;
        int rowEnd = Math.min(rowStart + COLUMN_COUNT, items.size());
        for (int i = rowStart; i < rowEnd; i++) {
            GalleryTimeline.Item item = items.get(i);
            if (item.image != null) {
                int width = parent instanceof GridView ? ((GridView) parent).getColumnWidth()
                        : parent.getMeasuredWidth() / COLUMN_COUNT;
                width = Math.max(1, width);
                if (width != measuredPhotoWidth) {
                    View photo = item == getItem(position) ? row
                            : photoAdapter.getView(item.photoIndex, null, parent);
                    photo.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    measuredPhotoHeight = photo.getMeasuredHeight();
                    measuredPhotoWidth = width;
                }
                height = Math.max(height, measuredPhotoHeight);
                break;
            }
        }
        row.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
    }

    private int mediaThumbnailHeight() {
        return (int) (context.getResources().getDisplayMetrics().widthPixels * 0.29);
    }

    private View createSessionRuleFiller() {
        return new View(context);
    }

    void setPhotoBitmap(int photoPosition, Bitmap bitmap) {
        photoAdapter.setImageBitmap(photoPosition, bitmap);
    }

    Bitmap getPhotoBitmap(int photoPosition) {
        return photoAdapter.getDisplayBitmap(photoPosition);
    }

    private static final class VideoHolder {
        final ImageView thumbnail;
        final View selectionOverlay;
        final ImageView selectionCheck;

        VideoHolder(View row) {
            thumbnail = row.findViewById(R.id.galleryVideoThumbnail);
            selectionOverlay = row.findViewById(R.id.galleryVideoSelectionOverlay);
            selectionCheck = row.findViewById(R.id.galleryVideoSelectionCheck);
        }
    }
}