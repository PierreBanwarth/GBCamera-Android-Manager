package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.PanoramaSession;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import com.mraulio.gbcameramanager.sessions.CaptureSessionManager.CaptureSession;
import java.util.Date;
import java.util.List;

public class GalleryTimelineTest {
    @Test
    public void mergesPhotosAndVideosNewestFirstWithoutChangingPhotoIndexes() {
        GbcImage olderPhoto = photo("older", "2026-12-04T08:00:00Z");
        GbcImage newerPhoto = photo("newer", "2026-12-04T12:00:00Z");
        LiveVideoLibrary.Video video = new LiveVideoLibrary.Video("GBCamera_Live_20261204_110000_ab12cd34.mp4", null);

        List<GalleryTimeline.Item> items = GalleryTimeline.merge(Arrays.asList(olderPhoto, newerPhoto),
                Collections.singletonList(video));

        assertEquals(3, items.size());
        assertEquals("newer", items.get(0).image.getName());
        assertTrue(items.get(1).isVideo());
        assertEquals(0, items.get(2).photoIndex);
        assertEquals("older", items.get(2).image.getName());
    }

    @Test
    public void resolvesLocalGridPositionAgainstTheCombinedPage() {
        List<GalleryTimeline.Item> items = GalleryTimeline.merge(Collections.emptyList(), Arrays.asList(
                video("first"), video("second"), video("third")));

        assertEquals("third", GalleryTimeline.atPagePosition(items, 1, 2, 0).video.name);
        assertEquals(null, GalleryTimeline.atPagePosition(items, 1, 2, 1));
    }

    @Test
    public void createsChronologicalViewerSequenceWithoutGridPlaceholders() {
        GbcImage photo = photo("photo", "2026-12-04T10:00:00Z");
        LiveVideoLibrary.Video video = video("GBCamera_Live_20261204_140000_ab12cd34.mp4");
        PanoramaSession panorama = new PanoramaSession();
        panorama.setSessionId("panorama-1");
        panorama.setTitle("panorama");
        panorama.setCreatedAtMs(java.time.Instant.parse("2026-12-04T11:00:00Z").toEpochMilli());
        panorama.setOutputUri("content://panorama");
        List<GalleryTimeline.Item> items = GalleryTimeline.merge(Collections.singletonList(photo),
                Collections.singletonList(video), Collections.emptyList(),
                Collections.singletonList(panorama), Collections.emptyList());

        List<GalleryTimeline.Item> viewerItems = GalleryTimeline.newestFirst(items);

        assertEquals(3, viewerItems.size());
        assertTrue(viewerItems.get(0).isVideo());
        assertTrue(viewerItems.get(1).isPanoramaImage());
        assertEquals("photo", viewerItems.get(2).image.getName());
    }

    @Test
    public void insertsOneTitleSeparatorBeforeMediaFromEachSession() {
        GbcImage sessionPhoto = photo("Concert_01", "2026-12-04T08:00:00Z");
        GbcImage olderPhoto = photo("Imported photo", "2026-12-04T07:00:00Z");
        LiveVideoLibrary.Video sessionVideo = video("Concert_GBCamera_Live_20261204_110000_ab12cd34.mp4");
        CaptureSession session = new CaptureSession("session-1", "Concert du samedi", "Concert", 0);

        List<GalleryTimeline.Item> items = GalleryTimeline.merge(Arrays.asList(sessionPhoto, olderPhoto),
                Collections.singletonList(sessionVideo), Collections.singletonList(session));

        assertTrue(items.get(0).isSessionHeaderFiller());
        assertTrue(!items.get(0).isSpacer());
        assertTrue(items.get(1).isSessionHeader());
        assertEquals("Concert du samedi", items.get(1).headerTitle);
        assertTrue(items.get(2).isSessionHeaderFiller());
        assertTrue(!items.get(2).isSpacer());
        assertTrue(items.get(3).isVideo());
        assertEquals("Concert_01", items.get(4).image.getName());
        assertEquals("Imported photo", items.get(5).image.getName());
        assertTrue(!items.get(5).isSessionHeader());
        }

        @Test
        public void putsUntaggedPhotosAfterPhotosWithTags() {
        GbcImage untaggedPhoto = photo("untagged", "2026-12-04T12:00:00Z");
        GbcImage taggedPhoto = photo("tagged", "2026-12-04T08:00:00Z");
        taggedPhoto.addTag("Favorite");

        List<GalleryTimeline.Item> items = GalleryTimeline.merge(
            Arrays.asList(untaggedPhoto, taggedPhoto), Collections.emptyList());

        assertEquals("tagged", items.get(0).image.getName());
        assertEquals(1, items.get(0).photoIndex);
        assertEquals("untagged", items.get(1).image.getName());
        assertEquals(0, items.get(1).photoIndex);
    }

    @Test
    public void addsAFullBlankRowBeforeTheNextSessionHeader() {
        CaptureSession first = new CaptureSession("first", "Session One", "one", 0);
        CaptureSession second = new CaptureSession("second", "Session Two", "two", 0);
        List<GalleryTimeline.Item> items = GalleryTimeline.merge(Arrays.asList(
                photo("one_1", "2026-12-04T12:00:00Z"),
                photo("one_2", "2026-12-04T11:00:00Z"),
                photo("one_3", "2026-12-04T10:00:00Z"),
                photo("two_1", "2026-12-04T09:00:00Z")), Collections.emptyList(),
                Arrays.asList(first, second));

        assertTrue(items.get(6).isSessionGap());
        assertTrue(items.get(7).isSessionGap());
        assertTrue(items.get(8).isSessionGap());
        assertTrue(items.get(10).isSessionHeader());
        assertEquals("Session Two", items.get(10).headerTitle);
    }

    private static LiveVideoLibrary.Video video(String name) {
        return new LiveVideoLibrary.Video(name, null);
    }

    private static GbcImage photo(String name, String timestamp) {
        GbcImage image = new GbcImage();
        image.setName(name);
        image.setCreationDate(Date.from(java.time.Instant.parse(timestamp)));
        return image;
    }
}