package com.mraulio.gbcameramanager.ui.usbserial;

import android.hardware.usb.UsbDevice;
import android.util.Log;

import com.hoho.android.usbserial.driver.Ch34xSerialDriver;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;

final class CompatibleCh34xSerialPort extends Ch34xSerialDriver.Ch340SerialPort {
    private static final String TAG = "CompatibleCh34x";
    private static final int USB_TIMEOUT = 5000;
    private static final int CONTROL_OUT = 0x40;
    private static final int CONTROL_IN = 0xC0;

    CompatibleCh34xSerialPort(Ch34xSerialDriver driver, UsbDevice device, int portNumber) {
        driver.super(device, portNumber);
    }

    @Override
    protected void openInt() throws IOException {
        try {
            super.openInt();
        } catch (IOException e) {
            String message = e.getMessage();
            if (message == null || !message.toLowerCase(Locale.ROOT).contains("get 0xec [init #1]")) {
                throw e;
            }
            Log.w(TAG, "Accepting CH34x-compatible init #1 status: " + message);
            finishCompatibleInitialization();
        }
    }

    private void finishCompatibleInitialization() throws IOException {
        if (!controlState("init #1", 0x5F, 0)) {
            throw new IOException("CH34x-compatible init #1 did not return a state packet");
        }
        controlOut("init #2", 0xA1, 0, 0);
        setParameters(9600, 8, STOPBITS_1, PARITY_NONE);
        controlState("init #4", 0x95, 0x2518);
        controlOut("init #5", 0x9A, 0x2518, 0x00C3);
        controlState("init #6", 0x95, 0x0706);
        controlOut("init #7", 0xA1, 0x501F, 0xD90A);
        setParameters(9600, 8, STOPBITS_1, PARITY_NONE);
        controlState("init #10", 0x95, 0x0706);
    }

    private boolean controlState(String stage, int request, int value) throws IOException {
        byte[] state = new byte[2];
        int length = mConnection.controlTransfer(CONTROL_IN, request, value, 0, state, state.length, USB_TIMEOUT);
        if (length != state.length) {
            Log.e(TAG, String.format(Locale.ROOT, "%s failed: request=0x%02X, length=%d", stage, request, length));
            return false;
        }
        Log.d(TAG, String.format(Locale.ROOT, "%s state: %02X %02X", stage, state[0] & 0xFF, state[1] & 0xFF));
        return true;
    }

    private void controlOut(String stage, int request, int value, int index) throws IOException {
        int length = mConnection.controlTransfer(CONTROL_OUT, request, value, index, null, 0, USB_TIMEOUT);
        if (length < 0) {
            throw new IOException(String.format(Locale.ROOT, "%s failed: request=0x%02X, result=%d", stage, request, length));
        }
        Log.d(TAG, String.format(Locale.ROOT, "%s accepted: request=0x%02X", stage, request));
    }

    @Override
    public int read(byte[] destination, int timeout) throws IOException {
        if (!isOpen()) {
            throw new IOException("Connection closed");
        }
        int packetSize = Math.max(mReadEndpoint.getMaxPacketSize(), destination.length);
        byte[] packet = packetSize == destination.length ? destination : new byte[packetSize];
        int length = mConnection.bulkTransfer(mReadEndpoint, packet, packet.length, timeout);
        if (length < 0) {
            Log.d(TAG, "CH34x bulk read returned no data (timeout=" + timeout + "ms)");
            return 0;
        }
        Log.d(TAG, "CH34x RX " + length + " byte(s): " + Arrays.toString(Arrays.copyOf(packet, Math.min(length, 64))));
        if (packet != destination) {
            System.arraycopy(packet, 0, destination, 0, Math.min(length, destination.length));
        }
        return Math.min(length, destination.length);
    }
}
