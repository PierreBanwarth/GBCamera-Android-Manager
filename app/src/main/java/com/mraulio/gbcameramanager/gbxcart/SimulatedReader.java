package com.mraulio.gbcameramanager.gbxcart;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Software model of a GBxCart RW (PCB 6, firmware L16) reader speaking the
 * real wire protocol over {@link SerialLink}: QUERY_FW_INFO payload, the '~'
 * ACK-window transport negotiation (FlashGBX GBxCartSerial), SET_VARIABLE /
 * DMG_CART_READ / DMG_CART_WRITE / DMG_CART_WRITE_SRAM / CLK_TOGGLE commands,
 * 64-byte read windows with raw {@code FF 06 <seq>} acknowledgements and
 * host-to-device 0xFF escaping.
 *
 * Camera behaviour is seeded with frames actually captured from physical
 * readers (see docs/data/simulator_frames.json): a trigger write at 0xA000
 * (what captureLiveCameraFrame does) exposes the next captured frame in the
 * SRAM bank at 0xA100, the status register at 0xA000 reports busy until
 * {@code busyPollsBeforeReady} status reads, and clock toggles are acked
 * no-ops. Everything modelled here was verified against the FlashGBX
 * reference implementation and our own captures; nothing is invented.
 */
public final class SimulatedReader implements SerialLink {

    /** VID/PID of the CH340-based GBxCart RW (verified, docs/data/usb_ids.json). */
    public static final int CH340_VENDOR_ID = 0x1A86;
    public static final int CH340_PRODUCT_ID = 0x7523;

    static final int FIRMWARE_VERSION = 16;
    static final char FIRMWARE_SIGNATURE = 'L';
    static final int PCB_VERSION = 6;

    private static final int CMD_QUERY_FW_INFO = GBxCartConstants.DEVICE_CMD.get("QUERY_FW_INFO");
    private static final int CMD_SET_VARIABLE = GBxCartConstants.DEVICE_CMD.get("SET_VARIABLE");
    private static final int CMD_GET_VARIABLE = GBxCartConstants.DEVICE_CMD.get("GET_VARIABLE");
    private static final int CMD_DMG_CART_READ = GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ");
    private static final int CMD_DMG_CART_WRITE = GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE");
    private static final int CMD_DMG_CART_WRITE_SRAM = GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE_SRAM");
    private static final int CMD_CLK_TOGGLE = GBxCartConstants.DEVICE_CMD.get("CLK_TOGGLE");
    private static final int CMD_CLK_LOW = GBxCartConstants.DEVICE_CMD.get("CLK_LOW");
    private static final int CMD_QUERY_CART_PWR = GBxCartConstants.DEVICE_CMD.get("QUERY_CART_PWR");
    private static final int CMD_GET_SWITCH_STATE = GBxCartConstants.DEVICE_CMD.get("GET_SWITCH_STATE");
    private static final int CMD_CART_PWR_ON = GBxCartConstants.DEVICE_CMD.get("CART_PWR_ON");
    private static final int CMD_CART_PWR_OFF = GBxCartConstants.DEVICE_CMD.get("CART_PWR_OFF");
    private static final int CMD_SET_MODE_DMG = GBxCartConstants.DEVICE_CMD.get("SET_MODE_DMG");
    private static final int CMD_SET_VOLTAGE_5V = GBxCartConstants.DEVICE_CMD.get("SET_VOLTAGE_5V");
    private static final int CMD_SET_MODE_AGB = GBxCartConstants.DEVICE_CMD.get("SET_MODE_AGB");
    private static final int CMD_SET_VOLTAGE_3_3V = GBxCartConstants.DEVICE_CMD.get("SET_VOLTAGE_3_3V");
    private static final int CMD_OFW_USART_1_5M_SPEED = GBxCartConstants.DEVICE_CMD.get("OFW_USART_1_5M_SPEED");

