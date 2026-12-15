package com.mraulio.gbcameramanager.gbxcart;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;

/**
 * Wire protocol of the Epilogue GB Operator cartridge reader, transcribed from the
 * official SDK (github.com/epilogue-co/operator-sdk-js v0.3.0, src/protocol.ts and
 * src/operator.ts). Every constant, packet layout and state machine step below comes
 * from that published source (confidence: documented); none of it was probed from
 * physical hardware yet.
 *
 * Transport: USB CDC-ACM serial at 115200 8N1 (the SDK's Web Serial transport talks
 * to the CDC port of the same device). Commands are 64-byte packets sealed with
 * CRC-32/MPEG-2; every command is answered by a 512-byte READY packet, then
 * 512-byte data packets, then a 512-byte DONE packet. Error packets are 64 bytes.
 */
final class EpilogueOperatorCommands {

    // ---- framing (protocol.ts) ----
    static final int CMD_SIZE = 64;
    static final int PKT_SIZE = 512;
    static final int DATA_OFFSET = 0x0A;
    static final int REQUEST_ID_OFFSET = 0x3B;
    static final int CMD_CRC = 0x3C;
    static final int REPLY_TYPE = 0x02;
    static final int REPLY_OP = 0x03;
    static final int REPLY_OP_INVERSE = 0x04;
    static final int REPLY_STATUS = 0x05;
    static final int REPLY_REQUEST_ID = 0x06;
    static final int ERROR_CODE = 0x02;
    static final int PKT_READY = 0x00;
    static final int PKT_DONE = 0x01;
    static final int PKT_PROCEED = 0x02;
    static final byte[] REPLY_MAGIC = {(byte) 0xC0, (byte) 0xDE};
    static final byte[] ERROR_MAGIC = {0x55, (byte) 0xAA};
    static final byte[] UNSTABLE_MAGIC = {0x55, (byte) 0xDE, (byte) 0xC0, (byte) 0xDE,
            (byte) 0xDB, (byte) 0xA1, 0x1A, (byte) 0xD5};
    static final byte[] ABORT_MAGIC = "EPIABORT".getBytes();

    // ---- operations (protocol.ts Op) ----
    static final int OP_PING = 0xA0;
    static final int OP_GET_INFO = 0xA1;
    static final int OP_CART_STATUS = 0xA2;
    static final int OP_SESSION_BEGIN = 0xA4;
    static final int OP_SESSION_END = 0xA5;
    static final int OP_ROM_READ = 0xA8;
    static final int OP_SAVE_READ = 0xB1;
    static final int OP_SAVE_WRITE = 0xB2;
    static final int OP_CAMERA_START = 0xBA;
    static final int OP_CAMERA_CAPTURE = 0xBB;
    static final int OP_CAMERA_STOP = 0xBC;

    // ---- status codes (protocol.ts Status) ----
    static final int STATUS_OK = 0x00;
    static final int STATUS_UNKNOWN_COMMAND = 0x01;
    static final int STATUS_UNSUPPORTED = 0x02;
    static final int STATUS_BAD_ARGUMENT = 0x03;
    static final int STATUS_NO_CARTRIDGE = 0x04;
    static final int STATUS_CART_UNSTABLE = 0x05;
    static final int STATUS_ABORTED = 0x06;
    static final int STATUS_TIMEOUT = 0x07;
    static final int STATUS_NOT_PERMITTED = 0x09;
    static final int STATUS_NO_SESSION = 0x0B;
    static final int STATUS_CART_ERROR = 0x0C;

    // ---- GET_INFO field offsets (protocol.ts INFO_*) ----
    static final int INFO_PROTOCOL = 0x04;
    static final int INFO_DEVICE_ID = 0x06;
    static final int INFO_BOARD = 0x07;
    static final int INFO_APP_VERSION = 0x08;
    static final int INFO_SYS_VERSION = 0x0B;
    static final int INFO_CAPABILITIES = 0x0E;
    static final int INFO_SERIAL = 0x12;
    private static final int INFO_IDLE_TIMEOUT = 0x22;
    private static final int INFO_SIZE = 0x24;

