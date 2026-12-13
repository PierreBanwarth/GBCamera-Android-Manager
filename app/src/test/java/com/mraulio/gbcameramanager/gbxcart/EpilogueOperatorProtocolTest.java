package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

/**
 * JVM tests of the Epilogue GB Operator wire protocol against a scripted fake of the
 * device side, transcribed from the official SDK (epilogue-co/operator-sdk-js v0.3.0).
 * No hardware is involved; the constants these tests pin down are the documented SDK
 * ones (confidence: documented, unverified on physical hardware).
 */
public class EpilogueOperatorProtocolTest {

    // ------------------------------------------------------------------ helpers

    /** Minimal fake of the Operator firmware side of the SDK protocol. */
    private static final class ScriptedOperatorDevice implements SerialLink {
        final Deque<Byte> pending = new ArrayDeque<>();
        final List<byte[]> written = new ArrayList<>();
        byte[] infoPacket = buildInfoPacket(10, 1, 2, 0);
        int failedReadyCommands = 0;   // answer this many commands with garbage READY
        int errorStatus = -1;          // when >= 0, send an error packet + DONE status
        boolean zeroRequestIdDone = false; // answer DONE with request id 0 (pre-SDK firmware)
        boolean sawAbort;
        int crcErrors;

        @Override
        public SerialIdentity identity() {
            return new SerialIdentity(0x16D0, 0x123D, "GB Operator", "dev");
        }

        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public void setParameters(int baudRate, int dataBits, int stopBits, int parity) {
        }

        @Override
        public int read(byte[] dest, int timeoutMs) {
            int n = Math.min(dest.length, pending.size());
            for (int i = 0; i < n; i++) dest[i] = pending.poll();
            return n;
        }

        @Override
        public void write(byte[] source, int timeoutMs) {
            byte[] copy = Arrays.copyOf(source, source.length);
            written.add(copy);
            if (isAbort(copy)) {
                sawAbort = true;
                return;
            }
            if (source.length == EpilogueOperatorCommands.CMD_SIZE) {
                int expectedCrc = EpilogueOperatorCommands.crc32Mpeg2(copy,
                        EpilogueOperatorCommands.CMD_CRC);
                if (expectedCrc != EpilogueOperatorCommands.u32(copy, EpilogueOperatorCommands.CMD_CRC)) {
                    crcErrors++;
                }
                respond((source[0] & 0xFF), source);
            }
        }

        private boolean isAbort(byte[] data) {
            byte[] magic = EpilogueOperatorCommands.ABORT_MAGIC;
            for (int i = 0; i < magic.length; i++) {
                if (data[i] != magic[i] || data[8 + i] != (byte) (magic[i] ^ 0xFF)) return false;
            }
            return true;
        }

        private void respond(int op, byte[] cmd) {
            boolean readyOk = failedReadyCommands-- <= 0;
            enqueue(readyPacket(op, readyOk));
            if (!readyOk) return;  // garbage instead of a usable READY
            switch (op) {
                case EpilogueOperatorCommands.OP_PING: {
                    byte[] data = new byte[EpilogueOperatorCommands.PKT_SIZE];
                    data[0] = (byte) ~cmd[EpilogueOperatorCommands.DATA_OFFSET];
                    enqueue(data);
                    enqueueDone(op, cmd);
                    break;
                }
                case EpilogueOperatorCommands.OP_GET_INFO: {
                    enqueue(infoPacket);
                    enqueueDone(op, cmd);
                    break;
                }
                case EpilogueOperatorCommands.OP_CART_STATUS: {
                    enqueue(buildSignaturePacket());
                    enqueueDone(op, cmd);
                    break;
                }
                case EpilogueOperatorCommands.OP_ROM_READ:
                case EpilogueOperatorCommands.OP_SAVE_READ: {
                    int length = EpilogueOperatorCommands.u32(cmd, EpilogueOperatorCommands.DATA_OFFSET + 4);
                    // ROM data starts with the fake DONE header (exercise operator.ts
                    // isDone); save data is plain.
                    byte fill = op == EpilogueOperatorCommands.OP_ROM_READ ? (byte) 0xA5 : (byte) 0xA6;
                    enqueue(dataPacket(op, cmd[EpilogueOperatorCommands.REQUEST_ID_OFFSET],
                            fill, length));
                    enqueueDone(op, cmd);
                    break;
                }
                case EpilogueOperatorCommands.OP_CAMERA_CAPTURE: {
                    enqueue(dataPacket(op, cmd[EpilogueOperatorCommands.REQUEST_ID_OFFSET],
                            (byte) 0x3C, EpilogueOperatorCommands.CAMERA_FRAME_SIZE));
                    enqueueDone(op, cmd);
                    break;
                }
                case EpilogueOperatorCommands.OP_CAMERA_START:
                case EpilogueOperatorCommands.OP_CAMERA_STOP:
                case EpilogueOperatorCommands.OP_SESSION_BEGIN:
                case EpilogueOperatorCommands.OP_SESSION_END: {
                    enqueueDone(op, cmd);
                    break;
                }
                default:
                    // firmware without the command: DONE with status 0 and request id 0
                    enqueue(donePacket(op, (byte) 0, EpilogueOperatorCommands.STATUS_UNKNOWN_COMMAND));
            }
        }

