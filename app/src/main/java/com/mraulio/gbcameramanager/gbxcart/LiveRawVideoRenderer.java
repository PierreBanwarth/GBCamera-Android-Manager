package com.mraulio.gbcameramanager.gbxcart;

import androidx.media3.common.util.UnstableApi;

import android.graphics.Bitmap;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

@UnstableApi
public final class LiveRawVideoRenderer {
    /** Re-render cadence for raw archives; recordings themselves keep every captured frame. */
    private static final int FPS = 30;

    private LiveRawVideoRenderer() {}

    public static void render(File archive, File output, GBxCartCommands.LivePalette palette) throws IOException {
        int width = GBxCartCommands.CAMERA_LIVE_FRAME_WIDTH;
        int height = GBxCartCommands.CAMERA_LIVE_FRAME_HEIGHT;
        byte[] raw = new byte[GBxCartCommands.CAMERA_LIVE_FRAME_SIZE];
        int[] from = new int[width * height];
        int[] target = new int[width * height];
        int[] mixed = new int[width * height];
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try (FileInputStream input = new FileInputStream(archive);
             LiveRawArchive.Reader reader = new LiveRawArchive.Reader(input);
             LiveVideoEncoder encoder = new LiveVideoEncoder(output, width, height)) {
            long nextTime = reader.readFrame(raw);
            if (nextTime != 0) throw new IOException("Raw video must begin at timestamp zero");
            if (reader.effect.mode == LiveEffect.Mode.NONE) {
                long lastTime = 0;
                while (nextTime >= 0) {
                    GBxCartCommands.decodeLiveCameraFrame(raw, palette, target);
                    bitmap.setPixels(target, 0, width, 0, 0, width, height);
                    encoder.addFrame(bitmap, nextTime);
                    lastTime = nextTime;
                    nextTime = reader.readFrame(raw);
                }
                // Hold the last frame to the recorded duration.
                if (reader.getDurationUs() > lastTime) encoder.addFrame(bitmap, reader.getDurationUs());
                encoder.finish();
                return;
            }
            long transitionUs = 0;
            boolean initialized = false;
            TemporalTrail trail = reader.effect.mode == LiveEffect.Mode.TRAIL
                    ? new TemporalTrail(target.length) : null;
            for (long index = 0; ; index++) {
                long tickUs = TemporalBlend.timestamp(0, index, FPS);
                while (nextTime >= 0 && nextTime <= tickUs) {
                    if (initialized) {
                        TemporalBlend.blend(from, target, mixed, nextTime - transitionUs,
                                reader.effect.mode == LiveEffect.Mode.FADE);
                        System.arraycopy(mixed, 0, from, 0, mixed.length);
                    }
                    GBxCartCommands.decodeLiveCameraFrame(raw, palette, target);
                    if (trail != null) {
                        trail.add(target, nextTime);
                        trail.render(target, reader.effect.strength);
                    }
                    if (!initialized) {
                        System.arraycopy(target, 0, from, 0, target.length);
                        initialized = true;
                    }
                    transitionUs = nextTime;
                    nextTime = reader.readFrame(raw);
                }
                if (nextTime < 0 && tickUs >= reader.getDurationUs()) break;
                TemporalBlend.blend(from, target, mixed, tickUs - transitionUs,
                        reader.effect.mode == LiveEffect.Mode.FADE);
                bitmap.setPixels(mixed, 0, width, 0, 0, width, height);
                encoder.addFrame(bitmap, tickUs);
            }
            encoder.finish();
        } finally {
            bitmap.recycle();
        }
    }
}
