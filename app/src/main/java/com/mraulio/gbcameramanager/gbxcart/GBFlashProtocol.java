package com.mraulio.gbcameramanager.gbxcart;

/**
 * GBFlash (context/FlashGBX-master/FlashGBX/hw_GBFlash.py).
 * CDC (16C0:27DD) or CH340 (1A86:7523) USB serial, probed at 1 Mbaud, no baud switch,
 * no ACK-window transport; PCB 13 / "v1.3a" keeps the legacy capture profile.
 */
final class GBFlashProtocol extends LkReaderProtocol {

    static final int CDC_VENDOR_ID = 0x16C0;
    static final int CDC_PRODUCT_ID = 0x27DD;

    private final boolean ch340;

    GBFlashProtocol(boolean ch340) {
        this.ch340 = ch340;
    }

    @Override
    public String id() {
        return ch340 ? "gbflash-ch340" : "gbflash-cdc";
    }

    @Override
    public boolean matchesUsb(int vendorId, int productId) {
        return ch340 ? ReaderProtocols.isCh34x(vendorId, productId)
                : vendorId == CDC_VENDOR_ID && productId == CDC_PRODUCT_ID;
    }

    @Override
    public boolean matchesFirmwareIdentity(String firmwareDeviceName, String usbProductName) {
        return identityContains(firmwareDeviceName, usbProductName, "gbflash");
    }

    @Override
    public int probeBaudRate() {
        return GBxCartConstants.BAUDRATE;
    }

    @Override
    public int fastBaudRate() {
        // FlashGBX hw_GBFlash.Initialize connects at max_baud=2000000: the whole
        // session (firmware query included) runs at 2 Mbaud. Cart reads at 1 Mbaud
        // return zeros on this hardware.
        return GBxCartConstants.LK_CDC_FAST_BAUDRATE;
    }

    @Override
    public int sramReadChunkSize() {
        return 64;
    }

    @Override
    public CameraClockProfile clockProfile(String firmwareDeviceName, int pcbVersion,
                                           int vendorId, int productId, String usbProductName) {
        if (pcbVersion == 13 || identityContains(firmwareDeviceName, usbProductName, "v1.3a")
                || identityContains(firmwareDeviceName, usbProductName, "v1.3 a")) {
            return CameraClockProfile.GBFLASH_V13A_LEGACY;
        }
        return CameraClockProfile.GBFLASH_L16;
    }
}