        /** DONE packet, optionally preceded by a 64-byte device error packet. */
        private void enqueueDone(int op, byte[] cmd) {
            if (errorStatus >= 0) {
                byte[] error = new byte[EpilogueOperatorCommands.CMD_SIZE];
                error[0] = EpilogueOperatorCommands.ERROR_MAGIC[0];
                error[1] = EpilogueOperatorCommands.ERROR_MAGIC[1];
                error[EpilogueOperatorCommands.ERROR_CODE] = (byte) errorStatus;
                enqueue(error);
                enqueue(donePacket(op, cmd[EpilogueOperatorCommands.REQUEST_ID_OFFSET], errorStatus));
                return;
            }
            enqueue(donePacket(op,
                    zeroRequestIdDone ? (byte) 0 : cmd[EpilogueOperatorCommands.REQUEST_ID_OFFSET],
                    0));
        }

        /** A READY packet; garbage when {@code ok} is false. */
        private byte[] readyPacket(int op, boolean ok) {
            byte[] pkt = new byte[EpilogueOperatorCommands.PKT_SIZE];
            if (!ok) {
                Arrays.fill(pkt, (byte) 0xEE);
                return pkt;
            }
            pkt[0] = EpilogueOperatorCommands.REPLY_MAGIC[0];
            pkt[1] = EpilogueOperatorCommands.REPLY_MAGIC[1];
            pkt[EpilogueOperatorCommands.REPLY_TYPE] = EpilogueOperatorCommands.PKT_READY;
            pkt[EpilogueOperatorCommands.REPLY_OP] = (byte) op;
            pkt[EpilogueOperatorCommands.REPLY_OP_INVERSE] = (byte) ~op;
            return pkt;
        }

        private byte[] donePacket(int op, byte requestId, int status) {
            byte[] pkt = new byte[EpilogueOperatorCommands.PKT_SIZE];
            pkt[0] = EpilogueOperatorCommands.REPLY_MAGIC[0];
            pkt[1] = EpilogueOperatorCommands.REPLY_MAGIC[1];
            pkt[EpilogueOperatorCommands.REPLY_TYPE] = EpilogueOperatorCommands.PKT_DONE;
            pkt[EpilogueOperatorCommands.REPLY_OP] = (byte) op;
            pkt[EpilogueOperatorCommands.REPLY_OP_INVERSE] = (byte) ~op;
            pkt[EpilogueOperatorCommands.REPLY_STATUS] = (byte) status;
            pkt[EpilogueOperatorCommands.REPLY_REQUEST_ID] = requestId;
            return pkt;
        }

