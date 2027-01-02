package com.mraulio.gbcameramanager.ui.community;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Locale;

/**
 * JVM tests for the pure helpers of {@link CommunityGalleryClient}: URL
 * building (list/mine/like/delete), query encoding, relative image_url
 * resolution and created_at parsing/formatting — no org.json, no
 * android.jar (same separation as GalleryPublisherTest).
 */
public class CommunityGalleryClientTest {

    private static final String BASE = "https://gbcam.pierrebanwarth.com";

    // ------------------------------------------------------------------
    // URL building
    // ------------------------------------------------------------------

    @Test
    public void buildListUrlUsesDefaultsAndEncodesSort() {
        assertEquals(BASE + "/api/gallery/photos?limit=60&offset=0&sort=recent",
                CommunityGalleryClient.buildListUrl(BASE, "recent", 60, 0));
    }

    @Test
    public void buildListUrlHandlesTrailingSlashAndPagination() {
        assertEquals(BASE + "/api/gallery/photos?limit=30&offset=60&sort=likes",
                CommunityGalleryClient.buildListUrl(BASE + "/", "likes", 30, 60));
    }

    @Test
    public void buildListUrlClampsLimitToCollectorRange() {
        // Below 1 falls back to the default page size.
        assertEquals(BASE + "/api/gallery/photos?limit=60&offset=0&sort=recent",
                CommunityGalleryClient.buildListUrl(BASE, "recent", 0, 0));
        // Above the collector maximum (120).
        assertEquals(BASE + "/api/gallery/photos?limit=120&offset=0&sort=recent",
                CommunityGalleryClient.buildListUrl(BASE, "recent", 500, 0));
    }

    @Test
    public void buildListUrlClampsNegativeOffset() {
        assertEquals(BASE + "/api/gallery/photos?limit=60&offset=0&sort=featured",
                CommunityGalleryClient.buildListUrl(BASE, "featured", 60, -5));
    }

    @Test
    public void buildListUrlFallsBackToRecentForUnknownSort() {
        assertEquals(BASE + "/api/gallery/photos?limit=60&offset=0&sort=recent",
                CommunityGalleryClient.buildListUrl(BASE, null, 60, 0));
        assertEquals(BASE + "/api/gallery/photos?limit=60&offset=0&sort=recent",
                CommunityGalleryClient.buildListUrl(BASE, "random", 60, 0));
    }

    @Test
    public void buildMineUrlEncodesInstallId() {
        assertEquals(BASE + "/api/gallery/mine?install_id=install-123",
                CommunityGalleryClient.buildMineUrl(BASE, "install-123"));
    }

    @Test
    public void buildMineUrlEncodesSpecialCharacters() {
        // Same encoding as GalleryPublisher: URLEncoder writes spaces as '+'.
        assertEquals(BASE + "/api/gallery/mine?install_id=a%2Bb+c",
                CommunityGalleryClient.buildMineUrl(BASE, "a+b c"));
    }

    @Test
    public void buildMineUrlSkipsMissingInstallId() {
        assertEquals(BASE + "/api/gallery/mine",
                CommunityGalleryClient.buildMineUrl(BASE, null));
        assertEquals(BASE + "/api/gallery/mine",
                CommunityGalleryClient.buildMineUrl(BASE, "  "));
    }

    @Test
    public void buildLikeUrlAppendsEndpoint() {
        assertEquals(BASE + "/api/gallery/photos/abc123/like",
                CommunityGalleryClient.buildLikeUrl(BASE, "abc123"));
    }

    @Test
    public void buildDeleteUrlAppendsEndpoint() {
        assertEquals(BASE + "/api/gallery/photos/abc123",
                CommunityGalleryClient.buildDeleteUrl(BASE, "abc123"));
    }

    @Test
    public void buildUrlsHandleTrailingSlashBase() {
        assertEquals(BASE + "/api/gallery/photos/x/like",
                CommunityGalleryClient.buildLikeUrl(BASE + "//", "x"));
        assertEquals(BASE + "/api/gallery/photos/x",
                CommunityGalleryClient.buildDeleteUrl(BASE + "/", "x"));
    }

    @Test
    public void buildUrlsEncodePathSegments() {
        assertEquals(BASE + "/api/gallery/photos/a%20b/like",
                CommunityGalleryClient.buildLikeUrl(BASE, "a b"));
    }

    // ------------------------------------------------------------------
    // Relative image_url resolution
    // ------------------------------------------------------------------

    @Test
    public void resolveImageUrlResolvesCollectorRelativePath() {
        assertEquals(BASE + "/api/gallery/photos/abc123/image",
                CommunityGalleryClient.resolveImageUrl(BASE, "/api/gallery/photos/abc123/image"));
    }

    @Test
    public void resolveImageUrlHandlesTrailingSlashBaseAndRelativeWithoutSlash() {
        assertEquals(BASE + "/api/gallery/photos/abc123/image",
                CommunityGalleryClient.resolveImageUrl(BASE + "/", "api/gallery/photos/abc123/image"));
        assertEquals(BASE + "/api/gallery/photos/abc123/image",
                CommunityGalleryClient.resolveImageUrl(BASE, "/api/gallery/photos/abc123/image"));
    }

    @Test
    public void resolveImageUrlKeepsAbsoluteUrls() {
        assertEquals("https://example.com/photo.png",
                CommunityGalleryClient.resolveImageUrl(BASE, "https://example.com/photo.png"));
        assertEquals("http://example.com/photo.png",
                CommunityGalleryClient.resolveImageUrl(BASE, "http://example.com/photo.png"));
    }

