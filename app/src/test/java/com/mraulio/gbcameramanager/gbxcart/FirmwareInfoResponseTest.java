package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class FirmwareInfoResponseTest {
    private static byte[] response(int length) {
        byte[] data = new byte[length];
        data[0] = 8;
        data[1] = 'L';
        data[2] = 0;
        data[3] = 16;
        data[4] = 13;
        data[9] = 11;
        byte[] name = "GBxCart RW\0".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(name, 0, data, 10, name.length);
        if (length > 21) data[21] = 1;
        if (length > 22) data[22] = 1;
        return data;
    }

    @Test
    public void acceptsResponseMissingOnlyOptionalBootloaderFlag() throws Exception {
        FirmwareInfoResponse info = FirmwareInfoResponse.parse(response(22));

        assertEquals(16, info.firmwareVersion);
        assertEquals("GBxCart RW", info.deviceName);
        assertTrue(info.powerControlSupport);
        assertFalse(info.bootloaderResetFlagPresent);
        assertFalse(info.bootloaderResetSupport);
    }

    @Test
    public void parsesBothCapabilityFlagsWhenPresent() throws Exception {
        FirmwareInfoResponse info = FirmwareInfoResponse.parse(response(23));

        assertTrue(info.powerControlSupport);
        assertTrue(info.bootloaderResetFlagPresent);
        assertTrue(info.bootloaderResetSupport);
        assertFalse(info.deviceSerialPresent);
    }

    @Test
    public void parsesFinalCapabilityByteWhenItArrivesAsItsOwnChunk() throws Exception {
        byte[] fullResponse = response(23);
        fullResponse[22] = 0x03;
        byte[] responseChunks = new byte[23];
        System.arraycopy(fullResponse, 0, responseChunks, 0, 22);
        responseChunks[22] = 0x03;

        FirmwareInfoResponse info = FirmwareInfoResponse.parse(responseChunks);
        assertTrue(info.bootloaderResetFlagPresent);
        assertTrue(info.bootloaderResetSupport);
        assertTrue(info.deviceSerialPresent);
    }

    @Test
    public void deviceSerialBitAloneDoesNotImplyBootloaderResetSupport() throws Exception {
        byte[] data = response(23);
        data[22] = 0x02;

        FirmwareInfoResponse info = FirmwareInfoResponse.parse(data);

        assertFalse(info.bootloaderResetSupport);
        assertTrue(info.deviceSerialPresent);
    }

    @Test
    public void switchFlagsDoNotImplyCartridgePowerControl() throws Exception {
        byte[] data = response(23);
        data[21] = 0x06;
        assertFalse(FirmwareInfoResponse.parse(data).powerControlSupport);
        data[21] = 0x07;
        assertTrue(FirmwareInfoResponse.parse(data).powerControlSupport);
    }

    @Test(expected = IOException.class)
    public void rejectsResponseMissingPowerControlFlag() throws Exception {
        FirmwareInfoResponse.parse(response(21));
    }

    @Test
    public void normalizesPaddedResponseWhenOptionalFlagIsMissing() {
        byte[] response = response(22);
        byte[] padded = new byte[response.length + 2];
        padded[0] = (byte) 0xff;
        padded[1] = 0;
        System.arraycopy(response, 0, padded, 2, response.length);

        assertEquals(2, FirmwareInfoResponse.findPayloadOffset(padded));
    }
}