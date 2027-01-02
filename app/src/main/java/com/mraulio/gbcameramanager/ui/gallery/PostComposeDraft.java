package com.mraulio.gbcameramanager.ui.gallery;

import com.mraulio.gbcameramanager.model.GbcImage;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure state of a post being composed from the media viewer ("a post is a
 * COLLECTION of media, not one media"): an ordered draft of 0..6 media
 * (photos and/or live videos) that publishes as ONE community post through
 * {@link GalleryBatchPublisher#publishSelection}.
 *
 * <p>JVM-testable with no Android dependency: the media are plain model
 * objects, the video sizes are injected at add time ({@code -1} when the
 * resolver could not read them) and {@link #validate} mirrors the
 * client-side post limits of {@link GalleryPostPublisher} with clear
 * English errors.</p>
 */
public final class PostComposeDraft {

    /** Contract limit mirrored from the posts endpoint. */
    public static final int MAX_ITEMS = GalleryPostPublisher.MAX_POST_ITEMS;
    /** Size marker for a media whose size could not be read. */
    public static final long UNKNOWN_SIZE = -1L;

    /** One media of the draft: a photo (GbcImage) or a live video. */
    public static final class Entry {
        public final GbcImage photo;
        public final LiveVideoLibrary.Video video;
        final long sizeBytes;

        private Entry(GbcImage photo, LiveVideoLibrary.Video video, long sizeBytes) {
            this.photo = photo;
            this.video = video;
            this.sizeBytes = sizeBytes;
        }

        public static Entry of(GbcImage photo) {
            return new Entry(photo, null, UNKNOWN_SIZE);
        }

        public static Entry of(LiveVideoLibrary.Video video, long sizeBytes) {
            return new Entry(null, video, sizeBytes);
        }

        public boolean isVideo() {
            return video != null;
        }

        /** Display name of the media (empty when unknown). */
        public String name() {
            if (isVideo()) return video.name == null ? "" : video.name;
            String name = photo == null ? null : photo.getName();
            return name == null ? "" : name;
        }

        /**
         * True when both entries carry the same underlying media (same
         * photo object, or same video name+URI) — used to reject duplicates.
         */
        boolean sameMediaAs(Entry other) {
            if (other == null) return false;
            if (isVideo() != other.isVideo()) return false;
            if (isVideo()) {
                boolean sameName = video.name == null
                        ? other.video.name == null : video.name.equals(other.video.name);
                boolean sameUri = video.uri == null
                        ? other.video.uri == null : video.uri.equals(other.video.uri);
                return sameName && sameUri;
            }
            return photo == other.photo;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    public int size() {
        return entries.size();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** True when the draft already holds the maximum of {@link #MAX_ITEMS}. */
    public boolean isFull() {
        return size() >= MAX_ITEMS;
    }

    /** How many more media can still be added (never negative). */
    public int remaining() {
        return Math.max(0, MAX_ITEMS - size());
    }

    public Entry get(int index) {
        return entries.get(index);
    }

    /** True when the candidate is already part of the draft. */
    public boolean contains(Entry candidate) {
        for (Entry entry : entries) {
            if (entry.sameMediaAs(candidate)) return true;
        }
        return false;
    }

    /**
     * True when the candidate can join the draft: the post is not full
     * and the media is not already in it.
     */
    public boolean canAdd(Entry candidate) {
        return candidate != null && !isFull() && !contains(candidate);
    }

    /**
     * Appends one media to the draft (photographic order = tap order).
     * Returns false — without changing the draft — when the post is full
     * or the media is a duplicate.
     */
    public boolean add(Entry candidate) {
        if (!canAdd(candidate)) return false;
        entries.add(candidate);
        return true;
    }

    /**
     * Removes the media at {@code index} and returns the page position the
     * strip should now show (the neighbor that took the removed slot, or
     * the new last page when the last item was removed).
     */
    public int removeAt(int index) {
        if (index < 0 || index >= entries.size()) return CarouselPages.clampPosition(0, size());
        entries.remove(index);
        return CarouselPages.positionAfterRemoval(index, size());
    }

    /** The draft's photos, in draft order (empty list when none). */
    public List<GbcImage> photos() {
        List<GbcImage> photos = new ArrayList<>();
        for (Entry entry : entries) {
            if (!entry.isVideo()) photos.add(entry.photo);
        }
        return photos;
    }

    /** The draft's live videos, in draft order (empty list when none). */
    public List<LiveVideoLibrary.Video> videos() {
        List<LiveVideoLibrary.Video> videos = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.isVideo()) videos.add(entry.video);
        }
        return videos;
    }

    /**
     * Client-side guards before anything is rendered or uploaded —
     * the same rules as {@link GalleryPostPublisher#validatePost}, over
     * the recorded sizes. Returns null when the draft is publishable, or
     * a clear English error message.
     */
    public String validate() {
        if (isEmpty()) {
            return "Empty post";
        }
        if (size() > MAX_ITEMS) {
            return "A post can hold at most " + MAX_ITEMS + " media ("
                    + size() + " selected)";
        }
        long total = 0;
        for (Entry entry : entries) {
            if (entry.isVideo()) {
                if (entry.sizeBytes > GalleryPostPublisher.MAX_VIDEO_BYTES) {
                    return "Video " + entry.name() + " is too large (max "
                            + GalleryPostPublisher.MAX_VIDEO_BYTES + " bytes)";
                }
            } else if (entry.sizeBytes > GalleryPostPublisher.MAX_PHOTO_BYTES) {
                return "Photo " + entry.name() + " is too large (max "
                        + GalleryPostPublisher.MAX_PHOTO_BYTES + " bytes)";
            }
            if (entry.sizeBytes > 0) {
                total += entry.sizeBytes;
                if (total > GalleryPostPublisher.MAX_POST_BYTES) {
                    return "The post is too large (max "
                            + GalleryPostPublisher.MAX_POST_BYTES + " bytes)";
                }
            }
        }
        return null;
    }
}
