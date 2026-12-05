package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.mraulio.gbcameramanager.model.GbcImage;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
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