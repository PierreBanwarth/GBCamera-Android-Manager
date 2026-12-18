package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;

import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * JVM tests of the multi-frame stack wiring of the live capture loop
 * ({@code GBxCartCommands.FrameStackCapture} plus the pure loop branch
 * {@code GBxCartCommands.processStackedFrame} / {@code stackCaptureFailure}
 * / {@code applyFrameAutoExposure}). The stacked frames are captured through
 * the wire-level {@link SimulatedReader} protocol from the frames really
 * captured on physical readers (docs/data/simulator_frames.json), the same
 * way {@link SimulatedReaderTest} drives it: no device, no reader hardware.
 *
 * <p>The full {@code LiveCameraAsyncTask.doInBackground} loop itself cannot
 * run on the JVM (its AppTask base publishes through an Android Handler), so
 * the loop's stack branch is tested through the exact pure methods the loop
 * calls, in the same order.</p>
 */
public class FrameStackCaptureTest {

    private static final int FRAME_SIZE = 16 * 14 * 16;

    private GBxCartCommands.FrameStackCapture stack;
    private GBxCartCommands.LiveCameraSettings settings;
    private GBxCartCommands.LivePalette palette;
    private FakeSettingsController controller;

    @Before
    public void setUp() {
        stack = new GBxCartCommands.FrameStackCapture();
        settings = new GBxCartCommands.LiveCameraSettings(
                0x10000, 4, 0, 0, true, 0, 3, 1, false, 8, 1, false);
        palette = new GBxCartCommands.LivePalette("test",
                new int[]{0xFFFFFFFF, 0xFFAAAAAA, 0xFF555555, 0xFF000000});
        controller = new FakeSettingsController(settings);
    }

    // ------------------------------------------------------------ test doubles

    /** Controller double that counts the published auto exposure settings. */
    private static final class FakeSettingsController implements GBxCartCommands.LiveCameraSettingsController {
        final GBxCartCommands.LiveCameraSettings settings;
        int automaticSettingsCalls;

        FakeSettingsController(GBxCartCommands.LiveCameraSettings settings) {
            this.settings = settings;
        }

        @Override
        public GBxCartCommands.LiveCameraSettings getSettings() {
            return settings;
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
            return true;
        }

        @Override
        public void onAutomaticSettings(GBxCartCommands.LiveCameraSettings adjusted) {
            automaticSettingsCalls++;
        }
    }

    // ------------------------------------------------- captured frames loading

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

    // ------------------------------------------------- wire-level capture helpers

    private static void setVariable(SimulatedReader reader, int width, int variable, int value)
            throws IOException {
        ByteBuffer bb = ByteBuffer.allocate(10);
        bb.put((byte) (GBxCartConstants.DEVICE_CMD.get("SET_VARIABLE") & 0xFF));
        bb.put((byte) width);
        bb.putInt(variable);
        bb.putInt(value);
        reader.write(bb.array(), 1000);
        byte[] ack = new byte[1];
        assertEquals(1, reader.read(ack, 1000));
        assertEquals(0x01, ack[0] & 0xFF);
    }

    private static void expectAck(SimulatedReader reader) throws IOException {
        byte[] ack = new byte[1];
        assertEquals(1, reader.read(ack, 1000));
        assertEquals(0x01, ack[0] & 0xFF);
    }

