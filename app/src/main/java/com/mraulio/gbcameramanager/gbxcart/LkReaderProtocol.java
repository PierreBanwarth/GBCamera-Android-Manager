package com.mraulio.gbcameramanager.gbxcart;

import java.util.Locale;

/**
 * Shared behaviour of readers running a Lesserkuma "L" custom firmware
 * (base class of the hw_*.py LK_Device family in context/FlashGBX-master).
 */
abstract class LkReaderProtocol implements ReaderProtocol {

    protected static boolean identityContains(String firmwareDeviceName, String usbProductName,
                                              String token) {
        String identity = ((firmwareDeviceName == null ? "" : firmwareDeviceName)
                + " " + (usbProductName == null ? "" : usbProductName)).toLowerCase(Locale.ROOT);
        return identity.contains(token);
    }

    @Override
    public String liveCameraIssue(int firmwareVersion, char signature, int pcbVersion,
                                  CameraClockProfile profile) {
        if (profile == CameraClockProfile.GBFLASH_V13A_LEGACY) {
            return null;
        }
        if (profile == CameraClockProfile.UNSUPPORTED) {
            return "This " + id() + " board revision does not expose a connected CLK pin (PCB version "
                    + pcbVersion + ")";
        }
        if (firmwareVersion < 16 || signature != 'L') {
            return "Live camera requires LK firmware L16 or newer; detected "
                    + (signature == 0 ? "unknown" : signature) + firmwareVersion;
        }
        return null;
    }
}
