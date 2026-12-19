package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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
import java.util.List;

/**
 * Wire-level tests of {@link SimulatedReader} against the GBxCart RW L16
 * protocol and the camera frames actually captured from physical readers
 * (docs/data/simulator_frames.json). These run on the JVM: no device, no
 * reader hardware needed.
 */
public class SimulatedReaderTest {

    private SimulatedReader reader;
    private byte[] realFrame;

    @Before
    public void setUp() throws IOException {
        reader = new SimulatedReader();
        reader.connect();
        realFrame = loadFirstGbxCartRwFrame();
        reader.addCameraFrame(realFrame);
    }

    /** Loads a frame captured from a physical GBxCart RW (verified data, not synthesized). */
    private static byte[] loadFirstGbxCartRwFrame() throws IOException {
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
        for (CapturedFrame frame : file.frames) {
            if (frame.dataHex != null && frame.dataHex.length() == 3584 * 2) {
                return hexToBytes(frame.dataHex);
            }
        }
        throw new IOException("No 3584-byte frame found in " + doc);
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

    /** Reads exactly {@code length} bytes, mirroring GBxCartCommands.readExact. */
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

    private static void setVariable(SimulatedReader reader, int width, int variable, int value) {
        setVariable(reader, width, variable, value, false);
    }

    private static void setVariable(SimulatedReader reader, int width, int variable, int value,
                                    boolean ackMode) {
        ByteBuffer bb = ByteBuffer.allocate(10);
        bb.put((byte) (GBxCartConstants.DEVICE_CMD.get("SET_VARIABLE") & 0xFF));
        bb.put((byte) width);
        bb.putInt(variable);
        bb.putInt(value);
        byte[] command = bb.array();
        // in ACK mode the host escapes every 0xFF as FF FF (escapeGbxRwAckPayload)
        if (ackMode) {
            java.io.ByteArrayOutputStream escaped = new java.io.ByteArrayOutputStream();
            for (byte b : command) {
                escaped.write(b & 0xFF);
                if ((b & 0xFF) == 0xFF) escaped.write(0xFF);
            }
            command = escaped.toByteArray();
        }
        reader.write(command, 1000);
        byte[] ack = new byte[1];
        assertEquals(1, reader.read(ack, 1000));
        assertEquals(0x01, ack[0] & 0xFF);
    }

    private static void expectAck(SimulatedReader reader) throws IOException {
        byte[] ack = new byte[1];
        assertEquals(1, reader.read(ack, 1000));
        assertEquals(0x01, ack[0] & 0xFF);
    }

    /** Trigger write at 0xA000, mirroring captureLiveCameraFrame (raw mode). */
    private static void triggerExposure(SimulatedReader reader) throws IOException {
        setVariable(reader, 2, 0, 1);      // TRANSFER_SIZE = 1
        setVariable(reader, 4, 0, 0xA000); // ADDRESS = status/trigger register
        reader.write(new byte[]{
                (byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE") & 0xFF), 0x01}, 1000);
        expectAck(reader);
    }

    @Test
    public void cartWriteInlineAddressFormIsAcked() throws IOException {
        // Cart_write / writeRomRegister wire format: B2 + 4-byte big-endian
        // inline address + data byte. A write to 0x0000 (ROM/MBC register) is
        // acked as a no-op instead of crashing the parser.
        int writeCmd = GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE") & 0xFF;
        reader.write(new byte[]{(byte) writeCmd, 0x00, 0x00, 0x00, 0x00, (byte) 0xFF}, 1000);
        expectAck(reader);
        reader.write(new byte[]{(byte) writeCmd, 0x00, 0x00, (byte) 0xA0, 0x00, 0x01}, 1000);
        expectAck(reader);
    }

    private static byte[] readStatus(SimulatedReader reader) throws IOException {
        setVariable(reader, 2, 0, 1);
        setVariable(reader, 4, 0, 0xA000);
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);
        return readExact(reader, 1);
    }

    @Test
    public void firmwareQueryReturnsVerifiedL16PayloadLayout() throws IOException {
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("QUERY_FW_INFO") & 0xFF)}, 1000);
        byte[] response = readExact(reader, 23);
        // layout decoded by GBxCartCommands.decodeFirmwareMetadata
        assertEquals(0x08, response[0] & 0xFF);
        assertEquals('L', response[1] & 0xFF);
        int firmware = ((response[2] & 0xFF) << 8) | (response[3] & 0xFF);
        assertEquals(16, firmware);
        assertEquals(6, response[4] & 0xFF);
        assertEquals(11, response[9] & 0xFF); // "GBxCart RW\0" length
        assertEquals("GBxCart RW\0",
                new String(response, 10, 11, StandardCharsets.US_ASCII));
        assertEquals(0x01, response[21] & 0xFF); // power control supported
    }

