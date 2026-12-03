package com.mraulio.gbcameramanager.ui.usbserial;

import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialProber;

import java.util.List;

public final class CameraUsbDevices {
    private CameraUsbDevices() {}

    public static boolean isCandidate(int vendorId, int productId) {
        return (vendorId == 0x0403 && (productId == 0x6001 || productId == 0x6015))
                || (vendorId == 0x1a86 && (productId == 0x7523 || productId == 0x5523
                || productId == 0x55d4));
    }

    public static boolean isCandidate(UsbDevice device) {
        return device != null && isCandidate(device.getVendorId(), device.getProductId());
    }

    public static UsbSerialDriver findCandidate(List<UsbSerialDriver> drivers) {
        return findCandidate(drivers, null);
    }

    public static UsbSerialDriver findCandidate(List<UsbSerialDriver> drivers, String deviceName) {
        for (UsbSerialDriver driver : drivers) {
            UsbDevice device = driver.getDevice();
            if (isCandidate(device) && (deviceName == null || deviceName.equals(device.getDeviceName()))) {
                return driver;
            }
        }
        return null;
    }

    public static boolean shouldAutoOpen(boolean freshLauncher, boolean showingGallery, boolean hasCandidate) {
        return freshLauncher && showingGallery && hasCandidate;
    }

    public static boolean hasCandidate(UsbManager manager) {
        return manager != null && findCandidate(UsbSerialProber.getDefaultProber().findAllDrivers(manager)) != null;
    }
}
