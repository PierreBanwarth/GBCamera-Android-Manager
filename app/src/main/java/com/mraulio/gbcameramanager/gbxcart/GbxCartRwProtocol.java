package com.mraulio.gbcameramanager.gbxcart;

/**
 * GBxCart RW (context/FlashGBX-master/FlashGBX/hw_GBxCartRW.py).
 * CH340 USB serial at 1 Mbaud probe, switched to 1.5 Mbaud for PCB 5/6/101,
 * with the L16 '~' ACK-window transport on PCB 5/6 (GBxCartSerial).
 */
final class GbxCartRwProtocol extends LkReaderProtocol {

    static final int[] ACK_PCB_VERSIONS = {5, 6};
    static final int[] CLK_PCB_VERSIONS = {5, 6, 101};

    @Override
    public String id() {
        return "gbxcart-rw";
    }

    @Override
    public boolean matchesUsb(int vendorId, int productId) {
        return ReaderProtocols.isCh34x(vendorId, productId);
    }

    @Override
    public boolean matchesFirmwareIdentity(String firmwareDeviceName, String usbProductName) {
        return identityContains(firmwareDeviceName, usbProductName, "gbxcart");
    }

    @Override
    public int probeBaudRate() {
        return GBxCartConstants.BAUDRATE;
    }

    @Override
    public int fastBaudRate() {
        return GBxCartConstants.GBXCART_RW_FAST_BAUDRATE;
    }

    @Override
    public int fastBaudSwitchCommand() {
        return GBxCartConstants.DEVICE_CMD.get("OFW_USART_1_5M_SPEED");
    }

    @Override
    public boolean supportsAckTransport(int firmwareVersion, char signature, int pcbVersion) {
        // FlashGBX _ConfigureACKTransport: pcb 5/6, cfw_id 'L', fw >= 16 (PCB 101 runs raw).
        if (firmwareVersion < 16 || signature != 'L') return false;
        for (int pcb : ACK_PCB_VERSIONS) {
            if (pcbVersion == pcb) return true;
        }
        return false;
    }

    @Override
    public int sramReadChunkSize() {
        // Exact 64-byte DMG_CART_READ commands: larger transfers truncate on CH34x.
        return 64;
    }

    @Override
    public int cameraHeaderChunkSize() {
        return 64;
    }

    @Override
    public boolean resetRomRegisterBeforeCartTypeRead() {
        return true;
    }

    @Override
    public CameraClockProfile clockProfile(String firmwareDeviceName, int pcbVersion,
                                           int vendorId, int productId, String usbProductName) {
        for (int pcb : CLK_PCB_VERSIONS) {
            if (pcbVersion == pcb) return CameraClockProfile.GBXCART_RW_L16;
        }
        return CameraClockProfile.UNSUPPORTED;
    }
}