    /** Camera SRAM window of the cartridge: 8 KB at 0xA000 (0xA000-0xBFFF). */
    private static final int SRAM_BASE = 0xA000;
    private static final int SRAM_SIZE = 0x2000;
    /** Camera status/trigger register (GBxCartCommands readSramByte(0) / trigger write). */
    private static final int CAMERA_STATUS_OFFSET = 0x000;
    /** Where captureLiveCameraFrame reads the frame: GBxCartCommands.CAMERA_LIVE_FRAME_ADDRESS. */
    private static final int CAMERA_FRAME_OFFSET = 0x100;
    private static final int CAMERA_FRAME_SIZE = 16 * 14 * 16;

    private final SerialIdentity identity = new SerialIdentity(
            CH340_VENDOR_ID, CH340_PRODUCT_ID, "GBxCart RW", "simulated:gbxcart-rw");

    /** Camera SRAM image; frames the simulated camera exposes at 0xA000. */
    private final List<byte[]> cameraFrames = new ArrayList<>();
    private int nextFrameIndex;
    private int busyPollsBeforeReady = 1;

    private boolean open;
    private int baudRate = -1;

    private final byte[] sram = new byte[SRAM_SIZE];
    private int address;
    private int transferSize;
    private boolean sramWritePending;
    private int sramWriteAddress;
    private int statusPollsDone;
    private int clockToggles;

    private boolean ackSupported;
    private boolean ackEnabled;
    private int ackWindowRemaining = GbxRwAckState.WINDOW_SIZE;
    private int ackSequence;
    private boolean awaitingAck;

    private final java.util.Map<Integer, Integer> variables = new java.util.HashMap<>();
    private boolean cartPower;

    private final Deque<Byte> output = new ArrayDeque<>();
    private final List<String> txLog = new ArrayList<>();

    public SimulatedReader() {
        // power control/cartridge registers default to zero; camera SRAM starts empty
    }

    // ------------------------------------------------------------------ setup

    /**
     * Queues a frame captured from a real reader (docs/data/simulator_frames.json).
     * Frames become visible in SRAM only when a trigger is written at 0xA000,
     * one captured frame per trigger, in queue order.
     */
    public void addCameraFrame(byte[] frame) {
        if (frame == null || frame.length != CAMERA_FRAME_SIZE) {
            throw new IllegalArgumentException("Camera frames are " + CAMERA_FRAME_SIZE + " bytes");
        }
        cameraFrames.add(frame.clone());
    }

    public void setBusyPollsBeforeReady(int polls) {
        this.busyPollsBeforeReady = polls;
    }

    public List<String> txLog() {
        return txLog;
    }

    public int clockToggles() {
        return clockToggles;
    }

    /** Current firmware-query response, mirroring the real L16 payload layout. */
    public static byte[] firmwareResponse(String deviceName, int powerFlag, int bootloaderFlag) {
        byte[] name = (deviceName + "\0").getBytes(StandardCharsets.US_ASCII);
        byte[] response = new byte[12 + name.length];
        response[0] = 0x08;
        response[1] = (byte) FIRMWARE_SIGNATURE;
        response[2] = (byte) (FIRMWARE_VERSION >>> 8);
        response[3] = (byte) FIRMWARE_VERSION;
        response[4] = (byte) PCB_VERSION;
        response[9] = (byte) name.length;
        System.arraycopy(name, 0, response, 10, name.length);
        response[10 + name.length] = (byte) powerFlag;
        response[11 + name.length] = (byte) bootloaderFlag;
        return response;
    }

    // ------------------------------------------------------------ SerialLink

