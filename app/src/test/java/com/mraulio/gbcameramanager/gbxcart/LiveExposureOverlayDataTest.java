package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * JVM tests of the exposure overlay wiring — the branch the live preview
 * uses, not the (already tested) {@link LiveExposureAnalysis} computation:
 * {@code GBxCartCommands.computePreviewExposureData} must forward the frame
 * and the bright tone index of the capture path
 * ({@code GBxCartCommands.LIVE_BRIGHT_TONE_INDEX}) and stay silent when the
 * overlay is disabled, and {@code LiveCameraProgress} must carry the compact
 * result to the UI. The frames are the ones really captured on physical
 * readers (docs/data/simulator_frames.json), at both tone polarities the
 * wiring can ever receive.
 */
public class LiveExposureOverlayDataTest {

    private static final int FRAME_SIZE = 16 * 14 * 16;
    private static final int FRAME_PIXELS = 128 * 112;
    private static final int TILE_COUNT = 16 * 14;

    /**
     * The capture path supplies one bright tone index for every live source:
     * 0, the Game Boy convention (tone 0 = white) that the real sensor, the
     * seeded SimulatedReader and the phone-camera simulator all emit since
     * the v1.8.1 polarity fix (see GBxCartCommands.LIVE_BRIGHT_TONE_INDEX).
     */
    @Test
    public void capturePathUsesTheGameBoyConvention() {
        assertEquals(0, GBxCartCommands.LIVE_BRIGHT_TONE_INDEX);
    }

    @Test
    public void wiringMatchesTheDirectAnalysisAtBothPolarities() throws IOException {
        for (byte[] frame : loadCapturedFrames()) {
            for (int brightToneIndex : new int[]{0, 3}) {
                LiveExposureAnalysis.Result wired =
                        GBxCartCommands.computePreviewExposureData(frame, brightToneIndex, true);
                assertNotNull(wired);
                LiveExposureAnalysis.Result direct =
                        LiveExposureAnalysis.analyze(frame, brightToneIndex);
                assertArrayEquals("the wiring must not alter the histogram",
                        direct.toneHistogram, wired.toneHistogram);
                assertEquals("bright-clipped tiles must match the direct analysis",
                        direct.clippedHighTiles, wired.clippedHighTiles);
                assertEquals("dark-clipped tiles must match the direct analysis",
                        direct.clippedLowTiles, wired.clippedLowTiles);
                assertEquals(TILE_COUNT, wired.totalTiles);

                // coherence with the LiveExposureAnalysisTest expectations:
                // every pixel lands in exactly one oriented tone bin
                int sum = 0;
                for (int tone = 0; tone < 4; tone++) {
                    assertTrue("no tone bin may be negative", wired.toneHistogram[tone] >= 0);
                    sum += wired.toneHistogram[tone];
                }
                assertEquals("the histogram must count every pixel", FRAME_PIXELS, sum);
            }
        }
    }

    @Test
    public void bothPolaritiesAreMirrorImagesOfEachOther() throws IOException {
        for (byte[] frame : loadCapturedFrames()) {
            LiveExposureAnalysis.Result readerPolarity =
                    GBxCartCommands.computePreviewExposureData(frame, 0, true);
            LiveExposureAnalysis.Result invertedPolarity =
                    GBxCartCommands.computePreviewExposureData(frame, 3, true);
            for (int tone = 0; tone < 4; tone++) {
                assertEquals("the two polarities are the same image read upside down",
                        invertedPolarity.toneHistogram[3 - tone], readerPolarity.toneHistogram[tone]);
            }
            assertEquals("bright clipping of one polarity is dark clipping of the other",
                    invertedPolarity.clippedLowTiles, readerPolarity.clippedHighTiles);
            assertEquals("dark clipping of one polarity is bright clipping of the other",
                    invertedPolarity.clippedHighTiles, readerPolarity.clippedLowTiles);
        }
    }

    @Test
    public void disabledOverlayProducesNoData() throws IOException {
        byte[] frame = loadCapturedFrames().get(0);
        assertNull("no analysis at all when the overlay is disabled",
                GBxCartCommands.computePreviewExposureData(frame,
                        GBxCartCommands.LIVE_BRIGHT_TONE_INDEX, false));
    }

