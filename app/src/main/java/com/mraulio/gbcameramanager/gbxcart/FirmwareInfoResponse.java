package com.mraulio.gbcameramanager.gbxcart;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class FirmwareInfoResponse {
    final int firmwareVersion;
    final String deviceName;
    final boolean powerControlSupport;
    final boolean bootloaderResetSupport;
    final boolean bootloaderResetFlagPresent;

    private FirmwareInfoResponse(int firmwareVersion, String deviceName, boolean powerControlSupport,
                                 boolean bootloaderResetSupport, boolean bootloaderResetFlagPresent) {
        this.firmwareVersion = firmwareVersion;
        this.deviceName = deviceName;
        this.powerControlSupport = powerControlSupport;
        this.bootloaderResetSupport = bootloaderResetSupport;
        this.bootloaderResetFlagPresent = bootloaderResetFlagPresent;
    }

    static boolean isStandaloneCommandAck(int payloadLength, boolean ackSeen,
                                          byte[] chunk, int chunkLength) {
        if (ackSeen || payloadLength != 0 || chunkLength != 1 || chunk == null || chunk.length == 0) {
            return false;
        }
        int value = chunk[0] & 0xFF;
        return value == 0x01 || value == 0x03;
    }

    static FirmwareInfoResponse parse(byte[] data) throws IOException {
        if (data.length < 10) {
            throw new IOException("Modern firmware response is incomplete: received " + data.length
                    + ", expected at least 10 bytes");
        }
        int firmware = ((data[2] & 0xff) << 8) | (data[3] & 0xff);
        int nameLength = data[9] & 0xff;
        int flagsIndex = 10 + nameLength;
        if (data.length <= flagsIndex) {
            throw new IOException("Firmware " + firmware + " response is incomplete: received " + data.length
                    + ", missing the power-control capability flag");
        }
        int textLength = Math.max(0, nameLength - 1);
        String name = nameLength > 1
                ? new String(data, 10, textLength, StandardCharsets.US_ASCII)
                : "GBxCart RW";
        boolean bootloaderFlagPresent = data.length > flagsIndex + 1;
        boolean bootloaderResetSupport = bootloaderFlagPresent && data[flagsIndex + 1] != 0;
        return new FirmwareInfoResponse(firmware, name, data[flagsIndex] != 0,
                bootloaderResetSupport, bootloaderFlagPresent);
    }

    static int findPayloadOffset(byte[] payload) {
        for (int offset = 0; offset <= payload.length - 10; offset++) {
            if ((payload[offset] & 0xff) != 0x08 || (payload[offset + 1] & 0xff) != 0x4c) continue;
            int nameLength = payload[offset + 9] & 0xff;
            int minimumLength = 11 + nameLength;
            if (payload.length - offset >= minimumLength) return offset;
        }
        return 0;
    }
}