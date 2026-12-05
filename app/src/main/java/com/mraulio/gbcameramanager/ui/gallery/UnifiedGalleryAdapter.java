package com.mraulio.gbcameramanager.ui.gallery;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import com.mraulio.gbcameramanager.R;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

final class UnifiedGalleryAdapter extends BaseAdapter {
    interface Listener {
        void onVideoClick(LiveVideoLibrary.Video video);
    }

    private final Context context;
    private final List<GalleryTimeline.Item> items;
    private final CustomGridViewAdapterImage photoAdapter;
    private final Listener listener;
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());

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
        return item.isVideo() ? item.video.name.hashCode() : item.photoIndex;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return getItem(position).isVideo() ? 1 : 0;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        GalleryTimeline.Item item = getItem(position);
        if (!item.isVideo()) {
            return photoAdapter.getView(photoPosition(position), convertView, parent);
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
        holder.thumbnail.setImageBitmap(item.thumbnail);
        holder.name.setText(item.video.name);
        holder.date.setText(dateFormat.format(new Date(item.timestampMs)));
        row.setContentDescription(context.getString(R.string.live_video_thumbnail, item.video.name));
        row.setOnClickListener(view -> listener.onVideoClick(item.video));
        return row;
    }

    private int photoPosition(int itemPosition) {
        int photoPosition = 0;
        for (int index = 0; index < itemPosition; index++) {
            if (!items.get(index).isVideo()) photoPosition++;
        }
        return photoPosition;
    }

    private static final class VideoHolder {
        final ImageView thumbnail;
        final TextView name;
        final TextView date;

        VideoHolder(View row) {
            thumbnail = row.findViewById(R.id.galleryVideoThumbnail);
            name = row.findViewById(R.id.galleryVideoName);
            date = row.findViewById(R.id.galleryVideoDate);
        }
    }
}