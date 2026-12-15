package com.mraulio.gbcameramanager.ui.gallery;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;

import com.mraulio.gbcameramanager.model.GbcImage;

import java.util.List;

/**
 * The most recent gallery media (photo or live video), used by the live
 * camera viewfinder to show a thumbnail of the last capture. The selection
 * mirrors what the gallery viewer opens for the same media.
 */
@OptIn(markerClass = UnstableApi.class)
public final class LatestMedia {
    private final GbcImage photo;
    private final LiveVideoLibrary.Video video;

    private LatestMedia(GbcImage photo, LiveVideoLibrary.Video video) {
        this.photo = photo;
        this.video = video;
    }

    public boolean isVideo() {
        return video != null;
    }

    public GbcImage getPhoto() {
        return photo;
    }

    public LiveVideoLibrary.Video getVideo() {
        return video;
    }

    /** Picks the newest of the given photos and videos, or null when both are empty. */
    public static LatestMedia pick(List<GbcImage> photos, List<LiveVideoLibrary.Video> videos) {
        GbcImage newestPhoto = newestPhoto(photos);
        LiveVideoLibrary.Video newestVideo = newestVideo(videos);
        long photoTimestamp = newestPhoto == null ? Long.MIN_VALUE : photoTimestamp(newestPhoto);
        long videoTimestamp = newestVideo == null ? Long.MIN_VALUE
                : GalleryTimeline.videoTimestamp(newestVideo.name);
        // On equal timestamps (a photo and a video saved the same second) the
        // photo wins, matching GalleryTimeline's stable sort where photos are
        // added before videos within a group.
        if (newestVideo != null && videoTimestamp > photoTimestamp) {
            return new LatestMedia(null, newestVideo);
        }
        if (newestPhoto != null) return new LatestMedia(newestPhoto, null);
        return null;
    }

    private static GbcImage newestPhoto(List<GbcImage> photos) {
        GbcImage newest = null;
        long newestTimestamp = Long.MIN_VALUE;
        if (photos == null) return null;
        for (GbcImage photo : photos) {
            long timestamp = photoTimestamp(photo);
            if (timestamp >= newestTimestamp) {
                newestTimestamp = timestamp;
                newest = photo;
            }
        }
        return newest;
    }

    private static long photoTimestamp(GbcImage photo) {
        return photo.getCreationDate() == null ? 0 : photo.getCreationDate().getTime();
    }

    private static LiveVideoLibrary.Video newestVideo(List<LiveVideoLibrary.Video> videos) {
        LiveVideoLibrary.Video newest = null;
        long newestTimestamp = Long.MIN_VALUE;
        if (videos == null) return null;
        for (LiveVideoLibrary.Video video : videos) {
            long timestamp = GalleryTimeline.videoTimestamp(video.name);
            if (timestamp >= newestTimestamp) {
                newestTimestamp = timestamp;
                newest = video;
            }
        }
        return newest;
    }

    /**
     * Decodes a display thumbnail of this media off the caller's thread.
     * Returns null when the thumbnail cannot be produced.
     */
    public Bitmap loadThumbnail(Context context) {
        try {
            if (isVideo()) {
                return GalleryFragment.loadVideoThumbnail(context, video.uri);
            }
            return UpdateGridViewAsyncTask.loadBitmap(photo);
        } catch (RuntimeException error) {
            return null;
        }
    }
}
