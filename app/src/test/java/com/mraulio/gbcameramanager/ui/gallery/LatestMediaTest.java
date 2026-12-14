package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.mraulio.gbcameramanager.model.GbcImage;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/** Selection of the newest gallery media shown in the live camera viewfinder thumbnail. */
public class LatestMediaTest {

    private static final String VIDEO_11H = "GBCamera_Live_20261204_110000_ab12cd34.mp4";
    private static final String VIDEO_14H = "GBCamera_Live_20261204_140000_ef56gh78.mp4";

    @Test
    public void returnsNullWhenThereIsNoMedia() {
        assertNull(LatestMedia.pick(Collections.emptyList(), Collections.emptyList()));
        assertNull(LatestMedia.pick(null, null));
    }

    @Test
    public void picksTheNewestPhoto() {
        GbcImage older = photo("older", videoTimestamp(VIDEO_11H) - 3600000L);
        GbcImage newer = photo("newer", videoTimestamp(VIDEO_11H) + 3600000L);
        LatestMedia latest = LatestMedia.pick(Arrays.asList(older, newer), Collections.emptyList());
        assertTrue(latest != null && !latest.isVideo());
        assertEquals("newer", latest.getPhoto().getName());
    }

    @Test
    public void picksTheNewestVideoWhenNoPhotoIsNewer() {
        GbcImage photo = photo("photo", videoTimestamp(VIDEO_11H) - 3600000L);
        LatestMedia latest = LatestMedia.pick(Collections.singletonList(photo),
                Collections.singletonList(video(VIDEO_11H)));
        assertTrue(latest != null && latest.isVideo());
        assertEquals(VIDEO_11H, latest.getVideo().name);
    }

    @Test
    public void picksTheNewestPhotoWhenItIsNewerThanEveryVideo() {
        GbcImage photo = photo("photo", videoTimestamp(VIDEO_11H) + 3600000L);
        LatestMedia latest = LatestMedia.pick(Collections.singletonList(photo),
                Collections.singletonList(video(VIDEO_11H)));
        assertTrue(latest != null && !latest.isVideo());
        assertEquals("photo", latest.getPhoto().getName());
    }

    @Test
    public void picksThePhotoOnEqualTimestampsLikeTheGallerySort() {
        // GalleryTimeline merges photos before videos and sorts stably, so a
        // photo saved at the exact video timestamp is the one the viewer opens.
        GbcImage photo = photo("photo", videoTimestamp(VIDEO_11H));
        LatestMedia latest = LatestMedia.pick(Collections.singletonList(photo),
                Collections.singletonList(video(VIDEO_11H)));
        assertTrue(latest != null && !latest.isVideo());
        assertEquals("photo", latest.getPhoto().getName());
        assertFalse(latest.isVideo());
    }

    @Test
    public void treatsUnknownVideoTimestampsAsOldest() {
        GbcImage photo = photo("photo", videoTimestamp(VIDEO_11H));
        LatestMedia latest = LatestMedia.pick(Collections.singletonList(photo),
                Collections.singletonList(video("unrelated_name.mp4")));
        assertTrue(latest != null && !latest.isVideo());
        assertEquals("photo", latest.getPhoto().getName());
    }

    @Test
    public void treatsPhotosWithoutCreationDateAsOldest() {
        GbcImage undated = new GbcImage();
        undated.setName("undated");
        undated.setCreationDate(null);
        LatestMedia latest = LatestMedia.pick(Collections.singletonList(undated),
                Collections.singletonList(video(VIDEO_11H)));
        assertTrue(latest != null && latest.isVideo());
    }

    @Test
    public void picksTheNewestMediaAmongManyPhotosAndVideos() {
        List<GbcImage> photos = Arrays.asList(
                photo("p1", videoTimestamp(VIDEO_14H) - 7200000L),
                photo("p2", videoTimestamp(VIDEO_14H) - 3600000L));
        List<LiveVideoLibrary.Video> videos = Arrays.asList(video(VIDEO_11H), video(VIDEO_14H));
        LatestMedia latest = LatestMedia.pick(photos, videos);
        assertTrue(latest != null && latest.isVideo());
        assertEquals(VIDEO_14H, latest.getVideo().name);
    }

    private static long videoTimestamp(String name) {
        return GalleryTimeline.videoTimestamp(name);
    }

    private static LiveVideoLibrary.Video video(String name) {
        return new LiveVideoLibrary.Video(name, null);
    }

    private static GbcImage photo(String name, long timestampMs) {
        GbcImage image = new GbcImage();
        image.setName(name);
        image.setCreationDate(new Date(timestampMs));
        return image;
    }
}
