package com.mraulio.gbcameramanager.gbxcart;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.app.PendingIntent;
import android.util.Log;

import androidx.media3.common.util.UnstableApi;

import androidx.core.content.ContextCompat;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;

import com.mraulio.gbcameramanager.ui.usbserial.CameraUsbDevices;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * GBFlash bootloader firmware flasher, ported from the reference implementation
 * (context/FlashGBX-master/FlashGBX/hw_GBFlash.py, class FirmwareUpdater).
 *
 * Flow: send BOOTLOADER_RESET (0xF1) on the app port, the device re-enumerates in
 * bootloader mode (same CH340 VID:PID) at 2 Mbaud, answer the 0x21 query to learn
 * the page size, flash fw.bin page by page with 0x24 packets, then finalize with
 * 0x23 carrying the CRC16 of the whole image.
 */
@UnstableApi
public final class GBFlashFirmwareUpdater {

    private static final String TAG = "GBFlashFwUpdate";
    public static final String FIRMWARE_ASSET = "firmware/fw_GBFlash_L16.bin";

    private static final int PACKET_INTRO = 0x48484A4A; // "HHJJ"
    private static final int PACKET_OUTRO = 0x4A4A4848; // "JJHH"
    private static final int CMD_QUERY = 0x21;
    private static final int CMD_WRITE_PAGE = 0x24;
    private static final int CMD_FINALIZE = 0x23;
    private static final int BOOTLOADER_RESET = 0xF1;
    private static final int BOOTLOADER_BAUD = 2000000;
    private static final String FW_PERMISSION_ACTION = "com.mraulio.gbcameramanager.FIRMWARE_USB_PERMISSION";
    private static final int READ_TIMEOUT_MS = 5000;
    private static final int MAX_PAGE_RETRIES = 5;

    private static final int[] CRC_TABLE = {
            0x0000, 0xCC01, 0xD801, 0x1400, 0xF001, 0x3C00, 0x2800, 0xE401,
            0xA001, 0x6C00, 0x7800, 0xB401, 0x5000, 0x9C01, 0x8801, 0x4400,
    };

    public interface ProgressListener {
        void onProgress(String message, int percent);
    }

    private GBFlashFirmwareUpdater() {
    }

    /** Same CRC16 as the GBFlash bootloader (hw_GBFlash.FirmwareUpdater.CRC16). */
    public static int crc16(byte[] data) {
        int crc = 0xFFFF;
        for (byte b : data) {
            int ch = b & 0xFF;
            crc = (CRC_TABLE[(ch ^ crc) & 0x0F] ^ (crc >> 4)) & 0xFFFF;
            crc = (CRC_TABLE[((ch >> 4) ^ crc) & 0x0F] ^ (crc >> 4)) & 0xFFFF;
        }
        return crc;
    }

    /** Bootloader packet: >IBHHH intro/sender/seq/command/payload_len + payload + >I outro, padded to even. */
    public static byte[] packPacket(int seqNo, int command, byte[] payload) {
        ByteBuffer bb = ByteBuffer.allocate(11 + payload.length + 4 + 1).order(ByteOrder.BIG_ENDIAN);
        bb.putInt(PACKET_INTRO);
        bb.put((byte) 0); // sender
        bb.putShort((short) seqNo);
        bb.putShort((short) command);
        bb.putShort((short) payload.length);
        bb.put(payload);
        bb.putInt(PACKET_OUTRO);
        if (bb.position() % 2 == 1) bb.put((byte) 0);
        byte[] out = new byte[bb.position()];
        bb.flip();
        bb.get(out);
        return out;
    }

    public static byte[] loadFirmware(Context context) throws IOException {
        try (InputStream in = context.getAssets().open(FIRMWARE_ASSET)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            return out.toByteArray();
        }
    }

    private static final class Packet {
        final int seq;
        final int command;
        final byte[] payload;

        Packet(int seq, int command, byte[] payload) {
            this.seq = seq;
            this.command = command;
            this.payload = payload;
        }
    }

