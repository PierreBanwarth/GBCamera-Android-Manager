package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

public class GalleryPublisherTest {
    @Test
    public void buildPublishUrlEncodesTitleAndInstallId() {
        String url = GalleryPublisher.buildPublishUrl(
                "https://gbcam.pierrebanwarth.com/", "My sunny day", "install-123");
        assertEquals(
                "https://gbcam.pierrebanwarth.com/api/gallery/photos"
                        + "?title=My+sunny+day&install_id=install-123",
                url);
    }

    @Test
    public void buildPublishUrlSkipsMissingInstallId() {
        String url = GalleryPublisher.buildPublishUrl(
                "https://gbcam.pierrebanwarth.com", "", null);
        assertEquals(
                "https://gbcam.pierrebanwarth.com/api/gallery/photos?title=",
                url);
    }

    @Test
    public void normalizeTitleStripsControlCharsAndTrims() {
        assertEquals("badkept", GalleryPublisher.normalizeTitle("  bad\u0001kept\t \n"));
        assertEquals("", GalleryPublisher.normalizeTitle(null));
        assertEquals("", GalleryPublisher.normalizeTitle("\u007f"));
    }

    @Test
    public void normalizeTitleCapsAtSixtyChars() {
        StringBuilder longTitle = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            longTitle.append('x');
        }
        assertEquals(60, GalleryPublisher.normalizeTitle(longTitle.toString()).length());
    }

    @Test
    public void normalizeTitleKeepsUnicodeText() {
        String unicode = "Coucher de soleil sur Annecy";
        assertEquals(unicode, GalleryPublisher.normalizeTitle(" " + unicode + " "));
        assertFalse(GalleryPublisher.normalizeTitle("h\u00e9llo w\u00f6rld").isEmpty());
    }
}
