package com.mraulio.gbcameramanager.ui.usbserial;

import androidx.media3.common.util.UnstableApi;

import android.hardware.usb.UsbDevice;
import android.content.Intent;

import android.hardware.usb.UsbManager;

import android.os.Build;

import com.hoho.android.usbserial.driver.CdcAcmSerialDriver;
import com.hoho.android.usbserial.driver.Ch34xSerialDriver;
import com.hoho.android.usbserial.driver.ProbeTable;
import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@UnstableApi
public final class CameraUsbDevices {
    public static final int JOEY_JR_VENDOR_ID = 0x0483;
    public static final int JOEY_JR_PRODUCT_ID = 0x5740;
    public static final int GAME_BUB_VENDOR_ID = 0x1209;
    public static final int GAME_BUB_PRODUCT_ID = 0xb010;
    public static final int GBFLASH_CDC_VENDOR_ID = 0x16c0;
    public static final int GBFLASH_CDC_PRODUCT_ID = 0x27dd;

    /** Epilogue GB Operator (official SDK epilogue-co/operator-sdk-js, protocol.ts). */
    public static final int EPILOGUE_VENDOR_ID = 0x16d0;
    public static final int[] EPILOGUE_PRODUCT_IDS = {0x123d, 0x123e, 0x134d};

    private CameraUsbDevices() {}

    public static boolean isCandidate(int vendorId, int productId) {
        return (vendorId == 0x0403 && (productId == 0x6001 || productId == 0x6015))
                || (vendorId == 0x1a86 && (productId == 0x7523 || productId == 0x5523
                || productId == 0x55d4))
                || isGameBub(vendorId, productId)
                || isGbFlashCdc(vendorId, productId)
                || isJoeyJr(vendorId, productId)
                || isEpilogueOperator(vendorId, productId);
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

    public static boolean isEpilogueOperator(int vendorId, int productId) {
        if (vendorId != EPILOGUE_VENDOR_ID) return false;
        for (int pid : EPILOGUE_PRODUCT_IDS) {
            if (productId == pid) return true;
        }
        return false;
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

    public static List<UsbSerialDriver> findAllCandidates(List<UsbSerialDriver> drivers) {
        List<UsbSerialDriver> candidates = new ArrayList<>();
        for (UsbSerialDriver driver : drivers) {
            if (isCandidate(driver.getDevice())) candidates.add(driver);
        }
        return candidates;
    }

    public static String describe(UsbSerialDriver driver) {
        UsbDevice device = driver.getDevice();
        return String.format(Locale.US, "%s VID=%04X PID=%04X %s",
                driver.getClass().getSimpleName(), device.getVendorId(), device.getProductId(),
                device.getDeviceName());
    }

    /**
     * Fresh launcher start always opens the live camera: with a reader connected it
     * captures from the cartridge, otherwise the phone camera takes over as the
     * simulated source. The gallery stays reachable from the viewfinder and the menu.
     */
    public static boolean shouldAutoOpen(boolean freshLauncher, boolean showingGallery) {
        return freshLauncher && showingGallery;
    }

    public static boolean hasCandidate(UsbManager manager) {
        return manager != null && findCandidate(findAllDrivers(manager)) != null;
    }

    public static final int CH340_VENDOR_ID = 0x1A86;
    public static final int CH340_PRODUCT_ID = 0x7523;
    public static final int CH341A_PRODUCT_ID = 0x5523;
    public static final int CH9102F_PRODUCT_ID = 0x55D4;

    private static boolean readerProbeTableExtended;

    public static synchronized List<UsbSerialDriver> findAllDrivers(UsbManager manager) {
        ProbeTable probeTable = UsbSerialProber.getDefaultProbeTable();
        if (!readerProbeTableExtended) {
            probeTable.addProduct(GAME_BUB_VENDOR_ID, GAME_BUB_PRODUCT_ID, CdcAcmSerialDriver.class);
            probeTable.addProduct(GBFLASH_CDC_VENDOR_ID, GBFLASH_CDC_PRODUCT_ID, CdcAcmSerialDriver.class);
            probeTable.addProduct(JOEY_JR_VENDOR_ID, JOEY_JR_PRODUCT_ID, CdcAcmSerialDriver.class);
            probeTable.addProduct(PicoGbSerialCommands.PICO_VENDOR_ID,
                    PicoGbSerialCommands.PICO_PRODUCT_ID, CdcAcmSerialDriver.class);
            // Epilogue GB Operator exposes a CDC-ACM port (the SDK's Web Serial transport
            // talks to it); map its VID/PIDs onto the CDC driver.
            for (int pid : EPILOGUE_PRODUCT_IDS) {
                probeTable.addProduct(EPILOGUE_VENDOR_ID, pid, CdcAcmSerialDriver.class);
            }
            // The library only self-probes CH340/CH341A (0x7523/0x5523); CH9102F (0x55D4)
            // needs an explicit product entry or the reader is never detected.
            probeTable.addProduct(CH340_VENDOR_ID, CH9102F_PRODUCT_ID, Ch34xSerialDriver.class);
            readerProbeTableExtended = true;
        }
        return new UsbSerialProber(probeTable).findAllDrivers(manager);
    }

    /**
     * Opens the CH340 port of {@code device} with the clone-tolerant initialization the app
     * uses everywhere (CompatibleCh34xSerialPort accepts the 0xEC init #1 status of CH340
     * clones). Needed by the GBFlash bootloader flasher, which cannot use the plain driver.
     */
    public static UsbSerialPort openCh34xPort(UsbManager manager, UsbDevice device) throws java.io.IOException {
        for (UsbSerialDriver driver : findAllDrivers(manager)) {
            if (!(driver instanceof Ch34xSerialDriver)
                    || driver.getDevice().getDeviceId() != device.getDeviceId()) continue;
            android.hardware.usb.UsbDeviceConnection connection = manager.openDevice(device);
            if (connection == null) {
                throw new java.io.IOException("Could not open " + device.getDeviceName());
            }
            UsbSerialPort port = new CompatibleCh34xSerialPort((Ch34xSerialDriver) driver, device, 0);
            port.open(connection);
            return port;
        }
        throw new java.io.IOException("No CH34x driver for " + device.getDeviceName());
    }

    /** API 33+ typed getParcelableExtra; falls back to the deprecated untyped call below. */
    public static UsbDevice getDeviceExtra(Intent intent, String name) {
        if (intent == null) return null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getParcelableExtra(name, UsbDevice.class);
        }
        return intent.getParcelableExtra(name);
    }
}
