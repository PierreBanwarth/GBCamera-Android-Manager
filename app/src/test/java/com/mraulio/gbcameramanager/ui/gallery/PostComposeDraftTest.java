package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.mraulio.gbcameramanager.model.GbcImage;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * JVM tests for the pure draft state of the compose flow ("a post is a
 * COLLECTION of media"): item cap, duplicate rejection, removal
 * positions, photos/videos extraction and the pre-upload guard
 * rejections (video too large, post total too large).
 */
public class PostComposeDraftTest {

    private static final long MB = 1024L * 1024L;

    private static GbcImage image(String hash, String name) {
        GbcImage image = new GbcImage();
        image.setHashCode(hash);
        image.setName(name);
        return image;
    }

    private static LiveVideoLibrary.Video video(String name) {
        // android.net.Uri is null in JVM tests: the draft only compares
        // URIs for equality, never dereferences them.
        return new LiveVideoLibrary.Video(name, null);
    }

    private static PostComposeDraft.Entry photo(String hash, String name) {
        return PostComposeDraft.Entry.of(image(hash, name));
    }

    private static PostComposeDraft.Entry video(String name, long sizeBytes) {
        return PostComposeDraft.Entry.of(video(name), sizeBytes);
    }

    @Test
    public void startsEmptyAndAcceptsMedia() {
        PostComposeDraft draft = new PostComposeDraft();
        assertTrue(draft.isEmpty());
        assertEquals(0, draft.size());
        assertEquals(PostComposeDraft.MAX_ITEMS, draft.remaining());
        assertTrue(draft.add(photo("a", "A")));
        assertEquals(1, draft.size());
        assertFalse(draft.isEmpty());
    }

    @Test
    public void rejectsTheSeventhItem() {
        PostComposeDraft draft = new PostComposeDraft();
        for (int i = 0; i < PostComposeDraft.MAX_ITEMS; i++) {
            assertTrue(draft.add(photo("h" + i, "P" + i)));
        }
        assertTrue(draft.isFull());
        assertEquals(0, draft.remaining());
        assertFalse(draft.add(photo("extra", "Extra")));
        assertEquals(PostComposeDraft.MAX_ITEMS, draft.size());
    }

    @Test
    public void rejectsDuplicatePhotosAndVideos() {
        PostComposeDraft draft = new PostComposeDraft();
        GbcImage photo = image("a", "A");
        assertTrue(draft.add(PostComposeDraft.Entry.of(photo)));
        // Same photo object (identity, like the same timeline item).
        assertFalse(draft.add(PostComposeDraft.Entry.of(photo)));
        // Same video name + uri.
        LiveVideoLibrary.Video clip = video("GBCamera_Live_x.mp4");
        assertTrue(draft.add(PostComposeDraft.Entry.of(clip, 10)));
        assertFalse(draft.add(PostComposeDraft.Entry.of(clip, 10)));
        // A different video with the same uri is still a duplicate.
        assertFalse(draft.add(PostComposeDraft.Entry.of(new LiveVideoLibrary.Video(
                "GBCamera_Live_x.mp4", clip.uri), 10)));
        assertEquals(2, draft.size());
    }

    @Test
    public void removalKeepsANeighborSelected() {
        PostComposeDraft draft = new PostComposeDraft();
        draft.add(photo("a", "A"));
        draft.add(photo("b", "B"));
        draft.add(photo("c", "C"));
        // Remove the current middle page: the media that took the slot.
        assertEquals(1, draft.removeAt(1));
        assertEquals("C", draft.get(1).name());
        // Remove the new last page: the previous one becomes current.
        assertEquals(0, draft.removeAt(1));
        assertEquals("A", draft.get(0).name());
        // Remove the last remaining item: nothing to show.
        assertEquals(0, draft.removeAt(0));
        assertTrue(draft.isEmpty());
    }

    @Test
    public void removalOutOfRangeLeavesTheDraftIntact() {
        PostComposeDraft draft = new PostComposeDraft();
        draft.add(photo("a", "A"));
        assertEquals(0, draft.removeAt(-1));
        assertEquals(0, draft.removeAt(5));
        assertEquals(1, draft.size());
    }

    @Test
    public void extractsPhotosAndVideosInDraftOrder() {
        PostComposeDraft draft = new PostComposeDraft();
        draft.add(photo("a", "A"));
        draft.add(video("v1.mp4", 10));
        draft.add(photo("b", "B"));
        draft.add(video("v2.mp4", 20));
        List<GbcImage> photos = draft.photos();
        List<LiveVideoLibrary.Video> videos = draft.videos();
        assertEquals(2, photos.size());
        assertEquals("a", photos.get(0).getHashCode());
        assertEquals("b", photos.get(1).getHashCode());
        assertEquals(2, videos.size());
        assertEquals("v1.mp4", videos.get(0).name);
        assertEquals("v2.mp4", videos.get(1).name);
    }

    @Test
    public void validateAcceptsASixMediaDraftUnderTheLimits() {
        PostComposeDraft draft = new PostComposeDraft();
        draft.add(video("big-but-legal.mp4", GalleryPostPublisher.MAX_VIDEO_BYTES));
        for (int i = 0; i < 5; i++) {
            draft.add(photo("h" + i, "P" + i));
        }
        assertNull(draft.validate());
    }

    @Test
    public void validateRejectsAnEmptyDraft() {
        assertEquals("Empty post", new PostComposeDraft().validate());
    }

    @Test
    public void validateRejectsAnOversizedVideo() {
        PostComposeDraft draft = new PostComposeDraft();
        draft.add(photo("a", "A"));
        draft.add(video("heavy.mp4", GalleryPostPublisher.MAX_VIDEO_BYTES + 1));
        String error = draft.validate();
        assertTrue(error, error != null && error.contains("heavy.mp4")
                && error.contains("too large"));
    }

    @Test
    public void validateRejectsAPostTooLargeInTotal() {
        PostComposeDraft draft = new PostComposeDraft();
        // Six legal videos that together exceed the post total.
        List<PostComposeDraft.Entry> entries = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            entries.add(video("v" + i + ".mp4", 30 * MB));
        }
        for (PostComposeDraft.Entry entry : entries) {
            assertTrue(draft.add(entry));
        }
        String error = draft.validate();
        assertTrue(error, error != null && error.contains("too large"));
    }

    @Test
    public void validateIgnoresUnknownSizes() {
        PostComposeDraft draft = new PostComposeDraft();
        // -1 = the resolver could not read the size: the guard must not
        // reject on it (the publisher re-checks on the real stream).
        draft.add(video("unknown.mp4", PostComposeDraft.UNKNOWN_SIZE));
        assertNull(draft.validate());
    }

    @Test
    public void nameFallsBackWhenUnknown() {
        assertEquals("A", photo("a", "A").name());
        assertEquals("", PostComposeDraft.Entry.of(new GbcImage()).name());
        assertEquals("clip.mp4", video("clip.mp4", 1).name());
    }
}
