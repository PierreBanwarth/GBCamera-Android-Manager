package com.mraulio.gbcameramanager.presetlab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.mraulio.gbcameramanager.ui.usbserial.LiveCameraProfile;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Inflater;

/**
 * JVM tests of the report rendering: CSV escaping, preview PNGs of the
 * quantized frames (decoded back structurally — no ImageIO on this class
 * path), ready-to-paste profile lines, and the pure ranking helpers of
 * PresetLab. No real photo folder is read.
 */
public class LabReportsTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void csvLineEscapesSeparatorsAndQuotes() {
        assertEquals("a,b,c", LabReports.csvLine("a", "b", "c"));
        // a trailing null field keeps its separator (empty last column)
        assertEquals("plain,", LabReports.csvLine("plain", null));
        assertEquals("\"b,c\"", LabReports.csvLine("b,c"));
        assertEquals("\"say \"\"hi\"\"\"", LabReports.csvLine("say \"hi\""));
        assertEquals("a,\"b,c\",\"say \"\"hi\"\"\",plain",
                LabReports.csvLine("a", "b,c", "say \"hi\"", "plain"));
    }

    @Test
    public void grayPngRoundTripsThroughStructure() throws Exception {
        // a 4x2 gray pattern through the pure-java encoder
        byte[] gray = {0, (byte) 85, (byte) 170, (byte) 255, (byte) 255, (byte) 170, (byte) 85, 0};
        byte[] png = GrayPng.encode(gray, 4, 2);
        // signature
        assertEquals((byte) 0x89, png[0]);
        assertEquals("PNG", new String(png, 1, 3, java.nio.charset.StandardCharsets.US_ASCII));
        // IHDR: 4x2, bit depth 8, color type 0 (grayscale)
        ByteBuffer ihdr = chunk(png, "IHDR");
        assertEquals(4, ihdr.getInt());
        assertEquals(2, ihdr.getInt());
        assertEquals(8, ihdr.get());
        assertEquals(0, ihdr.get());
        // IDAT: filter byte 0 per row + the raw gray values
        ByteBuffer idat = chunk(png, "IDAT");
        byte[] inflated = inflate(idat.array(), idat.arrayOffset(), idat.remaining());
        assertEquals(2 * (4 + 1), inflated.length);
        assertEquals(0, inflated[0]);
        assertEquals(0, inflated[1]);
        assertEquals(85, inflated[2] & 0xFF);
        assertEquals(255, inflated[4] & 0xFF);
        assertEquals(0, inflated[5 + 4]);
        // IEND present
        int iend = indexOf(png, toAscii("IEND"));
        assertTrue("IEND chunk missing", iend > 0);
        assertEquals(png.length, iend + "IEND".length() + 4);
    }

    @Test
    public void previewPngRendersTheFourGrayLevelsUpscaled() throws Exception {
        // tone 0 = white with the Game Boy convention the encoder emits
        byte[] whiteFrame = new byte[3584];
        byte[] blackFrame = new byte[3584];
        java.util.Arrays.fill(blackFrame, (byte) 0xFF);
        Path folder = temporaryFolder.newFolder("scene").toPath();
        Path white = folder.resolve("white.png");
        Path black = folder.resolve("black.png");
        LabReports.writePreviewPng(whiteFrame, 4, white);
        LabReports.writePreviewPng(blackFrame, 4, black);
        byte[] whitePng = Files.readAllBytes(white);
        byte[] blackPng = Files.readAllBytes(black);
        ByteBuffer whiteIhdr = chunk(whitePng, "IHDR");
        assertEquals(512, whiteIhdr.getInt());
        assertEquals(448, whiteIhdr.getInt());
        // all-white frame -> every gray sample 255; all-black -> 0
        assertEquals(255, firstGraySample(whitePng, 512));
        assertEquals(0, firstGraySample(blackPng, 512));
    }

    @Test
    public void profileLineIsDecodableWithinLiveCameraProfileBounds() {
        PresetCandidate candidate = new PresetCandidate(3, 12, false, 2);
        String line = LabReports.profileLine("PresetLab rue", candidate, 500_000);
        LiveCameraProfile profile = LiveCameraProfile.decode(line);
        assertEquals("PresetLab rue", profile.name);
        assertEquals(500_000, profile.exposureMicroseconds);
        assertEquals(4, profile.gainIndex);
        assertEquals(192, profile.voltageOutMillivolts);
        assertEquals(2, profile.edgeOperation);
        assertEquals(12, profile.contrastLevel);
        assertEquals(3, profile.ditherPattern);
        assertFalse("manual preset", profile.autoEnabled);
        assertEquals(LabReports.DEFAULT_PALETTE_ID, profile.paletteId);
        // out-of-bounds exposures are clamped into the register bounds
        LiveCameraProfile clamped =
                LiveCameraProfile.decode(LabReports.profileLine("x", candidate, Integer.MAX_VALUE));
        assertEquals(LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS, clamped.exposureMicroseconds);
        LiveCameraProfile floor =
                LiveCameraProfile.decode(LabReports.profileLine("x", candidate, 0));
        assertEquals(LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS, floor.exposureMicroseconds);
    }

    @Test
    public void writeTextCreatesParentFolders() throws Exception {
        Path file = temporaryFolder.getRoot().toPath().resolve("a/b/c/summary.md");
        LabReports.writeText(file, "hello");
        assertEquals("hello", new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void rankingSortsByMeanScoreAndBreaksEdgeTiesTowards2D() {
        PresetCandidate strong = new PresetCandidate(1, 8, true, 0);
        PresetCandidate weak = new PresetCandidate(2, 8, true, 0);
        PresetLab.PhotoSweep sweep = new PresetLab.PhotoSweep("photo.jpg");
        sweep.byToneId.put(strong.id(), new CandidateScorer.SweepResult(
                1.0f, 32768, 0.8, 0.9, 0, 0, 1.0f, 32768, true));
        sweep.byToneId.put(weak.id(), new CandidateScorer.SweepResult(
                1.0f, 32768, 0.4, 0.6, 3, 3, 1.0f, 32768, true));
        List<PresetLab.RankedCandidate> ranking =
                PresetLab.rankCandidates(Collections.singletonList(sweep), Arrays.asList(strong, weak));
        assertEquals(8, ranking.size());
        // the strong tone combination wins, and its 2D edge variant ranks first
        assertEquals(strong.id(), PresetLab.toneIdOf(ranking.get(0).candidate));
        assertEquals(0, ranking.get(0).candidate.edgeOperation);
        assertEquals(0.8, ranking.get(0).meanScore, 1e-9);
        // the four edges of one combination share the same score in the order
        // 2D, Vertical, None, Horizontal
        for (int rank = 0; rank < 4; rank++) {
            assertEquals(0.8, ranking.get(rank).meanScore, 1e-9);
        }
        assertEquals(2, ranking.get(1).candidate.edgeOperation); // Vertical
        assertEquals(3, ranking.get(2).candidate.edgeOperation); // None
        assertEquals(1, ranking.get(3).candidate.edgeOperation); // Horizontal
        // then the weaker combination, 2D first again
        assertEquals(weak.id(), PresetLab.toneIdOf(ranking.get(4).candidate));
        assertEquals(0.4, ranking.get(4).meanScore, 1e-9);
    }

    @Test
    public void edgeTieBreakOrderIs2DVerticalNoneHorizontal() {
        List<Integer> preferences = Arrays.asList(
                PresetCandidate.edgePreference(0), PresetCandidate.edgePreference(2),
                PresetCandidate.edgePreference(3), PresetCandidate.edgePreference(1));
        assertEquals(Arrays.asList(0, 1, 2, 3), preferences);
    }

    @Test
    public void resolvePathHonoursEnvironmentAndFallsBack() {
        assertEquals(Paths.get("C:/tmp/photos"), PresetLab.resolvePath(" C:/tmp/photos ", "fallback"));
        assertEquals(Paths.get("fallback"), PresetLab.resolvePath(null, "fallback"));
        assertEquals(Paths.get("fallback"), PresetLab.resolvePath("  ", "fallback"));
    }

    // ------------------------------------------------------------ png helpers

    /** Locates a chunk by type and returns its (CRC-verified) data as a buffer. */
    private static ByteBuffer chunk(byte[] png, String type) {
        int start = indexOf(png, toAscii(type));
        assertTrue("chunk " + type + " missing", start >= 8);
        int length = ByteBuffer.wrap(png, start - 4, 4).getInt();
        byte[] data = Arrays.copyOfRange(png, start + type.length(), start + type.length() + length);
        // CRC check
        CRC32 crc = new CRC32();
        crc.update(png, start, type.length() + length);
        int stored = ByteBuffer.wrap(png, start + type.length() + length, 4).getInt();
        assertEquals("CRC of " + type, (int) crc.getValue(), stored);
        return ByteBuffer.wrap(data);
    }

    private static int firstGraySample(byte[] png, int width) throws Exception {
        ByteBuffer idat = chunk(png, "IDAT");
        byte[] inflated = inflate(idat.array(), idat.arrayOffset(), idat.remaining());
        return inflated[1] & 0xFF; // first filter byte at 0, first sample at 1
    }

    private static byte[] inflate(byte[] data, int offset, int length) throws Exception {
        Inflater inflater = new Inflater();
        inflater.setInput(data, offset, length);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[64 * 1024];
        while (!inflater.finished()) {
            int count = inflater.inflate(buffer);
            if (count == 0 && inflater.needsInput()) break;
            out.write(buffer, 0, count);
        }
        inflater.end();
        return out.toByteArray();
    }

    private static byte[] toAscii(String text) {
        return text.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }
}
