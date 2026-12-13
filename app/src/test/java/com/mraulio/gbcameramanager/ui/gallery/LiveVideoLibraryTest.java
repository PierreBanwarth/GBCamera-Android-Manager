package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class LiveVideoLibraryTest {
    @Test
    public void rawArchiveNameFollowsTheVideoName() {
        assertEquals("GBCamera_Live_20261213_101010_ab12cd34.gbcamraw",
                LiveVideoLibrary.rawArchiveNameFor("GBCamera_Live_20261213_101010_ab12cd34.mp4"));
    }

    @Test
    public void rawArchiveNameRejectsNonVideoNames() {
        assertNull(LiveVideoLibrary.rawArchiveNameFor("clip.avi"));
        assertNull(LiveVideoLibrary.rawArchiveNameFor(null));
    }
}
