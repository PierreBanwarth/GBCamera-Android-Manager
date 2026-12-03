package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;

import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.mraulio.gbcameramanager.gameboycameralib.codecs.ImageCodec;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Random;

@RunWith(AndroidJUnit4.class)
public class LiveFrameDecodeInstrumentedTest {
    @Test
    public void directDecodeMatchesExistingTileCodec() {
        byte[] raw = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        new Random(42).nextBytes(raw);
        int[] colors = {Color.BLACK, Color.RED, Color.GREEN, Color.WHITE};
        GBxCartCommands.LivePalette palette = new GBxCartCommands.LivePalette("test", colors);
        int[] actual = new int[128 * 112];
        int[] expected = new int[actual.length];
        GBxCartCommands.decodeLiveCameraFrame(raw, palette, actual);
        Bitmap old = new ImageCodec(128, 112).decodeWithPalette(colors, raw, false);
        try {
            old.getPixels(expected, 0, 128, 0, 0, 128, 112);
            assertArrayEquals(expected, actual);
        } finally {
            old.recycle();
        }
    }
}