    // ---- CART_STATUS signature offsets (protocol.ts SIG_*) ----
    static final int SIG_TYPE = 0x02;
    static final int SIG_HEADER_VALID = 0x03;
    static final int SIG_CHECKSUM = 0x04;
    static final int SIG_ROM_SHIFT = 0x05;
    static final int SIG_SAVE_SHIFT = 0x06;
    static final int SIG_SAVE_CHIP = 0x07;
    static final int SIG_REVISION = 0x08;
    static final int SIG_REGION = 0x09;
    static final int SIG_HEADER = 0x0D;
    static final int SIG_HEADER_END = 0x14;
    static final int SAVE_CHIP_SRAM_96K = 0x24;
    static final int SAVE_SIZE_SRAM_96K = 98304;
    static final int PLATFORM_MASK = 0xF0;
    static final int FLAGS_MASK = 0x0F;
    static final int FLAG_FLASHCART = 0x0B;
    static final int FLAG_COUNTERFEIT = 0x04;
    static final int PLATFORM_EMPTY = 0x00;
    static final int PLATFORM_GB = 0x20;
    static final int PLATFORM_GBA = 0x30;

    // ---- CAMERA_CAPTURE body offsets (protocol.ts CAM_*) ----
    static final int CAM_EXPOSURE = 1;
    static final int CAM_GAIN = 3;
    static final int CAM_VERTICAL_EDGE = 4;
    static final int CAM_EDGE_OPERATION = 5;
    static final int CAM_EDGE_RATIO = 6;
    static final int CAM_INVERT = 7;
    static final int CAM_VREF = 8;
    static final int CAM_ZERO_CALIBRATION = 9;
    static final int CAM_OUTPUT_REF = 10;
    static final int CAM_MATRIX = 11;
    static final int CAMERA_MATRIX_SLOPE = 0x12;
    static final int CAMERA_MATRIX_OFFSET = 0x82;
    static final int CAMERA_FRAME_SIZE = 3584;
    static final int CAMERA_DEFAULT_EXPOSURE = 0x1000;
    static final int CAMERA_DEFAULT_EDGE_RATIO = 0x40;
    static final int CAMERA_DEFAULT_VREF = 0x03;

    /** Multiple of ALIGN required for ROM/SAVE read ranges (protocol.ts ALIGN). */
    static final int ALIGN = 512;

    // ---- timeouts, mirroring operator.ts ----
    private static final int READY_TIMEOUT_MS = 3000;
    private static final int DEFAULT_TIMEOUT_MS = 5000;
    private static final int CAMERA_CAPTURE_TIMEOUT_MS = 15000;
    private static final int DONE_WRITE_TIMEOUT_MS = 120000;

    private final SerialLink port;
    private int requestId = 0;

    /** Decoded GET_INFO payload (operator.ts DeviceInfo). */
    static final class DeviceInfo {
        final int protocolVersion;
        final int deviceId;
        final int boardRevision;
        final int[] appVersion = new int[3];
        final int[] sysVersion = new int[3];
        final long capabilities;
        final String serial;

        DeviceInfo(byte[] data) throws IOException {
            if (data.length < INFO_SIZE
                    || data[0] != 'O' || data[1] != 'P' || data[2] != 'S' || data[3] != 'D') {
                throw new IOException("GET_INFO: firmware without the Operator SDK");
            }
            protocolVersion = (data[INFO_PROTOCOL] & 0xFF) | ((data[INFO_PROTOCOL + 1] & 0xFF) << 8);
            deviceId = data[INFO_DEVICE_ID] & 0xFF;
            boardRevision = data[INFO_BOARD] & 0xFF;
            for (int i = 0; i < 3; i++) {
                appVersion[i] = data[INFO_APP_VERSION + i] & 0xFF;
                sysVersion[i] = data[INFO_SYS_VERSION + i] & 0xFF;
            }
            capabilities = u32(data, INFO_CAPABILITIES);
            byte[] serialBytes = Arrays.copyOfRange(data, INFO_SERIAL, INFO_IDLE_TIMEOUT);
            int end = 0;
            while (end < serialBytes.length && serialBytes[end] != 0) end++;
            serial = new String(serialBytes, 0, end);
        }

