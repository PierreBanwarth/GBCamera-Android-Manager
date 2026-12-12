package com.mraulio.gbcameramanager.gbxcart;

/**
 * Joey Jr (context/FlashGBX-master/FlashGBX/hw_JoeyJr.py).
 * CDC at 2 Mbaud; needs the 0x55 0xAA identification and 'LK' handshake to enter
 * the Lesserkuma firmware before QUERY_FW_INFO can be sent.
 */
final class JoeyJrProtocol extends LkReaderProtocol {

    static final int VENDOR_ID = 0x0483;
    static final int PRODUCT_ID = 0x5740;

    @Override
    public String id() {
        return "joey-jr";
    }

    @Override
    public boolean matchesUsb(int vendorId, int productId) {
        return vendorId == VENDOR_ID && productId == PRODUCT_ID;
    }

    @Override
    public int probeBaudRate() {
        return GBxCartConstants.LK_CDC_FAST_BAUDRATE;
    }

    @Override
    public boolean needsJoeyHandshake() {
        return true;
    }

    @Override
    public int sramReadChunkSize() {
        return 0x2000;
    }

    @Override
    public CameraClockProfile clockProfile(String firmwareDeviceName, int pcbVersion,
                                           int vendorId, int productId, String usbProductName) {
        return CameraClockProfile.JOEY_JR_L16;
    }
}