    @Test
    public void defaultControllerNeverAsksForOverlayData() {
        RecordingController controller = new RecordingController();
        assertFalse("the default must stay off until the UI wave overrides it",
                controller.isExposureOverlayDataEnabled());
    }

    @Test
    public void previewProgressCarriesTheOverlayData() throws IOException {
        byte[] frame = loadCapturedFrames().get(0);
        GBxCartCommands.LiveCameraSettings settings = new GBxCartCommands.LiveCameraSettings(
                0x10000, 4, 0, 0, true, 0, 3, 1, false, 8, 1, false);
        GBxCartCommands.LivePalette palette = new GBxCartCommands.LivePalette("test",
                new int[]{0xFFFFFFFF, 0xFFAAAAAA, 0xFF555555, 0xFF000000});

        LiveExposureAnalysis.Result exposure = GBxCartCommands.computePreviewExposureData(
                frame, GBxCartCommands.LIVE_BRIGHT_TONE_INDEX, true);
        assertNotNull(exposure);

        GBxCartCommands.LiveCameraProgress progress = GBxCartCommands.LiveCameraProgress
                .previewWithExposureData(null, frame, "status", 7, settings, palette, null,
                        exposure.toneHistogram, exposure.clippedHighTiles,
                        exposure.clippedLowTiles);
        assertArrayEquals(exposure.toneHistogram, progress.exposureToneHistogram);
        assertEquals(exposure.clippedHighTiles, progress.exposureClippedHighTiles);
        assertEquals(exposure.clippedLowTiles, progress.exposureClippedLowTiles);
        assertSame(settings, progress.settings);
        assertSame(palette, progress.palette);
        assertEquals(7, progress.frameCount);
        assertNull("a preview progress is not a capture result",
                progress.captureRequestId);

        // every existing LiveCameraProgress consumer keeps its contract:
        // no overlay data means null histogram and zero counts
        GBxCartCommands.LiveCameraProgress plain =
                new GBxCartCommands.LiveCameraProgress(null, frame, "status", 7, settings,
                        palette, null);
        assertNull(plain.exposureToneHistogram);
        assertEquals(0, plain.exposureClippedHighTiles);
        assertEquals(0, plain.exposureClippedLowTiles);
    }

    /** Controller double that only inherits the interface defaults. */
    private static final class RecordingController
            implements GBxCartCommands.LiveCameraSettingsController {
        @Override
        public GBxCartCommands.LiveCameraSettings getSettings() {
            return null;
        }

        @Override
        public GBxCartCommands.LivePalette getPalette() {
            return null;
        }

        @Override
        public LiveEffect getEffect() {
            return null;
        }

        @Override
        public boolean isAutomaticAdjustmentEnabled() {
            return false;
        }

        @Override
        public void onAutomaticSettings(GBxCartCommands.LiveCameraSettings settings) {
        }
    }

    /** Loads every 3584-byte frame captured on physical readers. */
    private static List<byte[]> loadCapturedFrames() throws IOException {
        Path doc = Paths.get("..", "docs", "data", "simulator_frames.json")
                .toAbsolutePath().normalize();
        if (!Files.exists(doc)) {
            doc = Paths.get("docs", "data", "simulator_frames.json").toAbsolutePath().normalize();
        }
        String json = new String(Files.readAllBytes(doc), StandardCharsets.UTF_8);
        Type type = new TypeToken<CapturedFramesFile>() {}.getType();
        CapturedFramesFile file = new Gson().fromJson(json, type);
        assertNotNull(file.frames);
        assertFalse("simulator_frames.json must contain captured frames", file.frames.isEmpty());
        List<byte[]> frames = new ArrayList<>();
        for (CapturedFrame frame : file.frames) {
            if (frame.dataHex != null && frame.dataHex.length() == FRAME_SIZE * 2) {
                frames.add(hexToBytes(frame.dataHex));
            }
        }
        assertFalse("simulator_frames.json must contain 3584-byte frames", frames.isEmpty());
        return frames;
    }

    private static byte[] hexToBytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static final class CapturedFramesFile {
        List<CapturedFrame> frames;
    }

    private static final class CapturedFrame {
        String protocolId;
        @SerializedName("data_hex")
        String dataHex;
    }
}