        /** operator.ts DeviceInfo.has: capability bit for an Op in the 0xA0..0xBF range. */
        boolean has(int op) {
            return op >= 0xA0 && op <= 0xBF && ((capabilities >>> (op - 0xA0)) & 1) == 1;
        }

        String appVersionString() {
            return appVersion[0] + "." + appVersion[1] + "." + appVersion[2];
        }
    }

    /** Decoded CART_STATUS signature (operator.ts Cartridge, parseSignature). */
    static final class CartridgeInfo {
        final int typeByte;
        final int platform;
        final boolean flashcart;
        final boolean counterfeit;
        final boolean headerValid;
        final boolean checksumValid;
        final int romSize;
        final int saveSize;
        final int saveChipType;
        final int saveChip;
        final byte[] headerBytes;

        CartridgeInfo(byte[] raw) throws IOException {
            if (raw.length < PKT_SIZE) {
                throw new IOException("CART_STATUS: no signature");
            }
            typeByte = raw[SIG_TYPE] & 0xFF;
            platform = typeByte & PLATFORM_MASK;
            int flags = typeByte & FLAGS_MASK;
            flashcart = (flags & FLAG_FLASHCART) != 0;
            counterfeit = (flags & FLAG_COUNTERFEIT) != 0;
            headerValid = raw[SIG_HEADER_VALID] != 0;
            checksumValid = raw[SIG_CHECKSUM] != 0;
            int romShift = raw[SIG_ROM_SHIFT] & 0xFF;
            int pow2 = romShift != 0 && romShift < 32 ? (1 << romShift) : 0;
            saveChipType = raw[SIG_SAVE_CHIP] & 0xFF;
            int saveShift = raw[SIG_SAVE_SHIFT] & 0xFF;
            int saveShiftSize = saveShift != 0 && saveShift < 32 ? (1 << saveShift) : 0;
            saveSize = saveChipType == SAVE_CHIP_SRAM_96K ? SAVE_SIZE_SRAM_96K : saveShiftSize;
            saveChip = protocolSaveChip(saveChipType);
            romSize = pow2;
            headerBytes = Arrays.copyOfRange(raw, SIG_HEADER, SIG_HEADER_END);
        }

        /** operator.ts protocolSaveChip mapping from the signature chip type. */
        private static int protocolSaveChip(int chipType) {
            switch (chipType) {
                case 0x40: return 0x40;
                case 0x41: return 0x02;
                case 0x42: return 0x01;
                case 0x43: return 0x03;
                default:
            }
            switch (chipType & PLATFORM_MASK) {
                case 0x10: return 0x01;
                case 0x20: return 0x02;
                case 0x30: return 0x03;
                default: return 0;
            }
        }
    }

    EpilogueOperatorCommands(SerialLink port) {
        this.port = port;
    }

    /** PING (challenge 0x5A, expected ~challenge) followed by GET_INFO (operator.ts identify). */
    DeviceInfo identify() throws IOException {
        byte[] pong = transact(OP_PING, command(OP_PING, new byte[]{0x5A}), 1, DEFAULT_TIMEOUT_MS, true);
        if (pong.length < 1 || pong[0] != (byte) ~0x5A) {
            throw new IOException("PING: wrong reply from the GB Operator");
        }
        byte[] info = transact(OP_GET_INFO, command(OP_GET_INFO, null), PKT_SIZE, DEFAULT_TIMEOUT_MS, true);
        return new DeviceInfo(info);
    }

