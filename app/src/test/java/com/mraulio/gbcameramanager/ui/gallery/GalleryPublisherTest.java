package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class GalleryPublisherTest {
    @Test
    public void buildPublishUrlEncodesTitleAndInstallId() {
        String url = GalleryPublisher.buildPublishUrl(
                "https://gbcam.pierrebanwarth.com/", "My sunny day", "install-123", "", "");
        assertEquals(
                "https://gbcam.pierrebanwarth.com/api/gallery/photos"
                        + "?title=My+sunny+day&install_id=install-123",
                url);
    }

    @Test
    public void buildPublishUrlSkipsMissingInstallId() {
        String url = GalleryPublisher.buildPublishUrl(
                "https://gbcam.pierrebanwarth.com", "", null, "", "");
        assertEquals(
                "https://gbcam.pierrebanwarth.com/api/gallery/photos?title=",
                url);
    }

    @Test
    public void buildPublishUrlEncodesDisplayName() {
        String url = GalleryPublisher.buildPublishUrl(
                "https://gbcam.pierrebanwarth.com", "T", "install-1", "Pixèle 42", "");
        assertEquals(
                "https://gbcam.pierrebanwarth.com/api/gallery/photos"
                        + "?title=T&install_id=install-1&display_name=Pix%C3%A8le+42",
                url);
    }

    @Test
    public void buildPublishUrlEncodesPalette() {
        String url = GalleryPublisher.buildPublishUrl(
                "https://gbcam.pierrebanwarth.com", "", "", "", "bw");
        assertEquals(
                "https://gbcam.pierrebanwarth.com/api/gallery/photos?title=&palette=bw",
                url);
    }

    @Test
    public void buildPublishUrlSkipsNullDisplayNameAndPalette() {
        String url = GalleryPublisher.buildPublishUrl(
                "https://gbcam.pierrebanwarth.com", "T", "install-1", null, null);
        assertEquals(
                "https://gbcam.pierrebanwarth.com/api/gallery/photos"
                        + "?title=T&install_id=install-1",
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

    @Test
    public void normalizeDisplayNameStripsControlCharsAndTrims() {
        assertEquals("badkept", GalleryPublisher.normalizeDisplayName("  bad\u0001kept\t \n"));
        assertEquals("", GalleryPublisher.normalizeDisplayName(null));
        assertEquals("", GalleryPublisher.normalizeDisplayName("\u007f"));
        assertFalse(GalleryPublisher.normalizeDisplayName("H\u00e9llo").isEmpty());
    }

    @Test
    public void normalizeDisplayNameCapsAtTwentyFourChars() {
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            longName.append('x');
        }
        assertEquals(24, GalleryPublisher.normalizeDisplayName(longName.toString()).length());
    }

    @Test
    public void normalizePaletteCapsAtThirtyTwoChars() {
        StringBuilder longPalette = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            longPalette.append('x');
        }
        assertEquals(32, GalleryPublisher.normalizePalette(longPalette.toString()).length());
        assertEquals("bw", GalleryPublisher.normalizePalette(" bw "));
    }

    @Test
    public void parsePublishResponseReadsIdAndDeleteToken() throws IOException {
        GalleryPublisher.PublishResult result = GalleryPublisher.parsePublishResponse(
                "{\"id\":\"abc123\",\"title\":\"T\",\"display_name\":\"\",\"theme\":\"\","
                        + "\"featured\":false,\"delete_token\":\"tok_abc\",\"share_url\":\"x\"}");
        assertEquals("abc123", result.photoId);
        assertEquals("tok_abc", result.deleteToken);
    }

    @Test
    public void parsePublishResponseToleratesMissingDeleteToken() throws IOException {
        GalleryPublisher.PublishResult result = GalleryPublisher.parsePublishResponse(
                "{\"id\":\"abc123\"}");
        assertEquals("abc123", result.photoId);
        assertNull(result.deleteToken);
    }

    @Test(expected = IOException.class)
    public void parsePublishResponseThrowsWithoutId() throws IOException {
        GalleryPublisher.parsePublishResponse("{\"delete_token\":\"tok_abc\"}");
    }

    @Test(expected = IOException.class)
    public void parsePublishResponseThrowsOnNullBody() throws IOException {
        GalleryPublisher.parsePublishResponse(null);
    }

    @Test
    public void photoPageUrlIsBuiltFromPhotoId() {
        assertEquals("https://gbcam.pierrebanwarth.com/gallery/photo/abc123",
                GalleryPublisher.photoPageUrl("abc123"));
    }

    @Test
    public void storeJsonRoundTripKeepsEntries() {
        List<PublishedPhotosStore.Entry> entries = new ArrayList<>();
        entries.add(new PublishedPhotosStore.Entry(
                "id-1", "My title", "Pixèle", "tok_secret", 1700000000000L));
        entries.add(new PublishedPhotosStore.Entry("id-2", "", "", "", 0L));

        String json = PublishedPhotosStore.serialize(entries);
        assertTrue(json.contains("\"id\":\"id-1\""));
        assertTrue(json.contains("\"display_name\":\"Pixèle\""));
        assertTrue(json.contains("\"delete_token\":\"tok_secret\""));
        assertTrue(json.contains("\"published_at\":1700000000000"));

        List<PublishedPhotosStore.Entry> parsed = PublishedPhotosStore.deserialize(json);
        assertEquals(2, parsed.size());
        assertEquals("id-1", parsed.get(0).id);
        assertEquals("My title", parsed.get(0).title);
        assertEquals("Pixèle", parsed.get(0).displayName);
        assertEquals("tok_secret", parsed.get(0).deleteToken);
        assertEquals(1700000000000L, parsed.get(0).publishedAt);
        assertEquals("id-2", parsed.get(1).id);
        assertEquals("", parsed.get(1).deleteToken);
    }

    @Test
    public void storeDeserializeToleratesBadInput() {
        assertTrue(PublishedPhotosStore.deserialize(null).isEmpty());
        assertTrue(PublishedPhotosStore.deserialize("").isEmpty());
        assertTrue(PublishedPhotosStore.deserialize("   ").isEmpty());
        assertTrue(PublishedPhotosStore.deserialize("not json").isEmpty());
    }

    @Test
    public void storeSerializeNullListGivesEmptyArray() {
        assertEquals("[]", PublishedPhotosStore.serialize(null));
        assertTrue(PublishedPhotosStore.deserialize(
                PublishedPhotosStore.serialize(null)).isEmpty());
    }

    @Test
    public void storeEntriesKeepTheirKindAndOldEntriesStayPhotos() {
        // New post entries serialize with kind "post".
        PublishedPhotosStore.Entry post = new PublishedPhotosStore.Entry(
                "post-1", "T", "P", "tok", PublishedPhotosStore.Entry.KIND_POST, 1L);
        String json = PublishedPhotosStore.serialize(
                new ArrayList<>(java.util.Collections.singletonList(post)));
        assertTrue(json.contains("\"kind\":\"post\""));
        assertTrue(PublishedPhotosStore.deserialize(json).get(0).isPost());

        // Records written before posts existed deserialize as photos.
        String legacyJson = "[{\"id\":\"ph-1\",\"title\":\"T\",\"display_name\":\"\","
                + "\"delete_token\":\"tok\",\"published_at\":2}]";
        PublishedPhotosStore.Entry legacy =
                PublishedPhotosStore.deserialize(legacyJson).get(0);
        assertEquals("ph-1", legacy.id);
        org.junit.Assert.assertFalse(legacy.isPost());
    }}
