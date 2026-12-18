package com.mraulio.gbcameramanager.presetlab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotNull;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;

/**
 * JVM tests of the PresetLab runtime helpers that stay environment-safe:
 * the reflective ImageIO bridge is exercised on a synthetic PNG written by
 * the harness's own encoder (no real photo folder is read).
 */
public class PresetLabTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void readPhotoDecodesASyntheticPng() throws Exception {
        // 8x7 image (the sensor aspect), 4 gray columns 0/85/170/255
        byte[] gray = {0, (byte) 85, (byte) 170, (byte) 255,
                       0, (byte) 85, (byte) 170, (byte) 255,
                       0, (byte) 85, (byte) 170, (byte) 255,
                       0, (byte) 85, (byte) 170, (byte) 255,
                       0, (byte) 85, (byte) 170, (byte) 255,
                       0, (byte) 85, (byte) 170, (byte) 255,
                       0, (byte) 85, (byte) 170, (byte) 255};
        Path file = temporaryFolder.newFolder().toPath().resolve("synthetic.png");
        GrayPng.write(gray, 4, 7, file);
        PresetLab.PhotoPixels pixels = PresetLab.readPhoto(file);
        assertNotNull(pixels);
        assertEquals(4, pixels.width);
        assertEquals(7, pixels.height);
        // grayscale PNG -> RGB gray values in the ARGB pixel array. ImageIO's
        // getRGB applies the grayscale -> sRGB gamma conversion, so the exact
        // intermediate values are JDK-dependent; assert the structure.
        assertEquals(0xFF000000, pixels.argb[0] & 0xFF000000);
        assertEquals(0, LumaGrid.luma(pixels.argb[0]));
        assertEquals(255, LumaGrid.luma(pixels.argb[3]));
        assertTrue("gray levels must stay ordered",
                LumaGrid.luma(pixels.argb[0]) < LumaGrid.luma(pixels.argb[1])
                        && LumaGrid.luma(pixels.argb[1]) < LumaGrid.luma(pixels.argb[2])
                        && LumaGrid.luma(pixels.argb[2]) < LumaGrid.luma(pixels.argb[3]));
        assertEquals(255, LumaGrid.luma(pixels.argb[6 * 4 + 3]));
    }

    @Test
    public void toneRepresentativesCoverTheFullToneGridOnce() {
        java.util.List<PresetCandidate> representatives = PresetLab.toneRepresentatives();
        assertEquals(320, representatives.size());
        assertEquals("d0_c1_hi_e0", representatives.get(0).id());
        assertEquals("d9_c16_lo_e0", representatives.get(representatives.size() - 1).id());
        assertEquals(1280, PresetCandidate.fullGrid().size());
    }
}
