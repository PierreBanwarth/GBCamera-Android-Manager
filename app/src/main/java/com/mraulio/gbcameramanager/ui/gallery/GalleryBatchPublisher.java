package com.mraulio.gbcameramanager.ui.gallery;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.telemetry.Telemetry;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Publishes the phone gallery's multi-select selection to the community
 * gallery. Since the posts v2 contract the whole selection (photos AND
 * live videos) goes out as ONE multi-media post
 * ({@link GalleryPostPublisher}); the credit fields (title, pseudo) are
 * asked once and each photo keeps its own palette credit. When the
 * collector predates the posts endpoint (404), the publish falls back to
 * the legacy behavior: the photos are published one by one through the
 * original single-photo API (videos cannot be published to an old
 * collector and are reported as failures).
 *
 * <p>The orchestration is a pure static flow over injected {@link MediaBuilder}
 * and {@link PostStep} interfaces, so JVM unit tests drive it with fakes
 * (no Android, no network).</p>
 */
public final class GalleryBatchPublisher {

    /**
     * Builds the media list of the post from the selection (renders PNGs,
     * opens video streams). Production implementation touches Android;
     * tests inject a fake.
     */
    public interface MediaBuilder {
        List<GalleryPostPublisher.Media> build(List<GbcImage> photos,
                                               List<LiveVideoLibrary.Video> videos) throws IOException;
    }

    /** One post publish attempt against the posts endpoint. */
    public interface PostStep {
        void publish(List<GalleryPostPublisher.Media> media, GalleryPostPublisher.Listener listener);
    }

    /** One publish call (the current single-photo API in production). */
    public interface Step {
        void publish(GbcImage image, GalleryPublisher.Listener listener);
    }

    /**
     * Selection publish results. The one-post path reports through
     * {@link #onPostPublished}; the legacy fallback (old collector)
     * reports per item like the original batch publish (media name
     * instead of the photo object, so videos can be reported too).
     */
    public interface SelectionListener {
        /** The whole selection was published as one post. */
        void onPostPublished(String postId, String deleteToken);

        /** Legacy fallback only: one media finished (photoId or errorMessage). */
        void onItemDone(int done, int total, String itemName, String photoId, String errorMessage);

        /** Legacy fallback only: the sequential batch finished. */
        void onFinished(int published, int failed);

        void onFailure(String message);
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

    // Lazily created so the orchestration stays callable from JVM unit
    // tests, where Looper does not exist.
    private static ExecutorService executor;
    private static Handler main;

    private static void ensureRuntime() {
        synchronized (GalleryBatchPublisher.class) {
            if (executor == null) {
                executor = Executors.newSingleThreadExecutor();
                main = new Handler(Looper.getMainLooper());
            }
        }
    }

    private GalleryBatchPublisher() {
    }

    /**
     * Publishes the selection (photos + videos) as ONE community post.
     * Normalizes the shared credit fields, renders the photos and checks
     * the post limits on a background thread, then hands the media to the
     * posts endpoint; falls back to sequential single-photo publishes when
     * the collector predates the posts endpoint. Callbacks on the main
     * thread.
     */
    public static void publishSelection(Context context, List<GbcImage> photos,
                                        List<LiveVideoLibrary.Video> videos, String rawTitle,
                                        String rawDisplayName, SelectionListener listener) {
        final String title = GalleryPublisher.normalizeTitle(rawTitle);
        final String displayName = GalleryPublisher.normalizeDisplayName(rawDisplayName);
        final String installId = Telemetry.installIdOrNull(context);
        ensureRuntime();
        final Context appContext = context.getApplicationContext();
        executor.execute(() ->
                publishSelection(appContext, photos, videos, title, displayName, installId,
                        mainThread(listener), defaultMediaBuilder(appContext),
                        (media, postListener) -> GalleryPostPublisher.publish(
                                appContext, title, installId, displayName, "", media, postListener),
                        (image, itemListener) ->
                                GalleryPublisher.publish(appContext, image, title, displayName,
                                        itemListener)));
    }

