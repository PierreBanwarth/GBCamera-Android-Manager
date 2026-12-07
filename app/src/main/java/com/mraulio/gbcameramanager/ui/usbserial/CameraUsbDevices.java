package com.mraulio.gbcameramanager.ui.usbserial;

import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;

import com.hoho.android.usbserial.driver.CdcAcmSerialDriver;
import com.hoho.android.usbserial.driver.ProbeTable;
import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialProber;

import java.util.List;

public final class CameraUsbDevices {
    public static final int JOEY_JR_VENDOR_ID = 0x0483;
    public static final int JOEY_JR_PRODUCT_ID = 0x5740;
    public static final int GAME_BUB_VENDOR_ID = 0x1209;
    public static final int GAME_BUB_PRODUCT_ID = 0xb010;
    public static final int GBFLASH_CDC_VENDOR_ID = 0x16c0;
    public static final int GBFLASH_CDC_PRODUCT_ID = 0x27dd;

    private CameraUsbDevices() {}

    public static boolean isCandidate(int vendorId, int productId) {
        return (vendorId == 0x0403 && (productId == 0x6001 || productId == 0x6015))
                || (vendorId == 0x1a86 && (productId == 0x7523 || productId == 0x5523
                || productId == 0x55d4))
                || isGameBub(vendorId, productId)
                || isGbFlashCdc(vendorId, productId)
                || isJoeyJr(vendorId, productId);
    }

    public static boolean isGameBub(int vendorId, int productId) {
        return vendorId == GAME_BUB_VENDOR_ID && productId == GAME_BUB_PRODUCT_ID;
    }

    public static boolean isJoeyJr(int vendorId, int productId) {
        return vendorId == JOEY_JR_VENDOR_ID && productId == JOEY_JR_PRODUCT_ID;
    }

    public static boolean isGbFlashCdc(int vendorId, int productId) {
        return vendorId == GBFLASH_CDC_VENDOR_ID && productId == GBFLASH_CDC_PRODUCT_ID;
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

    public static boolean shouldAutoOpen(boolean freshLauncher, boolean showingGallery) {
        return freshLauncher && showingGallery;
    }

    public static boolean hasCandidate(UsbManager manager) {
        return manager != null && findCandidate(findAllDrivers(manager)) != null;
    }

    public static List<UsbSerialDriver> findAllDrivers(UsbManager manager) {
        ProbeTable probeTable = UsbSerialProber.getDefaultProbeTable();
        probeTable.addProduct(GAME_BUB_VENDOR_ID, GAME_BUB_PRODUCT_ID, CdcAcmSerialDriver.class);
        probeTable.addProduct(GBFLASH_CDC_VENDOR_ID, GBFLASH_CDC_PRODUCT_ID, CdcAcmSerialDriver.class);
        probeTable.addProduct(JOEY_JR_VENDOR_ID, JOEY_JR_PRODUCT_ID, CdcAcmSerialDriver.class);
        probeTable.addProduct(PicoGbSerialCommands.PICO_VENDOR_ID,
                PicoGbSerialCommands.PICO_PRODUCT_ID, CdcAcmSerialDriver.class);
        return new UsbSerialProber(probeTable).findAllDrivers(manager);
    }
}
