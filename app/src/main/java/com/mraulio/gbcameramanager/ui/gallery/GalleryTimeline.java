package com.mraulio.gbcameramanager.ui.gallery;

import android.graphics.Bitmap;

import com.mraulio.gbcameramanager.model.GbcImage;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

final class GalleryTimeline {
    static final class Item {
        final GbcImage image;
        final LiveVideoLibrary.Video video;
        final int photoIndex;
        final long timestampMs;
        Bitmap thumbnail;

        private Item(GbcImage image, LiveVideoLibrary.Video video, int photoIndex, long timestampMs) {
            this.image = image;
            this.video = video;
            this.photoIndex = photoIndex;
            this.timestampMs = timestampMs;
        }

        boolean isVideo() {
            return video != null;
        }
    }

    static List<Item> merge(List<GbcImage> photos, List<LiveVideoLibrary.Video> videos) {
        List<Item> items = new ArrayList<>(photos.size() + videos.size());
        for (int index = 0; index < photos.size(); index++) {
            Date creationDate = photos.get(index).getCreationDate();
            items.add(new Item(photos.get(index), null, index,
                    creationDate == null ? 0 : creationDate.getTime()));
        }
        for (LiveVideoLibrary.Video video : videos) {
            items.add(new Item(null, video, -1, videoTimestamp(video.name)));
        }
        items.sort(Comparator.comparingLong((Item item) -> item.timestampMs).reversed());
        return items;
    }

    static Item atPagePosition(List<Item> items, int page, int pageSize, int position) {
        if (page < 0 || pageSize <= 0 || position < 0) return null;
        int index = page * pageSize + position;
        return index < items.size() ? items.get(index) : null;
    }

    private static long videoTimestamp(String name) {
        if (name == null || !name.startsWith("GBCamera_Live_") || name.length() < 33) return 0;
        String timestamp = name.substring("GBCamera_Live_".length(), "GBCamera_Live_".length() + 15);
        try {
            Date parsed = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).parse(timestamp);
            return parsed == null ? 0 : parsed.getTime();
        } catch (ParseException e) {
            return 0;
        }
    }

    private GalleryTimeline() {
    }
}