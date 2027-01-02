package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.mraulio.gbcameramanager.model.GbcImage;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * JVM tests for the batch-publish sequencing (pure loop over an injected
 * step — no Android, no network).
 */
public class GalleryBatchPublisherTest {

    private static GbcImage image(String hash, String name) {
        GbcImage image = new GbcImage();
        image.setHashCode(hash);
        image.setName(name);
        return image;
    }

    /** Step that completes synchronously, optionally failing some images. */
    private static class FakeStep implements GalleryBatchPublisher.Step {
        final List<String> started = new ArrayList<>();
        final java.util.Set<String> failingHashes;
        final List<GalleryPublisher.Listener> pending = new ArrayList<>();

        FakeStep(String... failingHashes) {
            this.failingHashes = new java.util.HashSet<>(Arrays.asList(failingHashes));
        }

        @Override
        public void publish(GbcImage image, GalleryPublisher.Listener listener) {
            started.add(image.getHashCode());
            if (failingHashes.isEmpty()) {
                // synchronous completion: exercises the full chain at once
                listener.onPublished("id-" + image.getHashCode(), "token");
            } else {
                pending.add(listener);
            }
        }
    }

    @Test
    public void publishesSequentiallyInOrderWithProgress() {
        List<GbcImage> images = Arrays.asList(image("a", "A"), image("b", "B"), image("c", "C"));
        List<String> doneNames = new ArrayList<>();
        List<String> doneIds = new ArrayList<>();
        List<int[]> progress = new ArrayList<>();
        int[] finished = {-1, -1};
        GalleryBatchPublisher.publishAll(images, new GalleryBatchPublisher.Listener() {
            @Override
            public void onItemDone(int done, int total, GbcImage image,
                                  String photoId, String errorMessage) {
                doneNames.add(image.getName());
                doneIds.add(photoId);
                progress.add(new int[]{done, total});
                assertNull(errorMessage);
            }

            @Override
            public void onFinished(int published, int failed) {
                finished[0] = published;
                finished[1] = failed;
            }
        }, (image, listener) -> listener.onPublished("id-" + image.getHashCode(), "token"));

        assertEquals(Arrays.asList("A", "B", "C"), doneNames);
        assertEquals(Arrays.asList("id-a", "id-b", "id-c"), doneIds);
        assertEquals(3, progress.size());
        assertEquals(1, progress.get(0)[0]);
        assertEquals(3, progress.get(0)[1]);
        assertEquals(3, progress.get(2)[0]);
        assertEquals(3, progress.get(2)[1]);
        assertEquals(3, finished[0]);
        assertEquals(0, finished[1]);
    }

    @Test
    public void nextItemStartsOnlyAfterPreviousOneFinished() {
        List<GbcImage> images = Arrays.asList(image("a", "A"), image("b", "B"));
        FakeStep step = new FakeStep("a"); // async completion
        GalleryBatchPublisher.publishAll(images, new GalleryBatchPublisher.Listener() {
            @Override
            public void onItemDone(int done, int total, GbcImage image,
                                  String photoId, String errorMessage) {
            }

            @Override
            public void onFinished(int published, int failed) {
            }
        }, step);

        // Only the first item started; the second waits for its result.
        assertEquals(1, step.pending.size());
        assertEquals(Arrays.asList("a"), step.started);
        step.pending.remove(0).onPublished("id-a", "token");
        assertEquals(Arrays.asList("a", "b"), step.started);
        step.pending.remove(0).onPublished("id-b", "token");
        assertTrue(step.pending.isEmpty());
    }

    @Test
    public void failedItemIsReportedAndDoesNotStopTheBatch() {
        List<GbcImage> images = Arrays.asList(image("a", "A"), image("b", "B"), image("c", "C"));
        List<String> errors = new ArrayList<>();
        int[] finished = {-1, -1};
        GalleryBatchPublisher.publishAll(images, new GalleryBatchPublisher.Listener() {
            @Override
            public void onItemDone(int done, int total, GbcImage image,
                                  String photoId, String errorMessage) {
                errors.add("b".equals(image.getHashCode()) ? errorMessage : null);
            }

            @Override
            public void onFinished(int published, int failed) {
                finished[0] = published;
                finished[1] = failed;
            }
        }, (image, listener) -> {
            if ("b".equals(image.getHashCode())) {
                listener.onFailure("HTTP 429");
            } else {
                listener.onPublished("id-" + image.getHashCode(), "token");
            }
        });

        assertEquals(Arrays.asList(null, "HTTP 429", null), errors);
        assertEquals(2, finished[0]);
        assertEquals(1, finished[1]);
    }

