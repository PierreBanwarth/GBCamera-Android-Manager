package com.mraulio.gbcameramanager.gbxcart;

/**
 * Fallback for LK-firmware readers without a dedicated variant
 * (e.g. FTDI-based GBxCart clones): 1 Mbaud probe, conservative 64-byte transfers.
 */
final class GenericLkProtocol extends LkReaderProtocol {

    static final GenericLkProtocol INSTANCE = new GenericLkProtocol();

    private GenericLkProtocol() {
    }

    @Override
    public String id() {
        return "generic-lk";
    }

    @Override
    public boolean matchesUsb(int vendorId, int productId) {
        return false;
    }

    @Override
    public int probeBaudRate() {
        return GBxCartConstants.BAUDRATE;
    }

    @Override
    public int sramReadChunkSize() {
        return 64;
    }

    @Override
    public CameraClockProfile clockProfile(String firmwareDeviceName, int pcbVersion,
                                           int vendorId, int productId, String usbProductName) {
        return CameraClockProfile.GENERIC_LK_L16;
    }
}
