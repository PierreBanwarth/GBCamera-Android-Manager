package com.mraulio.gbcameramanager.gbxcart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.hoho.android.usbserial.driver.UsbSerialPort;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class LiveCameraTransferInstrumentedTest {
    @Test
    public void readsConsecutiveChunksIncludingShortFinalChunk() throws Exception {
        FakePort fake = new FakePort();
        byte[] actual = readWindow(fake, 0x100, 145, 12);
        byte[] expected = new byte[145];
        for (int i = 0; i < expected.length; i++) expected[i] = (byte) i;
        assertArrayEquals(expected, actual);
        assertEquals(3, fake.readCommands);
        assertEquals(1, fake.addressWrites);
    }

    @Test
    public void modernFirmwareReadsAFrameInOneCommand() throws Exception {
        FakePort fake = new FakePort();
        int length = GBxCartCommands.CAMERA_LIVE_FRAME_SIZE;
        byte[] actual = readWindow(fake, 0x100, length, 15);
        byte[] expected = new byte[length];
        for (int i = 0; i < expected.length; i++) expected[i] = (byte) i;
        assertArrayEquals(expected, actual);
        assertEquals(1, fake.readCommands);
        assertEquals(1, fake.addressWrites);
    }

    @Test
    public void reportsFailedConfigurationInsteadOfReading() throws Exception {
        FakePort fake = new FakePort();
        fake.failAck = true;
        try {
            readWindow(fake, 0, 64, 15);
            fail("Expected a configuration failure");
        } catch (InvocationTargetException e) {
            assertTrue(e.getCause() instanceof IOException);
        }
        assertEquals(0, fake.readCommands);
    }

    @Test
    public void identifiesFirmwareAndConfiguresSessionForTheProbedPort() {
        FakePort fake = new FakePort();
        fake.firmwareResponse = firmwareResponse(16, 'L', 0);
        UsbSerialPort port = fake.port();
        try {
            assertTrue(GBxCartCommands.readFirmwareInfo(port));

            GBxCartCommands.DeviceSession session = GBxCartCommands.deviceSessionForPort(port);
            assertTrue(session != null);
            assertEquals(16, session.firmwareVersion);
            assertEquals('L', session.firmwareSignature);
            assertEquals("GBxCart RW", session.deviceName);
            assertEquals(GBxCartCommands.CameraClockProfile.GENERIC_LK_L16,
                    session.cameraClockProfile);
            assertEquals(null, GBxCartCommands.liveCameraCompatibilityIssue(port));
        } finally {
            GBxCartCommands.forgetDeviceSession(port);
        }
    }

    @Test
    public void failedFirmwareIdentificationClearsPreviousPortSession() {
        FakePort fake = new FakePort();
        fake.firmwareResponse = firmwareResponse(16, 'L', 0);
        UsbSerialPort port = fake.port();
        assertTrue(GBxCartCommands.readFirmwareInfo(port));

        try {
            fake.firmwareResponse = firmwareResponse(1000, 'L', 0);
            assertTrue(!GBxCartCommands.readFirmwareInfo(port));

            assertEquals(null, GBxCartCommands.deviceSessionForPort(port));
            assertTrue(GBxCartCommands.liveCameraCompatibilityIssue(port).contains("not been identified"));
        } finally {
            GBxCartCommands.forgetDeviceSession(port);
        }
    }

    @Test
    public void generatesExposureDerivedClockSequenceBeforePollingUntilReady() throws Exception {
        FakePort fake = new FakePort();
        fake.busyPolls = 2;
        UsbSerialPort port = fake.port();
        registerSession(port, 16);
        try {
            GBxCartCommands.LiveCameraSettings settings = GBxCartCommands.LiveCameraSettings.defaultSettings();
            Method capture = GBxCartCommands.class.getDeclaredMethod("captureLiveCameraFrame",
                    UsbSerialPort.class, Context.class, GBxCartCommands.LiveCameraSettings.class,
                    byte[].class, byte[].class, int.class);
            capture.setAccessible(true);
            byte[] frame = (byte[]) capture.invoke(null, port, null, settings,
                    settings.toParameterRegisters(), settings.createDitherPatternRegisters(), 1);
            assertEquals(GBxCartCommands.CAMERA_LIVE_FRAME_SIZE, frame.length);
            assertEquals(3, fake.statusReads);
            assertEquals(1, fake.clockSteps.size());
            assertEquals(GBxCartCommands.cameraCaptureClockCount(settings), (int) fake.clockSteps.get(0));
            assertEquals(1, (int) fake.clockFrequencies.get(0));
            assertEquals(0x03, fake.cameraTriggerValue);
        } finally {
            GBxCartCommands.forgetDeviceSession(port);
        }
    }

    private static byte[] readWindow(FakePort fake, int address, int length, int version) throws Exception {
        UsbSerialPort port = fake.port();
        registerSession(port, version);
        try {
            Method method = GBxCartCommands.class.getDeclaredMethod("readSramWindow",
                    int.class, int.class, UsbSerialPort.class, Context.class);
            method.setAccessible(true);
            return (byte[]) method.invoke(null, address, length, port, null);
        } finally {
            GBxCartCommands.forgetDeviceSession(port);
        }
    }

    private static void registerSession(UsbSerialPort port, int firmwareVersion) {
        GBxCartCommands.rememberDeviceSession(port, new GBxCartCommands.DeviceSession(
                firmwareVersion, 'L', 0, "Test reader", true, false,
                GBxCartCommands.CameraClockProfile.GENERIC_LK_L16, null));
    }

    private static byte[] firmwareResponse(int version, char signature, int pcbVersion) {
        byte[] response = new byte[23];
        response[0] = 0x08;
        response[1] = (byte) signature;
        response[2] = (byte) (version >>> 8);
        response[3] = (byte) version;
        response[4] = (byte) pcbVersion;
        byte[] name = "GBxCart RW\0".getBytes(StandardCharsets.US_ASCII);
        response[9] = (byte) name.length;
        System.arraycopy(name, 0, response, 10, name.length);
        response[21] = 0x01;
        response[22] = 0x00;
        return response;
    }

    private static class FakePort {
        int address;
        int transferSize;
        int pendingBytes;
        int readCommands;
        int addressWrites;
        boolean ack;
        boolean failAck;
        boolean waitingForSramData;
        int sramWriteAddress;
        int cameraTriggerValue = -1;
        int busyPolls;
        int statusReads;
        byte[] firmwareResponse;
        int firmwareReadOffset;
        final List<Integer> clockSteps = new ArrayList<>();
        final List<Integer> clockFrequencies = new ArrayList<>();

        UsbSerialPort port() {
            return (UsbSerialPort) Proxy.newProxyInstance(UsbSerialPort.class.getClassLoader(),
                    new Class<?>[] {UsbSerialPort.class}, (proxy, method, args) -> {
                        if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                        if (method.getName().equals("equals")) return proxy == args[0];
                        if (method.getName().equals("write")) {
                            byte[] data = (byte[]) args[0];
                            int command = data[0] & 0xff;
                            if (command == GBxCartConstants.DEVICE_CMD.get("QUERY_FW_INFO")) {
                                firmwareReadOffset = 0;
                            } else if (waitingForSramData) {
                                waitingForSramData = false;
                                if (sramWriteAddress == 0xA000) {
                                    cameraTriggerValue = data[0] & 0xff;
                                }
                                ack = true;
                            } else if (command == GBxCartConstants.DEVICE_CMD.get("SET_VARIABLE")) {
                                ByteBuffer buffer = ByteBuffer.wrap(data);
                                int width = data[1] & 0xff;
                                int variable = buffer.getInt(2);
                                int value = buffer.getInt(6);
                                if (width == 4 && variable == 0) {
                                    address = value;
                                    sramWriteAddress = value;
                                    addressWrites++;
                                } else if (width == 2 && variable == 0) {
                                    transferSize = value;
                                }
                                ack = true;
                            } else if (command == GBxCartConstants.DEVICE_CMD.get("DMG_CART_READ")) {
                                readCommands++;
                                pendingBytes = transferSize;
                            } else if (command == GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE")) {
                                ack = true;
                            } else if (command == GBxCartConstants.DEVICE_CMD.get("DMG_CART_WRITE_SRAM")) {
                                waitingForSramData = true;
                            } else if (command == GBxCartConstants.DEVICE_CMD.get("CLK_TOGGLE")) {
                                clockSteps.add(ByteBuffer.wrap(data, 1, 4).getInt());
                                if (data.length > 5) clockFrequencies.add(data[5] & 0xff);
                                ack = true;
                            }
                            return null;
                        }
                        if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                        if (method.getName().equals("equals")) return proxy == args[0];
                        if (method.getName().equals("read")) {
                            byte[] data = (byte[]) args[0];
                            if (firmwareResponse != null && firmwareReadOffset < firmwareResponse.length) {
                                int count = Math.min(data.length,
                                        firmwareResponse.length - firmwareReadOffset);
                                System.arraycopy(firmwareResponse, firmwareReadOffset, data, 0, count);
                                firmwareReadOffset += count;
                                return count;
                            }
                            if (ack) {
                                ack = false;
                                data[0] = (byte) (failAck ? 0x7f : 0x01);
                                return 1;
                            }
                            int count = Math.min(Math.min(data.length, pendingBytes), 13);
                            if (address == 0xA000 && pendingBytes == 1) {
                                data[0] = (byte) (statusReads++ < busyPolls ? 1 : 0);
                                address++;
                            } else {
                                for (int i = 0; i < count; i++) data[i] = (byte) address++;
                            }
                            pendingBytes -= count;
                            return count;
                        }
                        if (method.getName().equals("isOpen")) return true;
                        if (method.getName().equals("purgeHwBuffers")) return null;
                        if (method.getName().equals("getDriver")) return null;
                        throw new UnsupportedOperationException(method.getName());
                    });
        }
    }
}