    @Test
    public void nullFailureMessageBecomesEmptyString() {
        List<GbcImage> images = Arrays.asList(image("a", "A"));
        List<String> errors = new ArrayList<>();
        GalleryBatchPublisher.publishAll(images, new GalleryBatchPublisher.Listener() {
            @Override
            public void onItemDone(int done, int total, GbcImage image,
                                  String photoId, String errorMessage) {
                errors.add(errorMessage);
            }

            @Override
            public void onFinished(int published, int failed) {
            }
        }, (image, listener) -> listener.onFailure(null));

        assertEquals(Arrays.asList(""), errors);
    }

    @Test
    public void emptyBatchFinishesImmediatelyWithoutPublishing() {
        List<String> started = new ArrayList<>();
        int[] finished = {-1, -1};
        GalleryBatchPublisher.publishAll(new ArrayList<>(), new GalleryBatchPublisher.Listener() {
            @Override
            public void onItemDone(int done, int total, GbcImage image,
                                  String photoId, String errorMessage) {
            }

            @Override
            public void onFinished(int published, int failed) {
                finished[0] = published;
                finished[1] = failed;
            }
        }, (image, listener) -> started.add(image.getHashCode()));

        assertTrue(started.isEmpty());
        assertEquals(0, finished[0]);
        assertEquals(0, finished[1]);
    }

// ------------------------------------------------------------------
// Selection publish (posts v2): the whole selection as ONE post, with
// a legacy sequential fallback when the collector predates the posts
// endpoint.
// ------------------------------------------------------------------

    private static GalleryPostPublisher.Media fakeMedia(int index, String palette) {
        return GalleryPostPublisher.Media.photo(index, palette, new byte[1]);
    }

    /** Records everything the SelectionListener receives. */
    private static class RecordingSelectionListener
            implements GalleryBatchPublisher.SelectionListener {
        final List<String> events = new ArrayList<>();
        String postId;
        String postToken;
        String failure;
        int finishedPublished = -1;
        int finishedFailed = -1;

        @Override
        public void onPostPublished(String postId, String deleteToken) {
            this.postId = postId;
            this.postToken = deleteToken;
            events.add("post:" + postId);
        }

        @Override
        public void onItemDone(int done, int total, String itemName,
                               String photoId, String errorMessage) {
            events.add("item:" + done + "/" + total + ":" + itemName + ":"
                    + (errorMessage == null ? "ok" : errorMessage));
        }

        @Override
        public void onFinished(int published, int failed) {
            this.finishedPublished = published;
            this.finishedFailed = failed;
            events.add("finished:" + published + "/" + failed);
        }

        @Override
        public void onFailure(String message) {
            this.failure = message;
            events.add("failure:" + message);
        }
    }

    @Test
    public void selectionPublishesAsOnePostWithPerMediaPalettes() {
        List<GbcImage> photos = Arrays.asList(image("a", "A"), image("b", "B"));
        RecordingSelectionListener listener = new RecordingSelectionListener();
        List<GalleryPostPublisher.Media> captured[] = new List[1];
        GalleryBatchPublisher.publishSelection(null, photos, new ArrayList<>(), "T", "P",
                "install-1", listener,
                (p, v) -> Arrays.asList(fakeMedia(0, "pal-a"), fakeMedia(1, "pal-b")),
                (media, postListener) -> {
                    captured[0] = media;
                    postListener.onPublished("post-1", "tok-1");
                },
                (image, itemListener) -> {
                    throw new AssertionError("legacy step must not run");
                });
        org.junit.Assert.assertEquals("post-1", listener.postId);
        org.junit.Assert.assertEquals("tok-1", listener.postToken);
        org.junit.Assert.assertNull(listener.failure);
        org.junit.Assert.assertEquals(2, captured[0].size());
        org.junit.Assert.assertEquals("pal-a,pal-b",
                GalleryPostPublisher.buildPalettesCsv(captured[0]));
    }

