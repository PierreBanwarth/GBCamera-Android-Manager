package com.mraulio.gbcameramanager.gbxcart;

/**
 * Wire protocol of one reader hardware variant handled by the reference program in
 * context/FlashGBX-master (hw_GBFlash.py, hw_GBxCartRW.py, hw_GameBub.py, hw_JoeyJr.py).
 * Each implementation encapsulates the USB identity, baud rates, pre-probe handshakes,
 * transport options (CH34x framing, GBxCart RW ACK window) and live-camera capability
 * of its device family so GBxCartCommands stays device-agnostic.
 */
interface ReaderProtocol {

    /** Stable identifier, e.g. "gbxcart-rw", "gbflash", "game-bub", "joey-jr", "generic-lk". */
    String id();

    /** True when the USB vendor/product pair belongs to this family. */
    boolean matchesUsb(int vendorId, int productId);

    /**
     * Disambiguates devices that share a USB chip (the CH340 VID:PID is used by both
     * GBFlash in CH340 mode and GBxCart RW) using the firmware-reported device name.
     */
    default boolean matchesFirmwareIdentity(String firmwareDeviceName, String usbProductName) {
        return false;
    }

    /** Baud rate used to probe QUERY_FW_INFO before the firmware is identified. */
    int probeBaudRate();

    /** Baud rate to switch to after identification, or <= 0 to keep the probe baud. */
    default int fastBaudRate() {
        return -1;
    }

    /** DEVICE_CMD value that asks the firmware to switch baud, or -1 when fastBaudRate() <= 0. */
    default int fastBaudSwitchCommand() {
        return -1;
    }

    /** True when the device needs the Joey Jr 0x55 0xAA / 'LK' handshake before probing. */
    default boolean needsJoeyHandshake() {
        return false;
    }

    /**
     * True when the firmware supports the '~' ACK-window transport
     * (GBxCart RW L16 on PCB 5/6 over CH34x, see FlashGBX GBxCartSerial.ConfigureACK).
     */
    default boolean supportsAckTransport(int firmwareVersion, char signature, int pcbVersion) {
        return false;
    }

    /** Game Bub: never send a write whose length is an exact multiple of the 64-byte USB packet. */
    default boolean splitWritesAt64ByteBoundary() {
        return false;
    }

    /** TRANSFER_SIZE used for camera SRAM read commands in live mode. */
    int sramReadChunkSize();

    /** TRANSFER_SIZE used when reading the 0x150-byte ROM header for cartridge detection. */
    default int cameraHeaderChunkSize() {
        return 0x40;
    }

    /** GBxCart RW bootleg workaround: pulse ROM register 0 with 0xFF before reading the cart type. */
    default boolean resetRomRegisterBeforeCartTypeRead() {
        return false;
    }

    /** Clock profile applied to live camera capture for this device. */
    CameraClockProfile clockProfile(String firmwareDeviceName, int pcbVersion,
                                    int vendorId, int productId, String usbProductName);

    /** Null when live camera works on this device, otherwise a user-facing reason. */
    String liveCameraIssue(int firmwareVersion, char signature, int pcbVersion,
                           CameraClockProfile profile);
}