    CartridgeInfo cartStatus() throws IOException {
        byte[] raw = transact(OP_CART_STATUS, command(OP_CART_STATUS, null), PKT_SIZE,
                DEFAULT_TIMEOUT_MS, true);
        return new CartridgeInfo(raw);
    }

    void sessionBegin() throws IOException {
        transact(OP_SESSION_BEGIN, command(OP_SESSION_BEGIN, null), 0, DEFAULT_TIMEOUT_MS, false);
    }

    void sessionEnd() throws IOException {
        transact(OP_SESSION_END, command(OP_SESSION_END, null), 0, DEFAULT_TIMEOUT_MS, false);
    }

    /**
     * SAVE_READ of the full save chip (operator.ts readSave). offset/length must be
     * multiples of {@link #ALIGN}; the device streams the range after the command.
     */
    byte[] readSave(int saveChip, int saveSize, int offset, int length) throws IOException {
        return rangeStream(OP_SAVE_READ, saveChip, saveSize, 0, offset, length);
    }

    /** ROM_READ of an aligned range (operator.ts readRom). */
    byte[] readRom(int saveChip, int romSize, int offset, int length) throws IOException {
        return rangeStream(OP_ROM_READ, saveChip, romSize, romSize, offset, length);
    }

    private byte[] rangeStream(int op, int saveChip, int saveSize, int romSize,
                               int offset, int length) throws IOException {
        if (length <= 0 || offset < 0 || offset % ALIGN != 0 || length % ALIGN != 0) {
            throw new IOException("Operator read: offset and length must be positive multiples of " + ALIGN);
        }
        byte[] args = new byte[8];
        putU32(args, 0, offset);
        putU32(args, 4, length);
        byte[] cmd = command(op, args);
        // command() already sealed; the cart-specific fields below are part of the
        // CRC-protected area, so re-seal after setting them (CMD_ROM_SIZE/CMD_SAVE_SIZE
        // and saveChip live at offsets 1..9, before the range args at DATA_OFFSET).
        cmd[1] = (byte) saveChip;
        putU32(cmd, 2, romSize);
        putU32(cmd, 6, saveSize);
        seal(cmd);
        byte[] data = transact(op, cmd, length, DONE_WRITE_TIMEOUT_MS, true);
        if (data.length < length) {
            throw new IOException("Operator read: short stream (" + data.length + " of " + length + " bytes)");
        }
        return data;
    }

    /** CAMERA_START (operator.ts cameraStart): powers the cartridge camera up. */
    void cameraStart() throws IOException {
        transact(OP_CAMERA_START, command(OP_CAMERA_START, null), 0, DEFAULT_TIMEOUT_MS, false);
    }