        /**
         * Data packets filled with a repeating pattern; the first byte can start with a
         * fake DONE header to exercise the operator.ts ambiguity rule.
         */
        private List<byte[]> dataPacket(int op, byte requestId, byte fill, int length) {
            List<byte[]> packets = new ArrayList<>();
            int first = 1;
            if (fill == (byte) 0xA5) {
                // ROM data beginning like a DONE header (nonzero after the id, so the
                // receiver must not treat it as DONE).
                byte[] pkt = new byte[EpilogueOperatorCommands.PKT_SIZE];
                pkt[0] = EpilogueOperatorCommands.REPLY_MAGIC[0];
                pkt[1] = EpilogueOperatorCommands.REPLY_MAGIC[1];
                pkt[EpilogueOperatorCommands.REPLY_TYPE] = EpilogueOperatorCommands.PKT_DONE;
                pkt[EpilogueOperatorCommands.REPLY_OP] = (byte) op;
                pkt[EpilogueOperatorCommands.REPLY_OP_INVERSE] = (byte) ~op;
                Arrays.fill(pkt, 8, EpilogueOperatorCommands.PKT_SIZE, (byte) 0xA5);
                packets.add(pkt);
                first = 2;
                length -= EpilogueOperatorCommands.PKT_SIZE;
            }
            for (int i = first; i < first + Math.max(0, length)
                    / EpilogueOperatorCommands.PKT_SIZE; i++) {
                byte[] pkt = new byte[EpilogueOperatorCommands.PKT_SIZE];
                Arrays.fill(pkt, (byte) (fill + i));
                packets.add(pkt);
            }
            int remainder = length % EpilogueOperatorCommands.PKT_SIZE;
            if (remainder > 0) {
                byte[] pkt = new byte[EpilogueOperatorCommands.PKT_SIZE];
                Arrays.fill(pkt, 0, remainder, (byte) (fill + 9));
                packets.add(pkt);
            }
            return packets;
        }

        private void enqueue(byte[] packet) {
            for (byte b : packet) pending.add(b);
        }

        private void enqueue(List<byte[]> packets) {
            for (byte[] packet : packets) enqueue(packet);
        }

        private static byte[] buildInfoPacket(int appMajor, int appMinor, int appPatch,
                                              int deviceId) {
            byte[] pkt = new byte[EpilogueOperatorCommands.PKT_SIZE];
            pkt[0] = 'O';
            pkt[1] = 'P';
            pkt[2] = 'S';
            pkt[3] = 'D';
            pkt[EpilogueOperatorCommands.INFO_PROTOCOL] = 1;
            pkt[EpilogueOperatorCommands.INFO_DEVICE_ID] = (byte) deviceId;
            pkt[EpilogueOperatorCommands.INFO_BOARD] = 7;
            pkt[EpilogueOperatorCommands.INFO_APP_VERSION] = (byte) appMajor;
            pkt[EpilogueOperatorCommands.INFO_APP_VERSION + 1] = (byte) appMinor;
            pkt[EpilogueOperatorCommands.INFO_APP_VERSION + 2] = (byte) appPatch;
            pkt[EpilogueOperatorCommands.INFO_SYS_VERSION] = 4;
            pkt[EpilogueOperatorCommands.INFO_SYS_VERSION + 1] = 5;
            pkt[EpilogueOperatorCommands.INFO_SYS_VERSION + 2] = 6;
            long capabilities = 0;
            int[] ops = {EpilogueOperatorCommands.OP_PING, EpilogueOperatorCommands.OP_GET_INFO,
                    EpilogueOperatorCommands.OP_CART_STATUS, EpilogueOperatorCommands.OP_SESSION_BEGIN,
                    EpilogueOperatorCommands.OP_SESSION_END, EpilogueOperatorCommands.OP_ROM_READ,
                    EpilogueOperatorCommands.OP_SAVE_READ, EpilogueOperatorCommands.OP_CAMERA_START,
                    EpilogueOperatorCommands.OP_CAMERA_CAPTURE, EpilogueOperatorCommands.OP_CAMERA_STOP};
            for (int op : ops) capabilities |= 1L << (op - 0xA0);
            EpilogueOperatorCommands.putU32(pkt, EpilogueOperatorCommands.INFO_CAPABILITIES,
                    (int) capabilities);
            byte[] serial = "OP12345".getBytes();
            System.arraycopy(serial, 0, pkt, EpilogueOperatorCommands.INFO_SERIAL, serial.length);
            return pkt;
        }

