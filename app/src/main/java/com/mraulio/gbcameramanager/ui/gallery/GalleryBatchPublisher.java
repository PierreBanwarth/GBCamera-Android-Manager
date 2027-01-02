package com.mraulio.gbcameramanager.ui.gallery;

import android.content.Context;

import com.mraulio.gbcameramanager.model.GbcImage;

import java.util.List;

/**
 * Batch publish for the phone gallery's multi-select mode: publishes the
 * selected photos to the community gallery one by one, reusing the current
 * single-photo API ({@link GalleryPublisher#publish}). The credit fields
 * (title, pseudo) are asked once for the whole batch; the palette credit
 * stays per photo (each photo publishes with its own assigned palette).
 *
 * <p>The sequencing itself is a pure static loop over an injected
 * {@link Step}, so a JVM unit test can drive it with a fake step and
 * listeners without Android. Grouped posts (one request for several photos)
 * are intentionally out of scope here.</p>
 */
public final class GalleryBatchPublisher {

    /** One publish call (the current single-photo API in production). */
    public interface Step {
        void publish(GbcImage image, GalleryPublisher.Listener listener);
    }

    /** Batch progress and per-item results; called from the main thread. */
    public interface Listener {
        /**
         * One photo finished. Exactly one of photoId / errorMessage is
         * non-null: photoId on success, errorMessage on failure.
         */
        void onItemDone(int done, int total, GbcImage image, String photoId, String errorMessage);

        /** The whole batch finished. */
        void onFinished(int published, int failed);
    }

    private GalleryBatchPublisher() {
    }

    /**
     * Publishes the batch sequentially with the app's current publish API.
     * The title and pseudo are shared by the batch; each photo's palette
     * credit comes from the photo itself.
     */
    public static void publishAll(Context context, List<GbcImage> images, String rawTitle,
                                   String rawDisplayName, Listener listener) {
        String title = GalleryPublisher.normalizeTitle(rawTitle);
        String displayName = GalleryPublisher.normalizeDisplayName(rawDisplayName);
        publishAll(images, listener, (image, itemListener) ->
                GalleryPublisher.publish(context, image, title, displayName, itemListener));
    }

    /**
     * Pure sequencing: feeds images to {@code step} one at a time, in list
     * order, each new call starting only after the previous listener fired.
     * JVM-testable with a synchronous fake step.
     */
    static void publishAll(List<GbcImage> images, Listener listener, Step step) {
        final int total = images == null ? 0 : images.size();
        final int[] published = {0};
        final int[] next = {0};
        if (total == 0) {
            listener.onFinished(0, 0);
            return;
        }
        publishNext(images, listener, step, total, published, next);
    }

    private static void publishNext(final List<GbcImage> images, final Listener listener,
                                    final Step step, final int total,
                                    final int[] published, final int[] next) {
        if (next[0] >= total) {
            listener.onFinished(published[0], total - published[0]);
            return;
        }
        final GbcImage image = images.get(next[0]);
        step.publish(image, new GalleryPublisher.Listener() {
            @Override
            public void onPublished(String photoId, String deleteToken) {
                published[0]++;
                itemDone(photoId, null);
            }

            @Override
            public void onFailure(String message) {
                itemDone(null, message == null ? "" : message);
            }

            private void itemDone(String photoId, String errorMessage) {
                int done = ++next[0];
                listener.onItemDone(done, total, image, photoId, errorMessage);
                publishNext(images, listener, step, total, published, next);
            }
        });
    }
}