    /**
     * CAMERA_CAPTURE (operator.ts cameraCapture): captures one 3584-byte 2bpp frame,
     * tile-packed exactly like the app's live camera frame format.
     * exposure/gain are raw sensor register values; the remaining camera parameters
     * use the SDK defaults (documented) because the app settings do not map 1:1.
     */
    byte[] cameraCapture(int exposureRegister, int gain) throws IOException {
        byte[] body = new byte[60];
        body[CAM_EXPOSURE] = (byte) (exposureRegister & 0xFF);
        body[CAM_EXPOSURE + 1] = (byte) ((exposureRegister >> 8) & 0xFF);
        body[CAM_GAIN] = (byte) gain;
        body[CAM_VERTICAL_EDGE] = 0;            // SDK default: false
        body[CAM_EDGE_OPERATION] = 0;           // SDK default
        body[CAM_EDGE_RATIO] = CAMERA_DEFAULT_EDGE_RATIO;
        body[CAM_INVERT] = 0;                   // SDK default: false
        body[CAM_VREF] = CAMERA_DEFAULT_VREF;
        body[CAM_ZERO_CALIBRATION] = 1;         // SDK default: true
        body[CAM_OUTPUT_REF] = 0;               // SDK default
        byte[] matrix = defaultCameraMatrix(CAMERA_MATRIX_SLOPE, CAMERA_MATRIX_OFFSET);
        System.arraycopy(matrix, 0, body, CAM_MATRIX, matrix.length);
        // CAMERA_CAPTURE sends its body at packet offset 0 with op overwriting byte 0
        // (operator.ts transact raw-body path), not at DATA_OFFSET like buildCommand data.
        byte[] cmd = new byte[CMD_SIZE];
        System.arraycopy(body, 0, cmd, 0, body.length);
        cmd[0] = (byte) OP_CAMERA_CAPTURE;
        cmd[REQUEST_ID_OFFSET] = nextRequestId();
        seal(cmd);
        byte[] frame = transact(OP_CAMERA_CAPTURE, cmd, CAMERA_FRAME_SIZE,
                CAMERA_CAPTURE_TIMEOUT_MS, false);
        if (frame.length < CAMERA_FRAME_SIZE) {
            throw new IOException("CAMERA_CAPTURE: short frame (" + frame.length + " bytes)");
        }
        return frame;
    }

    /** CAMERA_STOP (operator.ts cameraStop): powers the cartridge camera down. */
    void cameraStop() throws IOException {
        transact(OP_CAMERA_STOP, command(OP_CAMERA_STOP, null), 0, DEFAULT_TIMEOUT_MS, false);
    }

    /** operator.ts abort: EPIABORT at 0..7 and its complement at 8..15. */
    void abort() throws IOException {
        byte[] cmd = new byte[CMD_SIZE];
        for (int i = 0; i < ABORT_MAGIC.length; i++) {
            cmd[i] = ABORT_MAGIC[i];
            cmd[8 + i] = (byte) (ABORT_MAGIC[i] ^ 0xFF);
        }
        port.write(cmd, DEFAULT_TIMEOUT_MS);
    }

    // ---- transaction state machine (operator.ts transact) ----

    private byte[] command(int op, byte[] data) throws IOException {
        byte[] cmd = new byte[CMD_SIZE];
        cmd[0] = (byte) op;
        if (data != null) {
            System.arraycopy(data, 0, cmd, DATA_OFFSET,
                    Math.min(data.length, REQUEST_ID_OFFSET - DATA_OFFSET));
        }
        cmd[REQUEST_ID_OFFSET] = nextRequestId();
        seal(cmd);
        return cmd;
    }

    private byte nextRequestId() {
        // never 0: firmware without the SDK answers with id 0 (operator.ts)
        requestId = (requestId % 255) + 1;
        return (byte) requestId;
    }