    @Test
    public void resolveImageUrlHandlesEmptyValues() {
        assertEquals("", CommunityGalleryClient.resolveImageUrl(BASE, null));
        assertEquals("", CommunityGalleryClient.resolveImageUrl(BASE, "  "));
        assertEquals("", CommunityGalleryClient.resolveImageUrl(null, "/api/x"));
    }

    // ------------------------------------------------------------------
    // created_at parsing/formatting
    // ------------------------------------------------------------------

    @Test
    public void parseCreatedAtMsReadsUtcTimestamp() {
        // 2026-01-02T03:04:05Z = 1767323045000 ms (UTC).
        assertEquals(1767323045000L,
                CommunityGalleryClient.parseCreatedAtMs("2026-01-02T03:04:05Z"));
    }

    @Test
    public void parseCreatedAtMsIgnoresInvalidInput() {
        assertEquals(0, CommunityGalleryClient.parseCreatedAtMs(null));
        assertEquals(0, CommunityGalleryClient.parseCreatedAtMs(""));
        assertEquals(0, CommunityGalleryClient.parseCreatedAtMs("not-a-date"));
        assertEquals(0, CommunityGalleryClient.parseCreatedAtMs("2026-13-45T99:99:99Z"));
    }

    @Test
    public void formatCreatedAtProducesLocalizedDate() {
        String formatted = CommunityGalleryClient.formatCreatedAt("2026-01-02T03:04:05Z", Locale.FRANCE);
        assertTrue(formatted.contains("2026"));
        assertTrue(formatted.toLowerCase(Locale.ROOT).contains("janv."));
    }

    @Test
    public void formatCreatedAtEmptyForInvalidInput() {
        assertEquals("", CommunityGalleryClient.formatCreatedAt(null, Locale.US));
        assertEquals("", CommunityGalleryClient.formatCreatedAt("garbage", Locale.US));
    }

    // ------------------------------------------------------------------
    // Downscale helper
    // ------------------------------------------------------------------

    @Test
    public void computeInSampleSizeHalvesLargeImages() {
        // 640x576 PNG, 256px thumbnails: sample 2 keeps 320x288 >= 256.
        assertEquals(2, CommunityGalleryClient.computeInSampleSize(640, 576, 256));
        // Full size for the detail dialog target.
        assertEquals(1, CommunityGalleryClient.computeInSampleSize(640, 576, 1280));
        // Never below 1, even for tiny images or zero dimensions.
        assertEquals(1, CommunityGalleryClient.computeInSampleSize(100, 100, 256));
        assertEquals(1, CommunityGalleryClient.computeInSampleSize(0, 0, 256));
    }

    // ------------------------------------------------------------------
    // Posts v2 (multi-media posts)
    // ------------------------------------------------------------------

    @Test
    public void buildPostsListUrlClampsLimitAndOffset() {
        // The posts endpoint paginates at 30 max, default 20.
        assertEquals(BASE + "/api/gallery/posts?limit=30&offset=0",
                CommunityGalleryClient.buildPostsListUrl(BASE, 60, 0));
        assertEquals(BASE + "/api/gallery/posts?limit=20&offset=0",
                CommunityGalleryClient.buildPostsListUrl(BASE, 0, 0));
        assertEquals(BASE + "/api/gallery/posts?limit=10&offset=40",
                CommunityGalleryClient.buildPostsListUrl(BASE, 10, 40));
        assertEquals(BASE + "/api/gallery/posts?limit=10&offset=0",
                CommunityGalleryClient.buildPostsListUrl(BASE, 10, -5));
    }

    @Test
    public void buildPostLikeAndDeleteUrls() {
        assertEquals(BASE + "/api/gallery/posts/p1/like",
                CommunityGalleryClient.buildPostLikeUrl(BASE, "p1"));
        assertEquals(BASE + "/api/gallery/posts/p1",
                CommunityGalleryClient.buildPostDeleteUrl(BASE, "p1"));
    }

    @Test
    public void legacyPhotoIsWrappedAsAOneItemPost() {
        CommunityGalleryClient.Photo photo = new CommunityGalleryClient.Photo(
                "ph1", "Title", "Pseudo", "bw", "theme-1",
                "/api/gallery/photos/ph1/image", "2026-01-02T03:04:05Z", true, 7, 0);
        CommunityGalleryClient.Post post = CommunityGalleryClient.postFromLegacyPhoto(photo);
        assertEquals("ph1", post.id);
        assertEquals("Title", post.title);
        assertEquals("Pseudo", post.displayName);
        assertEquals("theme-1", post.theme);
        assertEquals(7, post.likes);
        assertTrue(post.featured);
        assertEquals(1, post.items.size());
        CommunityGalleryClient.PostItem item = post.items.get(0);
        assertEquals("ph1", item.id);
        assertEquals(CommunityGalleryClient.KIND_PHOTO, item.kind);
        assertEquals("bw", item.palette);
        assertEquals("/api/gallery/photos/ph1/image", item.url);
    }

    @Test
    public void postMediaUrlResolvesAgainstTheServerBase() {
        assertEquals(BASE + "/api/gallery/posts/p1/media/i1",
                CommunityGalleryClient.resolveImageUrl(BASE,
                        "/api/gallery/posts/p1/media/i1"));
    }}
