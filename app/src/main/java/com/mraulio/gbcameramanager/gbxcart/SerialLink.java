package com.mraulio.gbcameramanager.gbxcart;

import java.io.IOException;

/**
 * Transport-agnostic serial link used by the reader protocol layer
 * (GBxCartCommands, GBFlashFirmwareUpdater, PicNRecCommands, ...).
 *
 * Semantics mirror usb-serial-for-android's UsbSerialPort so that
 * UsbSerialLink is a pure pass-through; the simulator and any future
 * transport (desktop serial, replay capture) implement the same contract.
 * This keeps Android USB types out of the protocol layer.
 */
public interface SerialLink {

    int DATABITS_5 = 5;
    int DATABITS_6 = 6;
    int DATABITS_7 = 7;
    int DATABITS_8 = 8;
    int STOPBITS_1 = 1;
    int STOPBITS_1_5 = 2;
    int STOPBITS_2 = 3;
    int PARITY_NONE = 0;
    int PARITY_ODD = 1;
    int PARITY_EVEN = 2;
    int PARITY_MARK = 3;
    int PARITY_SPACE = 4;

    /** USB identity of the underlying device, or null when unknown (e.g. simulator without IDs). */
    SerialIdentity identity();

    boolean isOpen();

    void setParameters(int baudRate, int dataBits, int stopBits, int parity) throws IOException;

    /** Returns the number of bytes actually read (may be less than dest.length on timeout). */
    int read(byte[] dest, int timeoutMs) throws IOException;

    void write(byte[] source, int timeoutMs) throws IOException;

    /**
     * Discards pending I/O buffers. The protocol layer already tolerates
     * UnsupportedOperationException for drivers that cannot purge.
     */
    void purgeHwBuffers(boolean writeBuffers, boolean readBuffers) throws IOException;

    void setDTR(boolean value) throws IOException;

    void setRTS(boolean value) throws IOException;

    void close() throws IOException;

    /** Immutable USB identity of a serial device (VID/PID/product name). */
    final class SerialIdentity {
        public final int vendorId;
        public final int productId;
        public final String productName;
        /** Kernel device path (UsbDevice.getDeviceName()); used to match sessions per device. */
        public final String deviceName;

        public SerialIdentity(int vendorId, int productId, String productName, String deviceName) {
            this.vendorId = vendorId;
            this.productId = productId;
            this.productName = productName;
            this.deviceName = deviceName;
        }
    }
}
