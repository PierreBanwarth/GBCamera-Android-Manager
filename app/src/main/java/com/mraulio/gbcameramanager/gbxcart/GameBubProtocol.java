package com.mraulio.gbcameramanager.gbxcart;

/**
 * Game Bub (context/FlashGBX-master/FlashGBX/hw_GameBub.py).
 * CDC at 2 Mbaud, accepts "L" and "E" firmware signatures, and splits writes whose
 * length is an exact multiple of the 64-byte USB packet.
 */
final class GameBubProtocol extends LkReaderProtocol {

    static final int VENDOR_ID = 0x1209;
    static final int PRODUCT_ID = 0xB010;

    @Override
    public String id() {
        return "game-bub";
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
    public boolean splitWritesAt64ByteBoundary() {
        return true;
    }

    @Override
    public int sramReadChunkSize() {
        return 1024;
    }

    @Override
    public CameraClockProfile clockProfile(String firmwareDeviceName, int pcbVersion,
                                           int vendorId, int productId, String usbProductName) {
        return CameraClockProfile.GAME_BUB_L16;
    }

    @Override
    public String liveCameraIssue(int firmwareVersion, char signature, int pcbVersion,
                                  CameraClockProfile profile) {
        // hw_GameBub.py accepts cfw_id "L" and "E".
        if (firmwareVersion >= 16 && (signature == 'L' || signature == 'E')) {
            return null;
        }
        return "Live camera requires firmware L16 or newer; detected "
                + (signature == 0 ? "unknown" : signature) + firmwareVersion;
    }
}