        private byte[] buildSignaturePacket() {
            byte[] pkt = new byte[EpilogueOperatorCommands.PKT_SIZE];
            pkt[EpilogueOperatorCommands.SIG_TYPE] = 0x20;              // platform GB
            pkt[EpilogueOperatorCommands.SIG_HEADER_VALID] = 1;
            pkt[EpilogueOperatorCommands.SIG_CHECKSUM] = 1;
            pkt[EpilogueOperatorCommands.SIG_ROM_SHIFT] = 15;           // 32 KiB
            pkt[EpilogueOperatorCommands.SIG_SAVE_SHIFT] = 17;
            pkt[EpilogueOperatorCommands.SIG_SAVE_CHIP] = 0x24;         // SRAM_96K
            byte[] title = "CAMERA".getBytes();
            System.arraycopy(title, 0, pkt, EpilogueOperatorCommands.SIG_HEADER, title.length);
            return pkt;
        }

        @Override
        public void purgeHwBuffers(boolean writeBuffers, boolean readBuffers) {
        }

        @Override
        public void setDTR(boolean value) {
        }

        @Override
        public void setRTS(boolean value) {
        }

        @Override
        public void close() {
        }
    }

    private static EpilogueOperatorCommands.DeviceInfo identify(ScriptedOperatorDevice device)
            throws IOException {
        return new EpilogueOperatorCommands(device).identify();
    }

    // ------------------------------------------------------------------- CRC

    @Test
    public void crc32Mpeg2MatchesTheReferenceVector() {
        // Check value of CRC-32/MPEG-2 for "123456789" (standard check value).
        assertEquals(0x0376E6E7, EpilogueOperatorCommands.crc32Mpeg2("123456789".getBytes(), 9)
                & 0xFFFFFFFFL);
    }

    @Test
    public void sealStoresTheCrcAt0x3C() {
        byte[] packet = new byte[EpilogueOperatorCommands.CMD_SIZE];
        Arrays.fill(packet, (byte) 0x5A);
        EpilogueOperatorCommands.seal(packet);
        int expected = EpilogueOperatorCommands.crc32Mpeg2(packet, EpilogueOperatorCommands.CMD_CRC);
        assertEquals(expected, EpilogueOperatorCommands.u32(packet, EpilogueOperatorCommands.CMD_CRC));
    }

    // -------------------------------------------------------------- identify

    @Test
    public void identifyPingsThenReadsInfo() throws IOException {
        ScriptedOperatorDevice device = new ScriptedOperatorDevice();
        EpilogueOperatorCommands.DeviceInfo info = identify(device);

        assertEquals(2, device.written.size());
        byte[] ping = device.written.get(0);
        assertEquals(EpilogueOperatorCommands.OP_PING, ping[0] & 0xFF);
        assertEquals(0x5A, ping[EpilogueOperatorCommands.DATA_OFFSET]);
        assertNotZero(ping[EpilogueOperatorCommands.REQUEST_ID_OFFSET]);

        assertEquals(1, info.protocolVersion);
        assertEquals(0, info.deviceId);
        assertEquals(7, info.boardRevision);
        assertEquals("10.1.2", info.appVersionString());
        assertEquals("OP12345", info.serial);
        assertTrue(info.has(EpilogueOperatorCommands.OP_CAMERA_CAPTURE));
        assertFalse(info.has(EpilogueOperatorCommands.OP_SAVE_WRITE));
    }

    @Test
    public void unexpectedReadyAbortsThenResendsReadOnlyCommands() throws IOException {
        ScriptedOperatorDevice device = new ScriptedOperatorDevice();
        device.failedReadyCommands = 1;
        EpilogueOperatorCommands.DeviceInfo info = identify(device);
        assertEquals("10.1.2", info.appVersionString());
        assertTrue(device.sawAbort);
    }