    @Test
    public void ch34xFramingSyncPairsAreConsumedNotForwarded() throws IOException {
        // synchronizeCh34xReader sends 0xFF 0x18 pairs; the USB-UART chip eats
        // them, so the reader firmware must still answer the next command.
        reader.write(new byte[]{(byte) 0xFF, 0x18, (byte) 0xFF, 0x18,
                (byte) (GBxCartConstants.DEVICE_CMD.get("QUERY_FW_INFO") & 0xFF)}, 1000);
        byte[] response = readExact(reader, 23);
        assertEquals('L', response[1] & 0xFF);
        reader.write(new byte[]{(byte) 0xFF, 0x18, (byte) 0xFF, 0x18, (byte) 0xFF, 0x18}, 1000);
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("QUERY_FW_INFO") & 0xFF)}, 1000);
        assertEquals('L', readExact(reader, 23)[1] & 0xFF);
    }

    @Test
    public void ackTransportNegotiationSucceeds() {
        byte[] reply = new byte[1];
        reader.write(new byte[]{'~', 0}, 1000);
        assertEquals(1, reader.read(reply, 1000));
        assertEquals(0x06, reply[0] & 0xFF); // ACK transport supported

        reader.write(new byte[]{'~', 1}, 1000);
        assertEquals(1, reader.read(reply, 1000));
        assertEquals(0x06, reply[0] & 0xFF); // ACK mode enabled
    }

    @Test
    public void ackModeStreamsRealCapturedFrameIn64ByteWindows() throws IOException {
        byte[] reply = new byte[1];
        reader.write(new byte[]{'~', 1}, 1000);
        assertEquals(0x06, reader.read(reply, 1000) == 1 ? reply[0] & 0xFF : -1);
        // every device-to-host byte (command acks included) consumes the reader's
        // 64-byte window, exactly like GbxRwAckState.recordRead on the host.
        // The raw '~' mode response itself is outside the window: the host reads
        // it before the window accounting starts (setGbxRwAckMode uses readRawExact).
        int sinceAck = 0;
        int expectedSequence = 0;

        // trigger the capture, mirroring captureLiveCameraFrame in ACK mode
        setVariable(reader, 2, 0, 1, true);
        sinceAck++;
        setVariable(reader, 4, 0, 0xA000, true);
        sinceAck++;
        reader.write(new byte[]{
                (byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE") & 0xFF), 0x01}, 1000);
        assertEquals(1, reader.read(reply, 1000));
        assertEquals(0x01, reply[0] & 0xFF);
        sinceAck++;
        setVariable(reader, 2, 0, 3584, true);
        sinceAck++;
        setVariable(reader, 4, 0, 0xA100, true);
        sinceAck++;

        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);

        byte[] frame = new byte[3584];
        int offset = 0;
        byte[] window = new byte[64];
        while (offset < frame.length) {
            int read = reader.read(window, 1000);
            assertTrue(read > 0);
            System.arraycopy(window, 0, frame, offset, read);
            offset += read;
            sinceAck += read;
            if (sinceAck == 64 && offset < frame.length) {
                // the host acknowledges each full 64-byte window (raw FF 06 <seq>)
                reader.write(new byte[]{(byte) 0xFF, 0x06, (byte) expectedSequence}, 1000);
                expectedSequence = (expectedSequence + 1) & 0xFF;
                sinceAck = 0;
            }
        }
        assertArrayEquals("ACK-windowed read must return the exact captured frame",
                realFrame, frame);
    }

    /** Reads exactly {@code length} bytes in ACK mode, acking each full 64-byte
     * window like GBxCartCommands.readFromDevice. {@code windowAlreadyUsed} is
     * the number of device bytes consumed since the last ACK (command acks). */
    private static byte[] readExactAcked(SimulatedReader reader, int length,
                                         int windowAlreadyUsed) throws IOException {
        byte[] out = new byte[length];
        int offset = 0;
        int sinceAck = windowAlreadyUsed;
        int sequence = 0;
        byte[] chunk = new byte[Math.min(length, 64)];
        while (offset < length) {
            int read = reader.read(chunk, 1000);
            assertTrue("Timed out after " + offset + "/" + length + " bytes", read > 0);
            System.arraycopy(chunk, 0, out, offset, read);
            offset += read;
            sinceAck += read;
            if (sinceAck == 64 && offset < length) {
                reader.write(new byte[]{(byte) 0xFF, 0x06, (byte) sequence}, 1000);
                sequence = (sequence + 1) & 0xFF;
                sinceAck = 0;
            }
        }
        return out;
    }

    @Test
    public void ackModeNegotiationResponseDoesNotConsumeTheFirstWindow() throws IOException {
        // Regression: the raw 0x06 response to the '~' handshake is read outside
        // the host's ACK-window accounting (readRawExact), so it must not reduce
        // the first 64-byte window (seen on device as
        // "Timed out reading 64 bytes; received 63").
        byte[] reply = new byte[1];
        reader.write(new byte[]{'~', 1}, 1000);
        assertEquals(1, reader.read(reply, 1000));
        assertEquals(0x06, reply[0] & 0xFF);

        setVariable(reader, 2, 0, 1, true);
        setVariable(reader, 4, 0, 0xA000, true);
        reader.write(new byte[]{
                (byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE") & 0xFF), 0x01}, 1000);
        expectAck(reader);
        setVariable(reader, 2, 0, 64, true);
        setVariable(reader, 4, 0, 0xA100, true);
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);
        byte[] window = readExactAcked(reader, 64, 5);
        assertArrayEquals("first ACK window must carry the first 64 frame bytes",
                java.util.Arrays.copyOfRange(realFrame, 0, 64), window);
    }

    @Test
    public void ackModeRecoveryHandshakeIsAcceptedWhileAwaitingAcknowledgement() throws IOException {
        // Regression: recoverGbxRwAckTransport sends '~' 0x01 while the reader
        // still waits for an ACK; the reader must resynchronise instead of
        // swallowing the command (which left the transport desynced 60/64 on
        // device and broke every later read).
        byte[] reply = new byte[1];
        reader.write(new byte[]{'~', 1}, 1000);
        assertEquals(1, reader.read(reply, 1000));
        assertEquals(0x06, reply[0] & 0xFF);

        // exhaust the window without ever sending the host ACK: 64 command acks
        for (int i = 0; i < 64; i++) {
            setVariable(reader, 2, 3, i, true);
        }
        assertEquals("reader must hold further bytes until the ACK",
                0, reader.read(new byte[1], 50));

        // recovery: '~' 0x01 while awaiting the ACK must restart the transport
        reader.write(new byte[]{'~', 1}, 1000);
        assertEquals(1, reader.read(reply, 1000));
        assertEquals(0x06, reply[0] & 0xFF);

        setVariable(reader, 2, 0, 1, true);
        setVariable(reader, 4, 0, 0xA000, true);
        reader.write(new byte[]{
                (byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE") & 0xFF), 0x01}, 1000);
        expectAck(reader);
        setVariable(reader, 2, 0, 64, true);
        setVariable(reader, 4, 0, 0xA100, true);
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);
        byte[] after = readExactAcked(reader, 64, 5);
        assertArrayEquals("transport must be usable again after the recovery handshake",
                java.util.Arrays.copyOfRange(realFrame, 0, 64), after);
    }

    @Test
    public void hostWritesAreUnescapedInAckMode() throws IOException {
        // seed a known value at 0xA0FF inside the SRAM window (raw mode)
        setVariable(reader, 4, 0, 0xA0FF);
        int writeCmd = GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE") & 0xFF;
        reader.write(new byte[]{(byte) writeCmd, 0x5A}, 1000);
        expectAck(reader);

        byte[] reply = new byte[1];
        reader.write(new byte[]{'~', 1}, 1000);
        assertEquals(1, reader.read(reply, 1000));

        // an address containing 0xFF (0xA0FF) must survive the 0xFF -> FF FF host
        // escaping and select the right SRAM address
        setVariable(reader, 4, 0, 0xA0FF, true);
        setVariable(reader, 2, 0, 1, true);
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);
        byte[] value = readExact(reader, 1);
        assertEquals("escaped SET_VARIABLE must address 0xA0FF", 0x5A, value[0] & 0xFF);
    }

    @Test
    public void cameraStatusIsBusyThenReady() throws IOException {
        triggerExposure(reader);
        byte[] status = readStatus(reader);
        assertEquals("camera must report busy right after the trigger", 1, status[0] & 0xFF);

        status = readStatus(reader);
        assertEquals("camera must report ready after the frame is exposed", 0, status[0] & 0xFF);
    }

    @Test
    public void rawModeReturnsTheWholeCapturedFrameInOneRead() throws IOException {
        triggerExposure(reader);
        setVariable(reader, 2, 0, 3584);
        setVariable(reader, 4, 0, 0xA100);
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);
        byte[] frame = readExact(reader, 3584);
        assertArrayEquals(realFrame, frame);
    }

    @Test
    public void eachTriggerExposesTheNextCapturedFrame() throws IOException {
        byte[] secondFrame = new byte[3584];
        for (int i = 0; i < secondFrame.length; i++) secondFrame[i] = (byte) (0xA0 ^ i);
        reader.addCameraFrame(secondFrame);

        triggerExposure(reader);
        // CLK_TOGGLE (count + frequency byte) is an acked no-op in the simulator:
        // the staged frame is already complete once the trigger exposed it
        ByteBuffer toggle = ByteBuffer.allocate(6);
        toggle.put((byte) (GBxCartConstants.DEVICE_CMD.get("CLK_TOGGLE") & 0xFF));
        toggle.putInt(70000);
        toggle.put((byte) 1); // clock frequency MHz
        reader.write(toggle.array(), 1000);
        expectAck(reader);

        setVariable(reader, 2, 0, 3584);
        setVariable(reader, 4, 0, 0xA100);
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);
        byte[] frame = readExact(reader, 3584);
        assertArrayEquals("the first trigger exposes the first captured frame",
                realFrame, frame);

        triggerExposure(reader);
        setVariable(reader, 2, 0, 3584);
        setVariable(reader, 4, 0, 0xA100);
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);
        frame = readExact(reader, 3584);
        assertArrayEquals("each trigger must expose the next captured frame",
                secondFrame, frame);
    }

    @Test
    public void frameSourceFailureFailsTheTriggerWrite() throws IOException {
        // A camera source that dies (PhoneCameraSimulator stall after a HAL
        // failure) must fail the capture loudly: the error propagates out of
        // the trigger write so the live loop reports it and offers the retry,
        // instead of freezing the preview on the last exposed frame.
        reader.setCameraFrameSource((parameters, dither) -> {
            throw new IllegalStateException("Phone camera stalled: no frame for 3042 ms");
        });
        try {
            triggerExposure(reader);
            fail("the trigger write must fail when the frame source throws");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("Camera frame source failed"));
        }
    }

    @Test
    public void sramDataWriteLandsAtTheConfiguredAddress() throws IOException {
        byte[] registers = {0x11, 0x22, 0x33};
        setVariable(reader, 4, 0, 0xA001); // ADDRESS
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE_SRAM") & 0xFF)}, 1000);
        reader.write(registers, 1000);
        expectAck(reader);

        setVariable(reader, 2, 0, 3);
        setVariable(reader, 4, 0, 0xA001);
        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ") & 0xFF)}, 1000);
        assertArrayEquals(registers, readExact(reader, 3));
    }

    @Test
    public void queryCartPowerTracksPowerState() throws IOException {
        int query = GBxCartConstants.DEVICE_CMD.get("QUERY_CART_PWR") & 0xFF;
        reader.write(new byte[]{(byte) query}, 1000);
        byte[] state = readExact(reader, 1);
        assertEquals("cart power starts off", 0, state[0] & 0xFF);

        reader.write(new byte[]{(byte) (GBxCartConstants.DEVICE_CMD.get("CART_PWR_ON") & 0xFF)}, 1000);
        expectAck(reader);

        reader.write(new byte[]{(byte) query}, 1000);
        state = readExact(reader, 1);
        assertEquals("cart power must be on after CART_PWR_ON", 1, state[0] & 0xFF);
    }

    @Test
    public void unknownCommandFailsLoudly() {
        try {
            reader.write(new byte[]{0x55}, 1000);
            throw new AssertionError("Expected an unknown-command failure");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("0x55"));
        }
    }
}
