package com.mraulio.gbcameramanager.gbxcart;

import android.hardware.usb.UsbDevice;

import com.hoho.android.usbserial.driver.UsbSerialPort;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

/**
 * SerialLink backed by a real usb-serial-for-android port. Pure pass-through:
 * every call and constant maps 1:1 onto UsbSerialPort.
 */
public final class UsbSerialLink implements SerialLink {

    /**
     * One wrapper per underlying port for the port's lifetime: the firmware
     * session registry keys sessions by SerialLink instance, so a fresh wrapper
     * per call would lose every session.
     */
    private static final Map<UsbSerialPort, UsbSerialLink> WRAPPERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Stable SerialLink for a raw port (same wrapper returned for the same port). */
    public static SerialLink wrap(UsbSerialPort port) {
        if (port == null) return null;
        synchronized (WRAPPERS) {
            UsbSerialLink link = WRAPPERS.get(port);
            if (link == null) {
                link = new UsbSerialLink(port);
                WRAPPERS.put(port, link);
            }
            return link;
        }
    }

    private final UsbSerialPort port;

    public UsbSerialLink(UsbSerialPort port) {
        this.port = Objects.requireNonNull(port);
    }

    public UsbSerialPort rawPort() {
        return port;
    }

    @Override
    public SerialIdentity identity() {
        UsbDevice device = port.getDriver() == null ? null : port.getDriver().getDevice();
        if (device == null) return null;
        return new SerialIdentity(device.getVendorId(), device.getProductId(),
                device.getProductName(), device.getDeviceName());
    }

    @Override
    public boolean isOpen() {
        return port.isOpen();
    }

    @Override
    public void setParameters(int baudRate, int dataBits, int stopBits, int parity) throws IOException {
        port.setParameters(baudRate, dataBits, stopBits, parity);
    }

    @Override
    public int read(byte[] dest, int timeoutMs) throws IOException {
        return port.read(dest, timeoutMs);
    }

    @Override
    public void write(byte[] source, int timeoutMs) throws IOException {
        port.write(source, timeoutMs);
    }

    @Override
    public void purgeHwBuffers(boolean writeBuffers, boolean readBuffers) throws IOException {
        port.purgeHwBuffers(writeBuffers, readBuffers);
    }

    @Override
    public void setDTR(boolean value) throws IOException {
        port.setDTR(value);
    }

    @Override
    public void setRTS(boolean value) throws IOException {
        port.setRTS(value);
    }

    @Override
    public void close() throws IOException {
        port.close();
    }
}