    /**
     * Wraps a listener so every callback of the background orchestration
     * lands on the main thread (the pure path stays synchronous so JVM
     * tests can drive it with fakes).
     */
    private static SelectionListener mainThread(final SelectionListener listener) {
        return new SelectionListener() {
            @Override
            public void onPostPublished(String postId, String deleteToken) {
                main.post(() -> listener.onPostPublished(postId, deleteToken));
            }

            @Override
            public void onItemDone(int done, int total, String itemName,
                                   String photoId, String errorMessage) {
                main.post(() -> listener.onItemDone(done, total, itemName, photoId, errorMessage));
            }

            @Override
            public void onFinished(int published, int failed) {
                main.post(() -> listener.onFinished(published, failed));
            }

            @Override
            public void onFailure(String message) {
                main.post(() -> listener.onFailure(message));
            }
        };
    }

    /**
     * Production media builder: each photo renders to its publish PNG with
     * its own palette credit; each live video streams from its
     * content-resolver URI.
     */
    static MediaBuilder defaultMediaBuilder(Context context) {
        return (photos, videos) -> {
            List<GalleryPostPublisher.Media> media = new ArrayList<>();
            int index = 0;
            for (GbcImage image : photos) {
                byte[] png = GalleryUtils.renderPngBytes(image,
                        new GalleryUtils.ExportOptions(true, GalleryPublisher.PUBLISH_EXPORT_SIZE,
                                false, false));
                media.add(GalleryPostPublisher.Media.photo(index++,
                        GalleryPublisher.normalizePalette(image.getPaletteId()), png));
            }
            for (LiveVideoLibrary.Video video : videos) {
                media.add(GalleryPostPublisher.Media.video(context, index++, video.uri, video.name));
            }
            return media;
        };
    }

    /**
     * Pure orchestration (JVM-testable with fakes): build media, check the
     * post limits, publish as one post; 404 from the collector falls back
     * to the legacy sequential single-photo loop. Runs on the caller's
     * thread (background in production).
     */
    static void publishSelection(Context context, List<GbcImage> photos,
                                 List<LiveVideoLibrary.Video> videos, String title,
                                 String displayName, String installId,
                                 SelectionListener listener, MediaBuilder mediaBuilder,
                                 PostStep postStep, Step legacyStep) {
        final List<GbcImage> publishablePhotos = photos == null ? new ArrayList<>() : photos;
        final List<LiveVideoLibrary.Video> publishableVideos =
                videos == null ? new ArrayList<>() : videos;
        List<GalleryPostPublisher.Media> media;
        try {
            media = mediaBuilder.build(publishablePhotos, publishableVideos);
        } catch (IOException | RuntimeException e) {
            deliverFailure(listener, e);
            return;
        }
        String guardError = GalleryPostPublisher.validatePost(media);
        if (guardError != null) {
            deliverFailure(listener, new IOException(guardError));
            return;
        }
        postStep.publish(media, new GalleryPostPublisher.Listener() {
            @Override
            public void onPublished(String postId, String deleteToken) {
                listener.onPostPublished(postId, deleteToken);
            }

            @Override
            public void onUnsupported() {
                // Old collector: no posts endpoint. The photos fall back to
                // the legacy sequential publish; videos cannot be published
                // there and are reported as per-item failures.
                final int total = publishablePhotos.size() + publishableVideos.size();
                int countedVideos = 0;
                for (LiveVideoLibrary.Video video : publishableVideos) {
                    countedVideos++;
                    listener.onItemDone(countedVideos, total,
                            video.name == null ? "" : video.name, null,
                            "The collector does not support videos in posts");
                }
                final int videoCount = countedVideos;
                publishAll(publishablePhotos, new Listener() {
                    @Override
                    public void onItemDone(int done, int photoTotal, GbcImage image,
                                          String photoId, String errorMessage) {
                        listener.onItemDone(done + videoCount, total,
                                image.getName() == null ? "" : image.getName(),
                                photoId, errorMessage);
                    }

                    @Override
                    public void onFinished(int published, int failed) {
                        listener.onFinished(published, failed + videoCount);
                    }
                }, legacyStep);
            }

            @Override
            public void onFailure(String message) {
                deliverFailure(listener, new IOException(message));
            }
        });
    }

    private static void deliverFailure(SelectionListener listener, Exception e) {
        listener.onFailure(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
    }

    // ------------------------------------------------------------------
    // Legacy sequential batch (single-photo API), kept for the fallback
    // and for older collectors.
    // ------------------------------------------------------------------

    /**
     * Publishes the batch sequentially with the app's legacy single-photo
     * API. The title and pseudo are shared by the batch; each photo's
     * palette credit comes from the photo itself.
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