    // ------------------------------------------------------------------
    // Videos in the ONE-post path (posts v2): a video-only or mixed
    // selection must reach the posts endpoint with the videos as video
    // media items, not be filtered down to photos.
    // ------------------------------------------------------------------

    /** Fake video media mirroring the production Media.video contract. */
    private static GalleryPostPublisher.Media videoMedia(int index, long length) {
        return new GalleryPostPublisher.Media(GalleryPostPublisher.KIND_VIDEO, "",
                "video_" + index + ".mp4", "video/mp4",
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

    @Test
    public void videoOnlySelectionPublishesOnePostWithTheVideo() {
        List<LiveVideoLibrary.Video> videos = Arrays.asList(
                new LiveVideoLibrary.Video("GBCamera_Live_x.mp4", null));
        RecordingSelectionListener listener = new RecordingSelectionListener();
        List<GalleryPostPublisher.Media> captured[] = new List[1];
        GalleryBatchPublisher.publishSelection(null, new ArrayList<>(), videos, "T", "P",
                "install-1", listener,
                (photos, vids) -> {
                    org.junit.Assert.assertTrue(photos.isEmpty());
                    org.junit.Assert.assertEquals(videos, vids);
                    return Arrays.asList(videoMedia(0, 1024));
                },
                (media, postListener) -> {
                    captured[0] = media;
                    postListener.onPublished("post-v", "tok-v");
                },
                (image, itemListener) -> {
                    throw new AssertionError("legacy step must not run");
                });
        org.junit.Assert.assertEquals("post-v", listener.postId);
        org.junit.Assert.assertEquals("tok-v", listener.postToken);
        org.junit.Assert.assertNull(listener.failure);
        org.junit.Assert.assertEquals(1, captured[0].size());
        org.junit.Assert.assertEquals(GalleryPostPublisher.KIND_VIDEO,
                captured[0].get(0).kind);
        // One (empty) palette entry per media, aligned with the video part.
        org.junit.Assert.assertEquals("", GalleryPostPublisher.buildPalettesCsv(captured[0]));
    }

    @Test
    public void mixedSelectionKeepsVideosInTheOnePostMedia() {
        List<GbcImage> photos = Arrays.asList(image("a", "A"));
        List<LiveVideoLibrary.Video> videos = Arrays.asList(
                new LiveVideoLibrary.Video("GBCamera_Live_x.mp4", null),
                new LiveVideoLibrary.Video("GBCamera_Live_y.mp4", null));
        RecordingSelectionListener listener = new RecordingSelectionListener();
        List<GalleryPostPublisher.Media> captured[] = new List[1];
        GalleryBatchPublisher.publishSelection(null, photos, videos, "T", "P",
                "install-1", listener,
                (p, v) -> {
                    // The builder must see the whole selection, photos and
                    // videos, in the documented order (photos then videos).
                    org.junit.Assert.assertEquals(photos, p);
                    org.junit.Assert.assertEquals(videos, v);
                    return Arrays.asList(fakeMedia(0, "pal-a"),
                            videoMedia(1, 1024), videoMedia(2, 2048));
                },
                (media, postListener) -> {
                    captured[0] = media;
                    postListener.onPublished("post-m", "tok-m");
                },
                (image, itemListener) -> {
                    throw new AssertionError("legacy step must not run");
                });
        org.junit.Assert.assertEquals("post-m", listener.postId);
        org.junit.Assert.assertNull(listener.failure);
        org.junit.Assert.assertEquals(3, captured[0].size());
        org.junit.Assert.assertEquals(GalleryPostPublisher.KIND_PHOTO, captured[0].get(0).kind);
        org.junit.Assert.assertEquals(GalleryPostPublisher.KIND_VIDEO, captured[0].get(1).kind);
        org.junit.Assert.assertEquals(GalleryPostPublisher.KIND_VIDEO, captured[0].get(2).kind);
        org.junit.Assert.assertEquals("video_1.mp4", captured[0].get(1).filename);
        org.junit.Assert.assertEquals("video_2.mp4", captured[0].get(2).filename);
        org.junit.Assert.assertEquals("pal-a,,",
                GalleryPostPublisher.buildPalettesCsv(captured[0]));
    }

    @Test
    public void selectionGuardRejectsMoreThanSixMedia() {
        List<GbcImage> photos = Arrays.asList(image("a", "A"));
        RecordingSelectionListener listener = new RecordingSelectionListener();
        List<GalleryPostPublisher.Media> seven = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            seven.add(fakeMedia(i, "bw"));
        }
        GalleryBatchPublisher.publishSelection(null, photos, new ArrayList<>(), "T", "P",
                "install-1", listener,
                (p, v) -> seven,
                (media, postListener) -> {
                    throw new AssertionError("post step must not run");
                },
                (image, itemListener) -> {
                    throw new AssertionError("legacy step must not run");
                });
        org.junit.Assert.assertNotNull(listener.failure);
        org.junit.Assert.assertTrue(listener.failure, listener.failure.contains("at most 6"));
    }

    @Test
    public void mediaBuilderFailureBecomesOnFailure() {
        List<GbcImage> photos = Arrays.asList(image("a", "A"));
        RecordingSelectionListener listener = new RecordingSelectionListener();
        GalleryBatchPublisher.publishSelection(null, photos, new ArrayList<>(), "T", "P",
                "install-1", listener,
                (p, v) -> {
                    throw new java.io.IOException("render error");
                },
                (media, postListener) -> {
                    throw new AssertionError("post step must not run");
                },
                (image, itemListener) -> {
                    throw new AssertionError("legacy step must not run");
                });
        org.junit.Assert.assertEquals("render error", listener.failure);
    }

    @Test
    public void unsupportedPostsEndpointFallsBackToLegacySequentialPublish() {
        List<GbcImage> photos = Arrays.asList(image("a", "A"), image("b", "B"), image("c", "C"));
        RecordingSelectionListener listener = new RecordingSelectionListener();
        GalleryBatchPublisher.publishSelection(null, photos, new ArrayList<>(), "T", "P",
                "install-1", listener,
                (p, v) -> Arrays.asList(fakeMedia(0, "x"), fakeMedia(1, "x"), fakeMedia(2, "x")),
                (media, postListener) -> postListener.onUnsupported(),
                // Legacy step: synchronous single-photo publishes.
                (image, itemListener) ->
                        itemListener.onPublished("id-" + image.getHashCode(), "token"));
        org.junit.Assert.assertNull(listener.postId);
        org.junit.Assert.assertEquals(Arrays.asList(
                "item:1/3:A:ok", "item:2/3:B:ok", "item:3/3:C:ok",
                "finished:3/0"), listener.events);
    }

    @Test
    public void legacyFallbackReportsVideosAsPerItemFailures() {
        List<GbcImage> photos = Arrays.asList(image("a", "A"));
        List<LiveVideoLibrary.Video> videos = Arrays.asList(
                new LiveVideoLibrary.Video("GBCamera_Live_x.mp4", null),
                new LiveVideoLibrary.Video("GBCamera_Live_y.mp4", null));
        RecordingSelectionListener listener = new RecordingSelectionListener();
        GalleryBatchPublisher.publishSelection(null, photos, videos, "T", "P",
                "install-1", listener,
                (p, v) -> Arrays.asList(fakeMedia(0, "x"), fakeMedia(1, ""), fakeMedia(2, "")),
                (media, postListener) -> postListener.onUnsupported(),
                (image, itemListener) ->
                        itemListener.onPublished("id-" + image.getHashCode(), "token"));
        org.junit.Assert.assertEquals(Arrays.asList(
                "item:1/3:GBCamera_Live_x.mp4:The collector does not support videos in posts",
                "item:2/3:GBCamera_Live_y.mp4:The collector does not support videos in posts",
                "item:3/3:A:ok",
                "finished:1/2"), listener.events);
    }}
