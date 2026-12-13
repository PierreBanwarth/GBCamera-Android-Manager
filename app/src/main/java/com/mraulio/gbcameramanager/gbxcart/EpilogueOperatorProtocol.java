package com.mraulio.gbcameramanager.gbxcart;

import java.util.Locale;

/**
 * Epilogue GB Operator (official SDK github.com/epilogue-co/operator-sdk-js v0.3.0).
 * This reader does not run LK custom firmware: it speaks its own framed packet
 * protocol (see {@link EpilogueOperatorCommands}) at a fixed 115200 baud on its
 * CDC-ACM serial port, so the ReaderProtocol knobs of the LK stack mostly do not
 * apply. The protocol constants are documented (SDK source); the behaviour on
 * physical hardware is unverified (hypothesis) until a reader test.
 */
final class EpilogueOperatorProtocol implements ReaderProtocol {

    /** SDK protocol.ts: USB_VENDOR_ID and USB_PRODUCT_IDS. */
    static final int VENDOR_ID = 0x16D0;
    static final int[] PRODUCT_IDS = {0x123D, 0x123E, 0x134D};

    /** SDK readme: the Operator SDK commands require GB Operator firmware 10.1.0+. */
    static final int MINIMUM_SDK_FIRMWARE_ENCODED = encodeFirmwareVersion(10, 1, 0);

    static int encodeFirmwareVersion(int major, int minor, int patch) {
        return major * 10000 + minor * 100 + patch;
    }

    static boolean matchesUsbIds(int vendorId, int productId) {
        if (vendorId != VENDOR_ID) return false;
        for (int pid : PRODUCT_IDS) {
            if (productId == pid) return true;
        }
        return false;
    }

    @Override
    public String id() {
        return "epilogue-operator";
    }

    @Override
    public boolean matchesUsb(int vendorId, int productId) {
        return matchesUsbIds(vendorId, productId);
    }

    @Override
    public boolean matchesFirmwareIdentity(String firmwareDeviceName, String usbProductName) {
        String identity = ((firmwareDeviceName == null ? "" : firmwareDeviceName) + " "
                + (usbProductName == null ? "" : usbProductName)).toLowerCase(Locale.ROOT);
        return identity.contains("operator");
    }

    @Override
    public int probeBaudRate() {
        // protocol.ts BAUD_RATE: the CDC port is opened at 115200 8N1.
        return 115200;
    }

    @Override
    public int sramReadChunkSize() {
        // Not used by the LK command stack: Operator data moves in 512-byte packets.
        return EpilogueOperatorCommands.PKT_SIZE;
    }

    @Override
    public CameraClockProfile clockProfile(String firmwareDeviceName, int pcbVersion,
                                           int vendorId, int productId, String usbProductName) {
        return CameraClockProfile.EPILOGUE_OPERATOR;
    }

    @Override
    public String liveCameraIssue(int firmwareVersion, char signature, int pcbVersion,
                                  CameraClockProfile profile) {
        // firmwareVersion carries the SDK app version encoded as major*10000+minor*100+patch.
        if (firmwareVersion < MINIMUM_SDK_FIRMWARE_ENCODED) {
            return "GB Operator live camera requires firmware 10.1.0 or newer (SDK commands); "
                    + "detected firmware " + decodeFirmwareVersion(firmwareVersion)
                    + ". Update the reader with the Epilogue Playback app.";
        }
        return null;
    }

    static String decodeFirmwareVersion(int encoded) {
        return (encoded / 10000) + "." + ((encoded / 100) % 100) + "." + (encoded % 100);
    }
}