    private byte[] transact(int op, byte[] cmd, int expect, int timeoutMs, boolean readOnly)
            throws IOException {
        drainStaleInput();
        port.write(cmd, DEFAULT_TIMEOUT_MS);

        byte[] ready = readExact(PKT_SIZE, READY_TIMEOUT_MS);
        if (!isReadyDone(ready, PKT_READY, op)) {
            // unexpected packet: abort whatever transfer is still running, then only
            // repeat the command when it is provably read-only (operator.ts)
            abort();
            drainStaleInput();
            if (readOnly) {
                port.write(cmd, DEFAULT_TIMEOUT_MS);
                ready = readExact(PKT_SIZE, READY_TIMEOUT_MS);
                if (!isReadyDone(ready, PKT_READY, op)) {
                    throw new IOException(op(op) + ": expected READY after re-send");
                }
            } else {
                throw new IOException(op(op) + ": expected READY; the command was not re-sent "
                        + "(verify the device state before retrying)");
            }
        }

        byte[] out = new byte[expect];
        int got = 0;
        int deviceError = 0;
        byte[] done = null;
        while (done == null && got < expect) {
            byte[] pkt = readExact(PKT_SIZE, timeoutMs);
            if (isDone(pkt, op)) {
                done = pkt;
                break;
            }
            if (isUnstable(pkt)) continue;
            int n = Math.min(expect - got, PKT_SIZE);
            System.arraycopy(pkt, 0, out, got, n);
            got += n;
        }
        if (done == null) {
            // error packets are 64 bytes, not 512: read that much first (operator.ts)
            while (done == null) {
                byte[] head = readExact(CMD_SIZE, timeoutMs);
                if (head[0] == ERROR_MAGIC[0] && head[1] == ERROR_MAGIC[1]) {
                    deviceError = head[ERROR_CODE] & 0xFF;
                    continue;
                }
                byte[] rest = readExact(PKT_SIZE - CMD_SIZE, DEFAULT_TIMEOUT_MS);
                byte[] pkt = new byte[PKT_SIZE];
                System.arraycopy(head, 0, pkt, 0, CMD_SIZE);
                System.arraycopy(rest, 0, pkt, CMD_SIZE, PKT_SIZE - CMD_SIZE);
                if (isReadyDone(pkt, PKT_DONE, op)) {
                    done = pkt;
                }
            }
        }

        int status = done[REPLY_STATUS] & 0xFF;
        if ((done[REPLY_REQUEST_ID] & 0xFF) != (requestId & 0xFF)) {
            if (status == STATUS_OK && (done[REPLY_REQUEST_ID] & 0xFF) == 0) {
                status = STATUS_UNKNOWN_COMMAND;
            } else if (status != STATUS_UNKNOWN_COMMAND) {
                throw new IOException(op(op) + ": request id mismatch");
            }
        }
        if (status != STATUS_OK) {
            throw new IOException(op(op) + ": " + statusText(status));
        }
        if (deviceError != 0) {
            throw new IOException(op(op) + ": device error 0x"
                    + String.format(Locale.ROOT, "%02X", deviceError));
        }
        return out;
    }

    /** Discards buffered input until the line has been quiet (operator.ts drain). */
    private void drainStaleInput() throws IOException {
        try {
            port.purgeHwBuffers(false, true);
        } catch (Exception ignored) {
            // drivers without purge support (app-wide convention)
        }
        byte[] scratch = new byte[PKT_SIZE];
        int quietCycles = 0;
        // Hard deadline: a device streaming continuously (or a port stuck
        // echoing) would otherwise reset quietCycles forever and hang here
        long deadline = System.currentTimeMillis() + 2000;
        while (quietCycles < 2) {
            int n = port.read(scratch, 50);
            if (n <= 0) {
                quietCycles++;
            } else {
                quietCycles = 0;
            }
            if (System.currentTimeMillis() >= deadline) {
                break; // proceed with the drain best-effort
            }
        }
    }

    private byte[] readExact(int length, int timeoutMs) throws IOException {
        byte[] out = new byte[length];
        int got = 0;
        // System.currentTimeMillis like GBxCartCommands.readExact: this class must stay
        // unit-testable on the JVM (no android.os dependency).
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (got < length) {
            int remainingMs = Math.max(1, (int) (deadline - System.currentTimeMillis()));
            byte[] buffer = new byte[Math.min(length - got, 4096)];
            int n = port.read(buffer, remainingMs);
            if (n > 0) {
                System.arraycopy(buffer, 0, out, got, Math.min(n, length - got));
                got += Math.min(n, length - got);
                deadline = System.currentTimeMillis() + timeoutMs;
            }
            if (got < length && System.currentTimeMillis() >= deadline) {
                throw new IOException("Operator: no answer from the device (got " + got
                        + " of " + length + " bytes)");
            }
        }
        return out;
    }

