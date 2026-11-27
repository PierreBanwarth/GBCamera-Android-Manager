package com.mraulio.gbcameramanager;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MainActivityVersionTest {
    @Test
    public void comparesAllSemanticVersionComponents() {
        assertTrue(MainActivity.isNewerVersion("1.4.0", "0.75"));
        assertTrue(MainActivity.isNewerVersion("1.4.1", "1.4.0"));
        assertFalse(MainActivity.isNewerVersion("1.4.0", "1.4"));
        assertFalse(MainActivity.isNewerVersion("1.4.0", "1.4.0"));
        assertFalse(MainActivity.isNewerVersion("1.4.0", "1.4.1"));
    }

    @Test
    public void malformedComponentsDoNotCrashStartup() {
        assertTrue(MainActivity.isNewerVersion("1.4.0", "unknown"));
        assertTrue(MainActivity.isNewerVersion("1.4.0-debug", "1.3.9"));
        assertFalse(MainActivity.isNewerVersion("unknown", null));
    }
}