    private static byte[] readStatus(SimulatedReader reader) throws IOException {
        setVariable(reader, 2, 0, 1);
        setVariable(reader, 4, 0, 0xA000);
        reader.write(new byte[]{
                (byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);
        byte[] status = new byte[1];
        int read = reader.read(status, 1000);
        assertTrue("Timed out reading the camera status", read > 0);
        return status;
    }

    private static byte[] readExact(SimulatedReader reader, int length) throws IOException {
        byte[] out = new byte[length];
        int offset = 0;
        while (offset < length) {
            byte[] chunk = new byte[length - offset];
            int read = reader.read(chunk, 1000);
            assertTrue("Timed out after " + offset + "/" + length + " bytes", read > 0);
            System.arraycopy(chunk, 0, out, offset, read);
            offset += read;
        }
        return out;
    }

    /**
     * Captures the next queued frame over the simulated wire, mirroring
     * GBxCartCommands.captureLiveCameraFrame: trigger write at 0xA000, busy
     * then ready status, frame read at 0xA100.
     */
    private static byte[] captureNextFrame(SimulatedReader reader) throws IOException {
        setVariable(reader, 2, 0, 1);      // TRANSFER_SIZE = 1
        setVariable(reader, 4, 0, 0xA000); // ADDRESS = status/trigger register
        reader.write(new byte[]{
                (byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE") & 0xFF), 0x01}, 1000);
        expectAck(reader);
        assertEquals("camera must report busy right after the trigger", 1, readStatus(reader)[0] & 0xFF);
        assertEquals("camera must report ready after the frame is exposed", 0, readStatus(reader)[0] & 0xFF);
        setVariable(reader, 2, 0, FRAME_SIZE);
        setVariable(reader, 4, 0, 0xA100);
        reader.write(new byte[]{
                (byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);
        return readExact(reader, FRAME_SIZE);
    }

    // ------------------------------------------------------------------- tests

    @Test
    public void frameCountBelowTwoIsRejected() {
        try {
            stack.request("base", 1, false, false, false);
            fail("frameCount 1 must be rejected");
        } catch (IllegalArgumentException expected) {
        }
        try {
            stack.request("base", 0, false, false, false);
            fail("frameCount 0 must be rejected");
        } catch (IllegalArgumentException expected) {
        }
        // a rejected request leaves no state behind
        assertFalse(stack.hasPendingOrActiveStack());
        assertNull(stack.request("base", 4, false, false, false));
    }

    @Test
    public void stackRequestsAreRefusedWhileExclusiveWorkRuns() {
        assertNotNull("no base id must be refused", stack.request(null, 4, false, false, false));
        assertNotNull("empty base id must be refused", stack.request("", 4, false, false, false));
        assertNotNull("closed loop must be refused", stack.request("base", 4, true, false, false));
        assertNotNull("outstanding dedicated capture must be refused",
                stack.request("base", 4, false, true, false));
        assertNotNull("active recording must be refused",
                stack.request("base", 4, false, false, true));

        assertNull(stack.request("base", 4, false, false, false));
        assertNotNull("a second armed stack must be refused",
                stack.request("other", 4, false, false, false));
        // while armed (pending) the reciprocity guard of requestNextCapture holds
        assertTrue(stack.hasPendingOrActiveStack());
        assertTrue(stack.startPendingStack());
        assertTrue("a stack running must be refused too",
                stack.request("other", 4, false, false, false) != null);
        assertTrue("reciprocity guard still holds while the stack runs",
                stack.hasPendingOrActiveStack());
    }

    @Test
    public void stackOfFourOnSimulatedReaderDeliversRequantizedFrame() throws IOException {
        List<byte[]> capturedFrames = loadCapturedFrames();
        SimulatedReader reader = new SimulatedReader();
        reader.connect();
        // queue exactly four frames, the only ones the stack may consume
        for (int i = 0; i < 4; i++) {
            reader.addCameraFrame(capturedFrames.get(i % capturedFrames.size()));
        }

        assertNull(stack.request("long-1", 4, false, false, false));
        FrameStacker oracle = new FrameStacker(4);
        LiveAutoExposure.Session autoSession = new LiveAutoExposure.Session();
        GBxCartCommands.LiveCameraProgress delivered = null;
        long captureTimestampNanos = 1_000_000L;

        for (int iteration = 1; iteration <= 4; iteration++) {
            // loop top: consume the armed request, hold the exposure
            boolean stackActive = stack.startPendingStack() || stack.isStackActive();
            assertTrue("the stack must be active while accumulating", stackActive);
            assertTrue("the exposure must be frozen while the stack runs", stack.isExposureFrozen());

            byte[] frame = captureNextFrame(reader);
            assertArrayEquals("frames must be the queued ones, in queue order",
                    capturedFrames.get((iteration - 1) % capturedFrames.size()), frame);

            // frozen auto exposure: nothing is published to the controller
            StringBuilder status = new StringBuilder();
            GBxCartCommands.LiveCameraSettings held =
                    GBxCartCommands.applyFrameAutoExposure(frame, settings, autoSession,
                            controller, true, false, stack.isExposureFrozen(), status);
            assertSame("a frozen auto exposure must return the settings unchanged", settings, held);
            assertEquals("no auto settings may be published while frozen",
                    0, controller.automaticSettingsCalls);
            assertEquals("no Auto status line while frozen", 0, status.length());

            oracle.addFrame(frame);
            GBxCartCommands.LiveCameraProgress result = GBxCartCommands.processStackedFrame(
                    stack, frame, settings, palette, iteration, captureTimestampNanos);
            if (iteration < 4) {
                assertNull("nothing is delivered before the last frame", result);
            } else {
                delivered = result;
            }
        }

        assertNotNull("the completed stack must be delivered", delivered);
        assertEquals("the delivered id is the base id with the documented suffix",
                "long-1#stack", delivered.captureRequestId);
        assertNull("a successful delivery carries no error", delivered.captureError);
        assertSame(delivered.settings, settings);
        assertSame(delivered.palette, palette);
        assertEquals(4, delivered.frameCount);
        assertEquals(captureTimestampNanos, delivered.captureTimestampNanos);
        assertArrayEquals("the delivered frame is the requantized stack of exactly "
                + "the four consecutive captured frames", oracle.requantize(), delivered.frame);

        // normal loop life resumes
        assertFalse(stack.isStackActive());
        assertFalse("the exposure must be unfrozen after the delivery", stack.isExposureFrozen());
        assertFalse(stack.hasPendingOrActiveStack());
        assertNull("no further frame is stacked after the delivery",
                GBxCartCommands.processStackedFrame(stack, new byte[FRAME_SIZE], settings,
                        palette, 5, captureTimestampNanos));

        // auto exposure resumes on the next frame: the controller is published again
        StringBuilder status = new StringBuilder();
        GBxCartCommands.applyFrameAutoExposure(new byte[FRAME_SIZE], settings, autoSession,
                controller, true, false, false, status);
        assertEquals("auto settings are published again after the stack", 1,
                controller.automaticSettingsCalls);
        assertTrue("the Auto status line is back", status.length() > 0);

        // and a new stack can be armed again
        assertNull(stack.request("long-2", 2, false, false, false));
    }

    @Test
    public void midStackFailureFailsTheBaseIdAndAbandonsThePartialStack() throws IOException {
        List<byte[]> capturedFrames = loadCapturedFrames();

        assertNull(stack.request("long-3", 4, false, false, false));
        assertTrue(stack.startPendingStack());
        assertTrue(stack.addFrame(capturedFrames.get(0)));
        assertTrue(stack.addFrame(capturedFrames.get(1)));
        assertFalse("two of four frames are not a complete stack", stack.isComplete());

        GBxCartCommands.LiveCameraProgress failure = GBxCartCommands.stackCaptureFailure(
                stack, "Live camera stopped before the multi-frame stack completed",
                settings, 2);
        assertNotNull(failure);
        assertEquals("the failure goes to the base id, not the delivery id",
                "long-3", failure.captureRequestId);
        assertEquals("Multi-frame stack capture failed", failure.status);
        assertNotNull(failure.captureError);
        assertTrue("the failure message states the accumulated frames: " + failure.captureError,
                failure.captureError.contains("2 of 4 frames accumulated"));
        assertTrue("the failure message says no partial photo is delivered: " + failure.captureError,
                failure.captureError.contains("no partial photo was delivered"));
        assertNull("no frame rides along a failure", failure.frame);

        // the partial stack is abandoned and the loop state is clean again
        assertFalse(stack.isStackActive());
        assertFalse(stack.hasPendingOrActiveStack());
        assertNull("no leftover failure once the stack is gone",
                GBxCartCommands.stackCaptureFailure(stack, "nothing running", settings, 0));
        assertNull("a new stack can be armed after the failure",
                stack.request("long-4", 2, false, false, false));
    }

    @Test
    public void emptyStateIsInert() {
        assertFalse(stack.startPendingStack());
        assertFalse(stack.isStackActive());
        assertFalse(stack.isExposureFrozen());
        assertFalse(stack.hasPendingOrActiveStack());
        assertFalse(stack.isComplete());
        assertNull(stack.takeUnfinished());
        assertNull(GBxCartCommands.processStackedFrame(stack, new byte[FRAME_SIZE],
                settings, palette, 1, 0L));
    }
}