    static boolean isReadyDone(byte[] pkt, int type, int op) {
        return pkt[0] == REPLY_MAGIC[0] && pkt[1] == REPLY_MAGIC[1]
                && (pkt[REPLY_TYPE] & 0xFF) == type
                && (pkt[REPLY_OP] & 0xFF) == op
                && (pkt[REPLY_OP_INVERSE] & 0xFF) == (~op & 0xFF);
    }

    /**
     * ROM data can begin like a DONE header; a real DONE packet is all zero after the
     * request id (operator.ts isDone).
     */
    static boolean isDone(byte[] pkt, int op) {
        if (!isReadyDone(pkt, PKT_DONE, op)) return false;
        for (int i = REPLY_REQUEST_ID + 1; i < pkt.length; i++) {
            if (pkt[i] != 0) return false;
        }
        return true;
    }

    static boolean isUnstable(byte[] pkt) {
        for (int i = 0; i < UNSTABLE_MAGIC.length; i++) {
            if (pkt[i] != UNSTABLE_MAGIC[i]) return false;
        }
        for (int i = UNSTABLE_MAGIC.length; i < pkt.length; i++) {
            if (pkt[i] != 0) return false;
        }
        return true;
    }

    static String statusText(int status) {
        switch (status) {
            case STATUS_OK: return "ok";
            case STATUS_UNKNOWN_COMMAND: return "unknown command (firmware without this SDK command)";
            case STATUS_UNSUPPORTED: return "not supported by this cartridge or device";
            case STATUS_BAD_ARGUMENT: return "bad argument";
            case STATUS_NO_CARTRIDGE: return "no cartridge";
            case STATUS_CART_UNSTABLE: return "cartridge connection unstable";
            case STATUS_ABORTED: return "aborted";
            case STATUS_TIMEOUT: return "device timed out waiting for data";
            case STATUS_NOT_PERMITTED: return "not permitted on this cartridge";
            case STATUS_NO_SESSION: return "no session open";
            case STATUS_CART_ERROR: return "the cartridge did not complete the operation";
            default: return String.format(Locale.ROOT, "status 0x%02X", status);
        }
    }

    private static String op(int op) {
        return String.format(Locale.ROOT, "op 0x%02X", op);
    }

    /** CRC-32/MPEG-2 seal over the first CMD_CRC bytes (protocol.ts seal/crc32Mpeg2). */
    static void seal(byte[] packet) {
        putU32(packet, CMD_CRC, crc32Mpeg2(packet, CMD_CRC));
    }

    static int crc32Mpeg2(byte[] data, int length) {
        int crc = 0xFFFFFFFF;
        for (int i = 0; i < length; i++) {
            crc ^= (data[i] & 0xFF) << 24;
            for (int b = 0; b < 8; b++) {
                crc = (crc & 0x80000000) != 0 ? (crc << 1) ^ 0x04C11DB7 : crc << 1;
            }
        }
        return crc;
    }

    static void putU32(byte[] data, int offset, int value) {
        data[offset] = (byte) (value & 0xFF);
        data[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        data[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        data[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }

    static int u32(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }

    /**
     * operator.ts cameraMatrix: 48-byte contrast matrix from a quantiser slope/offset,
     * laid out along the GB Camera palette matrix diagonals.
     */
    static byte[] defaultCameraMatrix(int slope, int offset) {
        int[] layout = {0, 30, 24, 6, 15, 45, 39, 21, 12, 42, 36, 18, 3, 33, 27, 9};
        int[] q = new int[4];
        for (int i = 0; i < 4; i++) {
            q[i] = Math.min(offset + i * slope, 255);
        }
        byte[] matrix = new byte[48];
        for (int comp = 0; comp < 3; comp++) {
            int acc = q[comp] << 4;
            int inc = q[comp + 1] - q[comp];
            for (int px = 0; px < 16; px++) {
                matrix[comp + layout[px]] = (byte) ((acc >> 4) & 0xFF);
                acc = (acc + inc) & 0xFFFF;
            }
        }
        return matrix;
    }
}
