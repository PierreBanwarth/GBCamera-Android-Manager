package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * JVM tests for the pure helpers of {@link GalleryPostPublisher}: posts
 * URL building, palette CSV (one per media), client-side post limit
 * guards and the nested publish response parsing (the post id must never
 * be confused with an item id).
 */
public class GalleryPostPublisherTest {

    private static final long MB = 1024L * 1024L;

    /** Fake media: the length is what the guards read (no buffer needed). */
    private static GalleryPostPublisher.Media media(String kind, String palette, long length) {
        return new GalleryPostPublisher.Media(kind, palette, "x.png", "image/png",
                new MultipartFormWriter.ByteSource() {
                    @Override
                    public long length() {
                        return length;
                    }

                    @Override
                    public java.io.InputStream open() {
                        return new java.io.ByteArrayInputStream(new byte[0]);
                    }
                });
    }

    private static List<GalleryPostPublisher.Media> mediaOf(GalleryPostPublisher.Media... items) {
        return Arrays.asList(items);
    }

    @Test
    public void buildPostsUrlTrimsTrailingSlash() {
        assertEquals("https://gbcam.pierrebanwarth.com/api/gallery/posts",
                GalleryPostPublisher.buildPostsUrl("https://gbcam.pierrebanwarth.com/"));
        assertEquals("https://gbcam.pierrebanwarth.com/api/gallery/posts",
                GalleryPostPublisher.buildPostsUrl("https://gbcam.pierrebanwarth.com"));
        assertEquals("/api/gallery/posts",
                GalleryPostPublisher.buildPostsUrl(null));
        assertEquals("/api/gallery/posts",
                GalleryPostPublisher.buildPostsUrl(""));
    }

    @Test
    public void postPageUrlIsBuiltFromPostId() {
        assertEquals("https://gbcam.pierrebanwarth.com/gallery/post/p1",
                GalleryPostPublisher.postPageUrl("p1"));
    }

    @Test
    public void palettesCsvHasOneEntryPerMediaInOrder() {
        List<GalleryPostPublisher.Media> media = new ArrayList<>();
        media.add(GalleryPostPublisher.Media.photo(0, "bw", new byte[1]));
        media.add(media("video", null, 10)); // videos have no palette
        media.add(GalleryPostPublisher.Media.photo(2, "dmz", new byte[1]));
        assertEquals("bw,,dmz", GalleryPostPublisher.buildPalettesCsv(media));
        assertEquals("", GalleryPostPublisher.buildPalettesCsv(new ArrayList<>()));
        assertEquals("", GalleryPostPublisher.buildPalettesCsv(null));
    }

    @Test
    public void validatePostAcceptsSixMediaUnderTheLimits() {
        List<GalleryPostPublisher.Media> media = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            media.add(GalleryPostPublisher.Media.photo(i, "bw", new byte[1]));
        }
        assertNull(GalleryPostPublisher.validatePost(media));
    }

    @Test
    public void validatePostRejectsEmptyPost() {
        assertTrue(GalleryPostPublisher.validatePost(new ArrayList<>()).contains("Empty"));
        assertTrue(GalleryPostPublisher.validatePost(null).contains("Empty"));
    }

    @Test
    public void validatePostRejectsMoreThanSixMedia() {
        List<GalleryPostPublisher.Media> media = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            media.add(GalleryPostPublisher.Media.photo(i, "bw", new byte[1]));
        }
        String error = GalleryPostPublisher.validatePost(media);
        assertTrue(error, error.contains("at most 6"));
    }

    @Test
    public void validatePostRejectsOversizedPhoto() {
        String error = GalleryPostPublisher.validatePost(
                mediaOf(media("photo", "bw", 2 * MB + 1)));
        assertTrue(error, error.contains("too large"));
    }

    @Test
    public void validatePostRejectsOversizedVideo() {
        String error = GalleryPostPublisher.validatePost(
                mediaOf(media("video", "", 64 * MB + 1)));
        assertTrue(error, error.contains("too large"));
    }

    @Test
    public void validatePostRejectsTooLargeTotal() {
        // Three 33MB videos fit the per-item limit but bust the post total.
        List<GalleryPostPublisher.Media> media = mediaOf(
                media("video", "", 33 * MB),
                media("video", "", 33 * MB),
                media("video", "", 33 * MB));
        String error = GalleryPostPublisher.validatePost(media);
        assertTrue(error, error.contains("post is too large"));
    }

    @Test
    public void parseResponseReadsPostIdInsideTheNestedPostObject() throws IOException {
        String body = "{\"status\":\"published\",\"post\":{\"id\":\"post_123\","
                + "\"title\":\"T\",\"display_name\":\"P\",\"theme\":\"\","
                + "\"created_at\":\"2026-01-01T00:00:00Z\",\"likes\":0,"
                + "\"items\":[{\"id\":\"item_a\",\"kind\":\"photo\",\"palette\":\"bw\","
                + "\"width\":640,\"height\":576,\"url\":\"/api/gallery/posts/post_123/media/item_a\"},"
                + "{\"id\":\"item_b\",\"kind\":\"video\"}],"
                + "\"delete_token\":\"tok_1\","
                + "\"share_url\":\"https://gbcam.pierrebanwarth.com/gallery/post/post_123\"}}";
        GalleryPostPublisher.PublishResult result =
                GalleryPostPublisher.parsePostPublishResponse(body);
        assertEquals("post_123", result.postId);
        assertEquals("tok_1", result.deleteToken);
    }

    @Test
    public void parseResponseToleratesMissingItemsAndToken() throws IOException {
        String body = "{\"status\":\"published\",\"post\":{\"id\":\"p9\",\"items\":[]}}";
        GalleryPostPublisher.PublishResult result =
                GalleryPostPublisher.parsePostPublishResponse(body);
        assertEquals("p9", result.postId);
        assertNull(result.deleteToken);
    }

    @Test
    public void parseResponseNeverConfusesAnItemIdWithThePostId() throws IOException {
        // The id is searched between the post marker and the items array, so
        // item ids never win even when the post id appears nowhere else.
        String body = "{\"status\":\"published\",\"post\":{\"id\":\"p7\","
                + "\"items\":[{\"id\":\"item_a\"},{\"id\":\"item_b\"}]}}";
        GalleryPostPublisher.PublishResult result =
                GalleryPostPublisher.parsePostPublishResponse(body);
        assertEquals("p7", result.postId);
    }

    @Test(expected = IOException.class)
    public void parseResponseThrowsWithoutPost() throws IOException {
        GalleryPostPublisher.parsePostPublishResponse("{\"status\":\"published\"}");
    }

    @Test(expected = IOException.class)
    public void parseResponseThrowsOnNullBody() throws IOException {
        GalleryPostPublisher.parsePostPublishResponse(null);
    }
}
