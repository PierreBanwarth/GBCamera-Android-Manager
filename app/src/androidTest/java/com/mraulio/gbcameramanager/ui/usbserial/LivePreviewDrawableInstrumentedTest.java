package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class LivePreviewDrawableInstrumentedTest {
    @Test
    public void equalBrightnessDoesNotPulseAndInterruptedFadeDoesNotJump() {
        long[] now = {1000};
        LivePreviewDrawable drawable = new LivePreviewDrawable(() -> now[0]);
        drawable.setBounds(0, 0, 2, 2);
        Bitmap black = frame(Color.BLACK);
        Bitmap white = frame(Color.WHITE);
        Bitmap output = frame(Color.TRANSPARENT);
        Canvas canvas = new Canvas(output);
        try {
            drawable.setFrame(white, false);
            drawable.setFrame(white, true);
            now[0] += 100;
            drawable.draw(canvas);
            assertEquals(Color.WHITE, output.getPixel(0, 0));

            drawable.setFrame(black, true);
            now[0] += 100;
            drawable.draw(canvas);
            int before = Color.red(output.getPixel(0, 0));
            assertTrue(before >= 126 && before <= 129);
            drawable.setFrame(white, true);
            drawable.draw(canvas);
            assertEquals(before, Color.red(output.getPixel(0, 0)));
            now[0] += 50;
            drawable.setFrame(black, true);
            drawable.draw(canvas);
            int interrupted = Color.red(output.getPixel(0, 0));
            assertTrue(interrupted > before && interrupted < 255);
            now[0] += 200;
            drawable.draw(canvas);
            assertEquals(Color.BLACK, output.getPixel(0, 0));
            drawable.setFrame(white, false);
            drawable.draw(canvas);
            assertEquals(Color.WHITE, output.getPixel(0, 0));
        } finally {
            black.recycle();
            white.recycle();
            output.recycle();
        }
    }

    private static Bitmap frame(int color) {
        Bitmap result = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        result.eraseColor(color);
        return result;
    }
}