    @Test
    public void zeroRequestIdWithZeroStatusMeansUnknownCommand() {
        ScriptedOperatorDevice device = new ScriptedOperatorDevice();
        device.zeroRequestIdDone = true;
        try {
            new EpilogueOperatorCommands(device).identify();
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("unknown command"));
            return;
        }
        fail();
    }

    // ----------------------------------------------------- cartridge + camera

    @Test
    public void cartStatusParsesTheGbCameraSignature() throws IOException {
        ScriptedOperatorDevice device = new ScriptedOperatorDevice();
        EpilogueOperatorCommands commands = new EpilogueOperatorCommands(device);
        EpilogueOperatorCommands.CartridgeInfo cart = commands.cartStatus();

        assertEquals(0x20, cart.platform);
        assertEquals(32768, cart.romSize);
        assertEquals(98304, cart.saveSize);
        assertEquals(0x24, cart.saveChipType);
        assertEquals(0x02, cart.saveChip);
        assertTrue(cart.headerValid);
        assertEquals(7, cart.headerBytes.length);
    }

    @Test
    public void cameraCaptureSendsItsBodyAtOffsetZeroAndReturnsTheFrame() throws IOException {
        ScriptedOperatorDevice device = new ScriptedOperatorDevice();
        EpilogueOperatorCommands commands = new EpilogueOperatorCommands(device);
        commands.cameraStart();
        byte[] frame = commands.cameraCapture(0x1234, 0x0B);
        commands.cameraStop();

        byte[] capture = null;
        for (byte[] cmd : device.written) {
            if (cmd.length == EpilogueOperatorCommands.CMD_SIZE
                    && (cmd[0] & 0xFF) == EpilogueOperatorCommands.OP_CAMERA_CAPTURE) {
                capture = cmd;
            }
        }
        assertNotNull(capture);
        assertEquals(0x34, capture[EpilogueOperatorCommands.CAM_EXPOSURE]);
        assertEquals(0x12, capture[EpilogueOperatorCommands.CAM_EXPOSURE + 1]);
        assertEquals(0x0B, capture[EpilogueOperatorCommands.CAM_GAIN]);
        assertEquals(EpilogueOperatorCommands.CAMERA_DEFAULT_EDGE_RATIO,
                capture[EpilogueOperatorCommands.CAM_EDGE_RATIO]);
        // request id present and CRC sealed
        assertNotZero(capture[EpilogueOperatorCommands.REQUEST_ID_OFFSET]);
        int expected = EpilogueOperatorCommands.crc32Mpeg2(capture, EpilogueOperatorCommands.CMD_CRC);
        assertEquals(expected, EpilogueOperatorCommands.u32(capture, EpilogueOperatorCommands.CMD_CRC));

        assertEquals(EpilogueOperatorCommands.CAMERA_FRAME_SIZE, frame.length);
        assertFalse(device.sawAbort);
    }

    @Test
    public void readSaveAssemblesAlignedDataPackets() throws IOException {
        ScriptedOperatorDevice device = new ScriptedOperatorDevice();
        EpilogueOperatorCommands commands = new EpilogueOperatorCommands(device);
        byte[] save = commands.readSave(0x02, 98304, 0, 1024);
        assertEquals(1024, save.length);
        // packets are filled with (0xA6 + packet index) by the scripted device
        assertEquals((byte) (0xA6 + 1), save[0]);
        assertEquals((byte) (0xA6 + 1), save[511]);
        assertEquals((byte) (0xA6 + 2), save[512]);
        byte[] cmd = device.written.get(0);
        assertEquals(EpilogueOperatorCommands.OP_SAVE_READ, cmd[0] & 0xFF);
        assertEquals(0x02, cmd[1]);                       // saveChip
        assertEquals(1024, EpilogueOperatorCommands.u32(cmd, EpilogueOperatorCommands.DATA_OFFSET + 4));
    }

    @Test
    public void romDataThatBeginsLikeDoneIsStreamedThrough() throws IOException {
        ScriptedOperatorDevice device = new ScriptedOperatorDevice();
        EpilogueOperatorCommands commands = new EpilogueOperatorCommands(device);
        byte[] rom = commands.readRom(0x02, 32768, 0, 1024);
        assertEquals(1024, rom.length);
        // the first packet looked like a DONE header but carried 0xA5 payload after id+1
        assertEquals((byte) 0xA5, rom[8]);
    }

    @Test
    public void deviceErrorPacketIsReported() {
        ScriptedOperatorDevice device = new ScriptedOperatorDevice();
        device.errorStatus = EpilogueOperatorCommands.STATUS_NO_CARTRIDGE;
        EpilogueOperatorCommands commands = new EpilogueOperatorCommands(device);
        try {
            commands.cartStatus();
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("no cartridge"));
            return;
        }
        fail();
    }

    @Test
    public void unalignedRangesAreRejected() {
        ScriptedOperatorDevice device = new ScriptedOperatorDevice();
        EpilogueOperatorCommands commands = new EpilogueOperatorCommands(device);
        try {
            commands.readSave(0x02, 98304, 100, 512);
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("multiples of 512"));
            return;
        }
        fail();
    }

    @Test
    public void everyCommandIsSealedWithAValidCrc() throws IOException {
        ScriptedOperatorDevice device = new ScriptedOperatorDevice();
        EpilogueOperatorCommands commands = new EpilogueOperatorCommands(device);
        commands.identify();
        commands.cartStatus();
        commands.readSave(0x02, 98304, 0, 512);
        commands.cameraStart();
        commands.cameraCapture(0x1000, 0);
        commands.cameraStop();
        assertEquals(0, device.crcErrors);
    }

    // -------------------------------------------------------------- protocol

    @Test
    public void usbIdentityMatchesTheSdkIds() {
        EpilogueOperatorProtocol protocol = new EpilogueOperatorProtocol();
        assertEquals("epilogue-operator", protocol.id());
        assertTrue(EpilogueOperatorProtocol.matchesUsbIds(0x16D0, 0x123D));
        assertTrue(EpilogueOperatorProtocol.matchesUsbIds(0x16D0, 0x123E));
        assertTrue(EpilogueOperatorProtocol.matchesUsbIds(0x16D0, 0x134D));
        assertFalse(EpilogueOperatorProtocol.matchesUsbIds(0x16D0, 0x123F));
        assertFalse(EpilogueOperatorProtocol.matchesUsbIds(0x16C0, 0x123D));
        assertTrue(protocol.matchesFirmwareIdentity("GB Operator", null));
        assertFalse(protocol.matchesFirmwareIdentity("GBFlash", null));
        assertEquals(115200, ReaderProtocols.probeBaudRateFor(0x16D0, 0x123D));
        assertEquals("epilogue-operator", ReaderProtocols.resolve(0x16D0, 0x123D, null, null).id());
    }

    @Test
    public void liveCameraRequiresTheSdkFirmwareVersion() {
        EpilogueOperatorProtocol protocol = new EpilogueOperatorProtocol();
        CameraClockProfile profile = CameraClockProfile.EPILOGUE_OPERATOR;
        assertNull(protocol.liveCameraIssue(
                EpilogueOperatorProtocol.encodeFirmwareVersion(10, 1, 0), '\0', 0, profile));
        assertNull(protocol.liveCameraIssue(
                EpilogueOperatorProtocol.encodeFirmwareVersion(11, 0, 3), '\0', 0, profile));
        String issue = protocol.liveCameraIssue(
                EpilogueOperatorProtocol.encodeFirmwareVersion(9, 4, 1), '\0', 0, profile);
        assertNotNull(issue);
        assertTrue(issue, issue.contains("10.1.0"));
        assertEquals("9.4.1", EpilogueOperatorProtocol.decodeFirmwareVersion(
                EpilogueOperatorProtocol.encodeFirmwareVersion(9, 4, 1)));
    }

    private static void assertNotZero(byte value) {
        assertTrue("request id must never be 0", value != 0);
    }
}