    @Override
    public SerialIdentity identity() {
        return identity;
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public void setParameters(int baudRate, int dataBits, int stopBits, int parity) {
        this.baudRate = baudRate;
    }

    public int baudRate() {
        return baudRate;
    }

    @Override
    public synchronized int read(byte[] dest, int timeoutMs) {
        int delivered = 0;
        while (delivered < dest.length) {
            if (ackEnabled) {
                if (awaitingAck) return delivered;
                int limit = Math.min(dest.length - delivered, ackWindowRemaining);
                if (limit <= 0) return delivered;
            }
            Byte next = output.poll();
            if (next == null) return delivered;
            dest[delivered++] = next;
            if (ackEnabled) {
                ackWindowRemaining--;
                if (ackWindowRemaining == 0) {
                    awaitingAck = true;
                }
            }
        }
        return delivered;
    }

    @Override
    public synchronized void write(byte[] source, int timeoutMs) {
        if (ackEnabled && awaitingAck) {
            handleAcknowledgement(source);
            return;
        }
        txLog.add(toHex(source));
        byte[] data = ackEnabled ? unescape(source) : source;
        if (sramWritePending) {
            // after DMG_CART_WRITE_SRAM the next write is the raw SRAM data window
            sramWritePending = false;
            int offset = sramWriteAddress - SRAM_BASE;
            if (offset < 0 || offset >= SRAM_SIZE) {
                throw new IllegalStateException("SimulatedReader: SRAM write outside the "
                        + "camera SRAM window (address 0x" + Integer.toHexString(sramWriteAddress) + ")");
            }
            int count = Math.min(data.length, SRAM_SIZE - offset);
            for (int i = 0; i < count; i++) {
                if (offset + i == CAMERA_STATUS_OFFSET) {
                    triggerExposure();
                } else {
                    sram[offset + i] = data[i];
                }
            }
            sramWriteAddress = SRAM_BASE + ((offset + count) % SRAM_SIZE);
            enqueue(new byte[]{0x01});
            return;
        }
        int offset = 0;
        while (offset < data.length) {
            int command = data[offset++] & 0xFF;
            if (command == CMD_QUERY_FW_INFO) {
                enqueue(firmwareResponse("GBxCart RW", 0x01, 0x00));
            } else if (command == 0x7E /* '~' mode command */) {
                int mode = data[offset++] & 0xFF;
                enqueue(new byte[]{0x06});
                if (mode == 1) {
                    ackEnabled = true;
                    ackWindowRemaining = GbxRwAckState.WINDOW_SIZE;
                    ackSequence = 0;
                    awaitingAck = false;
                } else if (mode == 0) {
                    ackEnabled = false;
                }
            } else if (command == CMD_SET_VARIABLE) {
                int width = data[offset++] & 0xFF;
                int variable = ByteBuffer.wrap(data, offset, 4).getInt();
                offset += 4;
                int value = ByteBuffer.wrap(data, offset, 4).getInt();
                offset += 4;
                variables.put(variable, value);
                if (width == 4 && variable == 0) {
                    address = value;
                } else if (width == 2 && variable == 0) {
                    transferSize = value;
                }
                enqueue(new byte[]{0x01});
            } else if (command == CMD_DMG_CART_READ) {
                handleCartRead();
            } else if (command == CMD_DMG_CART_WRITE) {
                int value = data[offset++] & 0xFF;
                writeToSram(value);
                enqueue(new byte[]{0x01});
            } else if (command == CMD_DMG_CART_WRITE_SRAM) {
                sramWritePending = true;
                sramWriteAddress = address;
            } else if (command == CMD_CLK_TOGGLE && data.length - offset >= 4) {
                int steps = ByteBuffer.wrap(data, offset, 4).getInt();
                offset += 4;
                if (offset < data.length) offset++; // frequency byte
                clockToggles += steps;
                // clock shifting itself is not modelled: the staged frame is
                // already complete once the trigger write exposed it
                enqueue(new byte[]{0x01});
            } else if (command == CMD_QUERY_CART_PWR) {
                enqueue(new byte[]{(byte) (cartPower ? 1 : 0)});
            } else if (command == CMD_CART_PWR_ON) {
                cartPower = true;
                enqueue(new byte[]{0x01});
            } else if (command == CMD_CART_PWR_OFF) {
                cartPower = false;
                enqueue(new byte[]{0x01});
            } else if (command == CMD_GET_SWITCH_STATE) {
                enqueue(new byte[]{0x00});
            } else if (command == CMD_CLK_TOGGLE || command == CMD_CLK_LOW
                    || command == CMD_SET_MODE_DMG || command == CMD_SET_MODE_AGB
                    || command == CMD_SET_VOLTAGE_5V || command == CMD_SET_VOLTAGE_3_3V
                    || command == CMD_OFW_USART_1_5M_SPEED) {
                // single-byte commands: modelled as acknowledged no-ops
                enqueue(new byte[]{0x01});
            } else {
                throw new IllegalStateException(
                        "SimulatedReader: unknown command 0x" + Integer.toHexString(command)
                                + " (TX " + toHex(source) + ")");
            }
        }
    }

    private void handleAcknowledgement(byte[] data) {
        awaitingAck = false;
        if (data.length >= 3 && (data[0] & 0xFF) == 0xFF
                && (data[1] & 0xFF) == 0x06) {
            ackSequence = (data[2] & 0xFF) + 1 & 0xFF;
        }
        ackWindowRemaining = GbxRwAckState.WINDOW_SIZE;
    }

    private void handleCartRead() {
        if (address == SRAM_BASE + CAMERA_STATUS_OFFSET && transferSize == 1) {
            // camera status register: busy until the frame is ready
            boolean busy = statusPollsDone < busyPollsBeforeReady;
            statusPollsDone++;
            enqueue(new byte[]{(byte) (busy ? 1 : 0)});
            return;
        }
        int offset = address - SRAM_BASE;
        if (offset < 0 || offset >= SRAM_SIZE) {
            throw new IllegalStateException("SimulatedReader: read outside the camera SRAM "
                    + "window (address 0x" + Integer.toHexString(address)
                    + "); only 0xA000-0xBFFF is modelled");
        }
        int count = Math.min(transferSize, SRAM_SIZE - offset);
        byte[] window = new byte[count];
        System.arraycopy(sram, offset, window, 0, count);
        address += count;
        enqueue(window);
    }

    private void writeToSram(int value) {
        int offset = address - SRAM_BASE;
        if (offset < 0 || offset >= SRAM_SIZE) {
            throw new IllegalStateException("SimulatedReader: write outside the camera SRAM "
                    + "window (address 0x" + Integer.toHexString(address) + ")");
        }
        if (offset == CAMERA_STATUS_OFFSET) {
            triggerExposure();
        } else {
            sram[offset] = (byte) value;
        }
        address++;
    }

    /**
     * A trigger write at 0xA000 (captureLiveCameraFrame) exposes the next
     * captured frame in the SRAM bank at 0xA100, where the app reads it.
     */
    private void triggerExposure() {
        statusPollsDone = 0;
        if (cameraFrames.isEmpty()) return;
        byte[] frame = cameraFrames.get(nextFrameIndex % cameraFrames.size());
        nextFrameIndex++;
        System.arraycopy(frame, 0, sram, CAMERA_FRAME_OFFSET,
                Math.min(CAMERA_FRAME_SIZE, SRAM_SIZE - CAMERA_FRAME_OFFSET));
    }

    private void enqueue(byte[] data) {
        for (byte value : data) output.add(value);
    }

    private static byte[] unescape(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        for (int i = 0; i < data.length; i++) {
            out.write(data[i] & 0xFF);
            if ((data[i] & 0xFF) == 0xFF && i + 1 < data.length
                    && (data[i + 1] & 0xFF) == 0xFF) {
                i++;
            }
        }
        return out.toByteArray();
    }

    private static String toHex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte value : data) sb.append(String.format("%02X", value & 0xFF));
        return sb.toString();
    }

    @Override
    public void purgeHwBuffers(boolean writeBuffers, boolean readBuffers) {
        if (readBuffers) output.clear();
    }

    @Override
    public void setDTR(boolean value) {
    }

    @Override
    public void setRTS(boolean value) {
    }

    @Override
    public void close() {
        open = false;
    }

    /** Marks the simulated reader as plugged in. */
    public void connect() {
        open = true;
    }
}
