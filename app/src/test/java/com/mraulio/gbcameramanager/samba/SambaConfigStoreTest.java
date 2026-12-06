package com.mraulio.gbcameramanager.samba;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

public class SambaConfigStoreTest {
    @Test
    public void normalizesServerAndEncodesRemoteDirectorySegments() {
        assertEquals("192.168.1.254", SambaConfigStore.normalizeServer(" smb://192.168.1.254/ "));
        SambaConfigStore.Config config = new SambaConfigStore.Config("192.168.1.254", "Disque dur",
                "Game Boy Camera Manager/Session A", "", "user", "secret", true);

        assertEquals("smb://192.168.1.254/Disque%20dur/Game%20Boy%20Camera%20Manager/Session%20A/",
                config.rootUrl());
        assertFalse(config.rootUrl().contains("secret"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsServerUrlsContainingAPath() {
        SambaConfigStore.normalizeServer("192.168.1.254/share/path");
    }
}