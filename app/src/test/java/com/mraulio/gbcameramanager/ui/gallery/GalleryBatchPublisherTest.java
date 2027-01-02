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
}
