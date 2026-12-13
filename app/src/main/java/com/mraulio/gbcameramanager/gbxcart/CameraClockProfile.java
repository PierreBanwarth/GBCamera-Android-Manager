package com.mraulio.gbcameramanager.gbxcart;

/**
 * Clock/capture behaviour of one reader variant, resolved by {@link ReaderProtocols}.
 * Mirrors the per-device camera handling of the reference implementation
 * (context/FlashGBX-master, hw_GBFlash.py / hw_GBxCartRW.py / hw_GameBub.py / hw_JoeyJr.py).
 */
enum CameraClockProfile {
    GBFLASH_V13A_LEGACY(0x03, GBxCartConstants.DEFAULT_CLOCK_FREQUENCY_MHZ, 0,
        GBxCartConstants.BAUDRATE, 64),
    GAME_BUB_L16(0x03, GBxCartConstants.DEFAULT_CLOCK_FREQUENCY_MHZ, 0,
        GBxCartConstants.LK_CDC_FAST_BAUDRATE, 1024),
    JOEY_JR_L16(0x03, GBxCartConstants.DEFAULT_CLOCK_FREQUENCY_MHZ, 0,
        GBxCartConstants.LK_CDC_FAST_BAUDRATE, 0x2000),
    GBFLASH_L16(0x03, GBxCartConstants.DEFAULT_CLOCK_FREQUENCY_MHZ, 0, GBxCartConstants.BAUDRATE, 64),
    GBXCART_RW_L16(0x03, GBxCartConstants.DEFAULT_CLOCK_FREQUENCY_MHZ, 0,
        GBxCartConstants.GBXCART_RW_FAST_BAUDRATE, 64),
    GENERIC_LK_L16(0x03, GBxCartConstants.DEFAULT_CLOCK_FREQUENCY_MHZ, 0, GBxCartConstants.BAUDRATE, 64),
    // Epilogue GB Operator: no LK clock control; the SDK firmware drives the camera
    // itself (CAMERA_START/CAPTURE ops), so no trigger or clock toggles apply.
    EPILOGUE_OPERATOR(0, 0, 0, 115200, 512),
    UNSUPPORTED(0, 0, 0, GBxCartConstants.BAUDRATE, 64);

    final int triggerValue;
    final int clockFrequencyMhz;
    final int clockTogglesPerPoll;
    final int serialBaudRate;
    final int sramReadChunkSize;

    CameraClockProfile(int triggerValue, int clockFrequencyMhz, int clockTogglesPerPoll,
                       int serialBaudRate, int sramReadChunkSize) {
        this.triggerValue = triggerValue;
        this.clockFrequencyMhz = clockFrequencyMhz;
        this.clockTogglesPerPoll = clockTogglesPerPoll;
        this.serialBaudRate = serialBaudRate;
        this.sramReadChunkSize = sramReadChunkSize;
    }
}