    private static byte[] readFully(UsbSerialPort port, int length, long deadline) throws IOException {
        byte[] out = new byte[length];
        int offset = 0;
        while (offset < length) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) throw new IOException("Bootloader read timeout");
            byte[] chunk = new byte[length - offset];
            int n = port.read(chunk, (int) Math.max(1, remaining));
            if (n <= 0) continue;
            System.arraycopy(chunk, 0, out, offset, n);
            offset += n;
        }
        return out;
    }

    private static Packet readPacket(UsbSerialPort port) throws IOException {
        return readPacket(port, READ_TIMEOUT_MS);
    }

    private static Packet readPacket(UsbSerialPort port, int timeoutMs) throws IOException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        byte[] header = readFully(port, 11, deadline);
        ByteBuffer bb = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN);
        int intro = bb.getInt();
        bb.get(); // sender
        int seq = bb.getShort() & 0xFFFF;
        int command = bb.getShort() & 0xFFFF;
        int payloadLen = bb.getShort() & 0xFFFF;
        if (intro != PACKET_INTRO) {
            throw new IOException("Bad bootloader packet intro 0x" + Integer.toHexString(intro));
        }
        byte[] payload = payloadLen > 0 ? readFully(port, payloadLen, deadline) : new byte[0];
        readFully(port, 4, deadline); // outro
        return new Packet(seq, command, payload);
    }

    private static List<UsbDevice> findCh34xDevices(UsbManager manager) {
        List<UsbDevice> devices = new ArrayList<>();
        for (UsbDevice device : manager.getDeviceList().values()) {
            if (ReaderProtocols.isCh34x(device.getVendorId(), device.getProductId())) devices.add(device);
        }
        return devices;
    }

    private static boolean awaitPermission(Context context, UsbManager manager, UsbDevice device) throws InterruptedException {
        if (manager.hasPermission(device)) return true;
        CountDownLatch latch = new CountDownLatch(1);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                if (!FW_PERMISSION_ACTION.equals(intent.getAction())) return;
                UsbDevice extra = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (extra != null && extra.getDeviceId() == device.getDeviceId()) latch.countDown();
            }
        };
        ContextCompat.registerReceiver(context, receiver, new IntentFilter(FW_PERMISSION_ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        try {
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent intent = PendingIntent.getBroadcast(context, device.getDeviceId(),
                    new Intent(FW_PERMISSION_ACTION).setPackage(context.getPackageName()), flags);
            Log.i(TAG, "Requesting USB permission for the bootloader (dialog shown)");
            manager.requestPermission(device, intent);
            return latch.await(60, TimeUnit.SECONDS) && manager.hasPermission(device);
        } finally {
            context.unregisterReceiver(receiver);
        }
    }

    private static UsbSerialPort openBootloaderPort(Context context, UsbManager manager, UsbDevice device) throws Exception {
        Log.i(TAG, "Opening bootloader port on " + device.getDeviceName());
        if (!awaitPermission(context, manager, device)) {
            throw new IOException("USB permission for the bootloader was not granted");
        }
        // CH340 clones reject the stock init #1 (0xEC); the tolerant wrapper used by the
        // rest of the app accepts it, the plain prober driver would throw here
        UsbSerialPort port = CameraUsbDevices.openCh34xPort(manager, device);
        port.setParameters(BOOTLOADER_BAUD, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
        return port;
    }

    /**
     * Port used to send BOOTLOADER_RESET: the identified app session when it is open,
     * otherwise a freshly opened reader port. FlashGBX does not rely on a previous
     * session either — FirmwareUpdater.TryConnect opens the port itself at 2 Mbaud —
     * so a GBFlash whose app-mode firmware probe failed (e.g. wrong probe baud) can
     * still be switched to the bootloader.
     */
    private static UsbSerialPort openResetPort(Context context, UsbManager manager, UsbSerialPort currentPort) throws Exception {
        if (currentPort != null && currentPort.isOpen()) return currentPort;
        for (UsbSerialDriver driver : CameraUsbDevices.findAllDrivers(manager)) {
            UsbDevice device = driver.getDevice();
            if (!CameraUsbDevices.isCandidate(device) || driver.getPorts().isEmpty()) continue;
            if (ReaderProtocols.isCh34x(device.getVendorId(), device.getProductId())) {
                // tolerant CH34x init (clones reject the stock 0xEC init #1), 2 Mbaud
                return openBootloaderPort(context, manager, device);
            }
            if (!awaitPermission(context, manager, device)) {
                throw new IOException("USB permission for the reader was not granted");
            }
            android.hardware.usb.UsbDeviceConnection connection = manager.openDevice(device);
            if (connection == null) continue;
            UsbSerialPort port = driver.getPorts().get(0);
            port.open(connection);
            return port;
        }
        return null;
    }

    /**
     * Flashes the bundled firmware onto the GBFlash attached to the phone.
     * Must be called off the UI thread. Closes {@code currentPort} (the app session
     * is dropped; the reader re-enumerates in bootloader mode and back).
     */
    public static void updateFirmware(Context context, UsbManager manager, UsbSerialPort currentPort,
                                      byte[] firmware, ProgressListener listener) throws Exception {
        Handler main = new Handler(Looper.getMainLooper());
        ProgressListener safe = (message, percent) -> {
            Log.i(TAG, message + (percent >= 0 ? " " + percent + "%" : ""));
            main.post(() -> listener.onProgress(message, percent));
        };

        safe.onProgress("Requesting bootloader mode...", -1);
        UsbSerialPort resetPort = null;
        try {
            resetPort = openResetPort(context, manager, currentPort);
        } catch (Exception e) {
            Log.w(TAG, "Could not open a port for the bootloader reset: " + e.getMessage());
        }
        if (resetPort != null) {
            try {
                // FlashGBX sends the reset at 2 Mbaud (FirmwareUpdater.TryConnect opens the
                // port with baudrate=2000000), even when an app session already exists
                try {
                    resetPort.setParameters(BOOTLOADER_BAUD, 8,
                            UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
                } catch (Exception baudError) {
                    Log.w(TAG, "Could not set 2 Mbaud for the reset: " + baudError.getMessage());
                }
                resetPort.write(new byte[] {(byte) BOOTLOADER_RESET}, READ_TIMEOUT_MS);
                byte[] ack = new byte[1];
                long deadline = System.currentTimeMillis() + READ_TIMEOUT_MS;
                int got = 0;
                while (got == 0 && System.currentTimeMillis() < deadline) {
                    got = resetPort.read(ack, (int) Math.max(1, deadline - System.currentTimeMillis()));
                }
                if (got == 1 && ack[0] == 0x01) {
                    try {
                        resetPort.write(new byte[] {0x01}, READ_TIMEOUT_MS);
                    } catch (IOException ignored) {
                        // the link drops as soon as the bootloader takes over
                    }
                    safe.onProgress("Bootloader mode entered", -1);
                } else {
                    // an interrupted update can leave the reader in bootloader mode already:
                    // no ACK then, but the query below will confirm the bootloader is alive
                    Log.w(TAG, "No bootloader ACK; assuming the reader is already in bootloader mode");
                    safe.onProgress("Reader already in bootloader mode", -1);
                }
            } catch (IOException e) {
                Log.w(TAG, "Bootloader reset write failed: " + e.getMessage());
                safe.onProgress("Reader already in bootloader mode", -1);
            } finally {
                try {
                    resetPort.close();
                } catch (Exception ignored) {
                }
            }
        } else {
            safe.onProgress("No reader port available; assuming bootloader mode", -1);
        }
        Thread.sleep(250);

        safe.onProgress("Waiting for the bootloader...", -1);
        long findDeadline = System.currentTimeMillis() + 10_000;
        List<UsbDevice> devices = new ArrayList<>();
        while (System.currentTimeMillis() < findDeadline && devices.isEmpty()) {
            devices = findCh34xDevices(manager);
            if (devices.isEmpty()) Thread.sleep(100);
        }
        if (devices.isEmpty()) throw new IOException("Bootloader device did not re-enumerate");

        byte[] query = packPacket(1, CMD_QUERY, new byte[0]);
        Log.i(TAG, "Sending bootloader query (0x21)...");
        Packet info = null;
        UsbSerialPort port = null;
        long queryDeadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < queryDeadline && info == null) {
            for (UsbDevice device : devices) {
                if (info != null) break;
                if (System.currentTimeMillis() >= queryDeadline) break;
                try {
                    if (port != null) {
                        try { port.close(); } catch (Exception ignored) { }
                        port = null;
                    }
                    port = openBootloaderPort(context, manager, device);
                    long attemptDeadline = System.currentTimeMillis() + 3_000;
                    while (System.currentTimeMillis() < attemptDeadline && info == null) {
                        port.write(query, READ_TIMEOUT_MS);
                        Thread.sleep(100);
                        purge(port);
                        port.write(query, READ_TIMEOUT_MS);
                        try {
                            Packet response = readPacket(port, 800);
                            if (response.seq == 1 && response.command == CMD_QUERY
                                    && response.payload.length >= 9
                                    && response.payload[1] == 0x00 && response.payload[2] == 0x03) {
                                info = response;
                            } else {
                                Log.w(TAG, "Unexpected query response seq=" + response.seq
                                        + " cmd=0x" + Integer.toHexString(response.command));
                            }
                        } catch (IOException retry) {
                            Log.w(TAG, "Bootloader query retry on " + device.getDeviceName()
                                    + ": " + retry.getMessage());
                            Thread.sleep(100);
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Bootloader port open failed on " + device.getDeviceName()
                            + ": " + e.getMessage());
                }
            }
        }
        if (info == null || port == null) {
            // The try/finally below does not own this port yet: close the
            // connection opened for the query so it does not leak
            if (port != null) {
                try {
                    port.close();
                } catch (IOException ignored) {
                }
            }
            throw new IOException("Bootloader did not answer the query");
        }
        try {
            int pageSize = ((info.payload[7] & 0xFF) << 8) | (info.payload[8] & 0xFF);
            if (pageSize <= 0) throw new IOException("Bootloader reported page size 0");
            Log.i(TAG, "Bootloader ready: pageSize=" + pageSize);

            int numPackets = (firmware.length + pageSize - 1) / pageSize;
            Log.i(TAG, "Query OK: programSize=" + (((info.payload[3] & 0xFF) << 8) | (info.payload[4] & 0xFF))
                    + " pageSize=" + pageSize + " packets=" + numPackets);
            safe.onProgress("Flashing firmware (do not unplug the reader)...", 0);
            int seq = 2;
            int packetIndex = 1;
            int pos = 0;
            while (pos < numPackets) {
                int len = Math.min(pageSize, firmware.length - pos * pageSize);
                byte[] chunk = new byte[len];
                System.arraycopy(firmware, pos * pageSize, chunk, 0, len);
                ByteBuffer payload = ByteBuffer.allocate(4 + len + 2).order(ByteOrder.BIG_ENDIAN);
                payload.putShort((short) packetIndex);
                payload.putShort((short) len);
                payload.put(chunk);
                payload.putShort((short) crc16(chunk));
                port.write(packPacket(seq, CMD_WRITE_PAGE, payload.array()), READ_TIMEOUT_MS);
                Packet response;
                try {
                    response = readPacket(port);
                } catch (IOException e) {
                    if (retryPage(port, seq, packetIndex, payload.array())) {
                        pos++;
                        seq++;
                        packetIndex++;
                        safe.onProgress("Flashing firmware (do not unplug the reader)...",
                                packetIndex * 100 / numPackets);
                        continue;
                    }
                    throw e;
                }
                boolean ok = response.seq == seq && response.command == CMD_WRITE_PAGE
                        && response.payload.length >= 3
                        && ((response.payload[0] & 0xFF) << 8 | (response.payload[1] & 0xFF)) == packetIndex
                        && response.payload[2] == 0x01;
                if (!ok) {
                    if (retryPage(port, seq, packetIndex, payload.array())) {
                        pos++;
                        seq++;
                        packetIndex++;
                        safe.onProgress("Flashing firmware (do not unplug the reader)...",
                                packetIndex * 100 / numPackets);
                        continue;
                    }
                    throw new IOException("Bootloader rejected page " + packetIndex);
                }
                pos++;
                seq++;
                packetIndex++;
                safe.onProgress("Flashing firmware (do not unplug the reader)...",
                        packetIndex * 100 / numPackets);
            }

            int fwCrc = crc16(firmware);
            ByteBuffer fin = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN);
            fin.putShort((short) fwCrc);
            fin.putShort((short) (~fwCrc & 0xFFFF));
            port.write(packPacket(seq, CMD_FINALIZE, fin.array()), READ_TIMEOUT_MS);
            Packet done = readPacket(port);
            if (done.seq != seq || done.command != CMD_FINALIZE
                    || done.payload.length < 1 || done.payload[0] != 0x01) {
                throw new IOException("Firmware finalize was not confirmed");
            }
            safe.onProgress("Firmware update complete", 100);
            Thread.sleep(800);
        } finally {
            try {
                port.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static boolean retryPage(UsbSerialPort port, int seq, int packetIndex, byte[] payload) throws IOException {
        for (int attempt = 0; attempt < MAX_PAGE_RETRIES; attempt++) {
            try {
                Thread.sleep(1000);
                port.write(packPacket(seq, CMD_WRITE_PAGE, payload), READ_TIMEOUT_MS);
                Packet response = readPacket(port);
                if (response.seq == seq && response.command == CMD_WRITE_PAGE
                        && response.payload.length >= 3
                        && ((response.payload[0] & 0xFF) << 8 | (response.payload[1] & 0xFF)) == packetIndex
                        && response.payload[2] == 0x01) {
                    return true;
                }
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private static void purge(UsbSerialPort port) {
        try {
            byte[] trash = new byte[512];
            while (port.read(trash, 50) > 0) {
                // drain
            }
        } catch (IOException ignored) {
        }
    }

    /**
     * Debug-only raw CH340 sweep (adb: am start --es gbcam.action probe): for every
     * candidate reader and a set of bauds, sends the app-mode firmware query (0xA1),
     * the bootloader query (0x21) and the bootloader reset (0xF1), logging every byte
     * received. Used to find out at which baud a given reader/phone combo answers.
     */
    public static void probeReader(Context context, UsbManager manager, ProgressListener listener) {
        Handler main = new Handler(Looper.getMainLooper());
        ProgressListener safe = (message, percent) -> {
            Log.i(TAG, message);
            main.post(() -> listener.onProgress(message, percent));
        };
        int[] bauds = {9600, 57600, 115200, 230400, 460800, 921600, 1000000, 1500000, 2000000};
        List<UsbDevice> devices = findCh34xDevices(manager);
        if (devices.isEmpty()) {
            safe.onProgress("probe: no CH34x device enumerated", -1);
            return;
        }
        for (UsbDevice device : devices) {
            safe.onProgress("probe: sweeping " + device.getDeviceName()
                    + String.format(java.util.Locale.ROOT, " VID=%04X PID=%04X",
                    device.getVendorId(), device.getProductId()), -1);
            for (int baud : bauds) {
                UsbSerialPort port = null;
                try {
                    port = openBootloaderPort(context, manager, device);
                    port.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
                    try {
                        port.setDTR(true);
                        port.setRTS(true);
                    } catch (Exception ignored) {
                    }
                    purge(port);
                    port.write(new byte[] {(byte) 0xA1}, 1000); // app-mode firmware query
                    logRx(safe, port, baud, "0xA1");
                    port.write(packPacket(1, CMD_QUERY, new byte[0]), 1000); // bootloader query
                    logRx(safe, port, baud, "0x21");
                    port.write(new byte[] {(byte) BOOTLOADER_RESET}, 1000); // bootloader reset
                    logRx(safe, port, baud, "0xF1");
                } catch (Exception e) {
                    safe.onProgress("probe " + baud + " on " + device.getDeviceName()
                            + " failed: " + e.getMessage(), -1);
                } finally {
                    if (port != null) {
                        try {
                            port.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
                // a working 0xF1 re-enumerates the device; stop sweeping it
                boolean stillThere = false;
                for (UsbDevice current : findCh34xDevices(manager)) {
                    if (current.getDeviceName().equals(device.getDeviceName())) stillThere = true;
                }
                if (!stillThere) {
                    safe.onProgress("probe: device re-enumerated after 0xF1 at " + baud + " baud", -1);
                    break;
                }
            }
        }
        safe.onProgress("probe: sweep done", -1);
    }

    private static void logRx(ProgressListener safe, UsbSerialPort port, int baud, String label) throws IOException {
        long deadline = System.currentTimeMillis() + 600;
        ByteArrayOutputStream rx = new ByteArrayOutputStream();
        while (System.currentTimeMillis() < deadline) {
            byte[] chunk = new byte[64];
            int n = port.read(chunk, (int) Math.max(1, deadline - System.currentTimeMillis()));
            if (n > 0) rx.write(chunk, 0, n);
        }
        byte[] bytes = rx.toByteArray();
        if (bytes.length == 0) {
            safe.onProgress("probe " + baud + " after " + label + ": no answer", -1);
            return;
        }
        StringBuilder hex = new StringBuilder();
        for (int i = 0; i < bytes.length && i < 64; i++) {
            hex.append(String.format(java.util.Locale.ROOT, "%02X ", bytes[i]));
        }
        safe.onProgress("probe " + baud + " after " + label + ": RX " + bytes.length
                + " byte(s): " + hex, -1);
    }
}
