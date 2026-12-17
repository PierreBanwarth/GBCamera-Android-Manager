package com.mraulio.gbcameramanager.ui.gallery;

import static com.mraulio.gbcameramanager.gbxcart.GBxCartConstants.BAUDRATE;

import android.content.Context;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.widget.TextView;

import com.mraulio.gbcameramanager.R;
import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;
import com.hoho.android.usbserial.util.SerialInputOutputManager;

import java.math.BigInteger;
import java.util.List;

/**
 * Shared plumbing for the Arduino printer emulator path used by
 * GalleryFragment and MainImageDialog: opens the first available USB serial
 * port and formats incoming bytes as spaced hex for the response TextView.
 */
public final class SerialConnectHelper {

    /** Result of {@link #openFirstSerialPort(Context, TextView, SerialInputOutputManager.Listener)}. */
    public static final class OpenedPort {
        /** No USB serial driver is currently available. */
        public static final int NO_DRIVER = 0;
        /** A driver was found but its device could not be opened. */
        public static final int OPEN_FAILED = 1;
        /** The port was found but opening or configuring it threw. */
        public static final int PORT_ERROR = 2;
        /** Everything succeeded. */
        public static final int OK = 3;

        public final int outcome;
        public final UsbSerialPort port;
        public final UsbDeviceConnection connection;
        public final SerialInputOutputManager ioManager;

        private OpenedPort(int outcome, UsbSerialPort port,
                           UsbDeviceConnection connection, SerialInputOutputManager ioManager) {
            this.outcome = outcome;
            this.port = port;
            this.connection = connection;
            this.ioManager = ioManager;
        }
    }

    /**
     * Opens the first available USB serial driver at BAUDRATE and builds the
     * io manager bound to the given listener. Shows the same toasts and log
     * output as the former in-class implementations.
     */
    public static OpenedPort openFirstSerialPort(Context context, TextView logView,
                                                SerialInputOutputManager.Listener listener) {
        UsbManager manager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        List<UsbSerialDriver> availableDrivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager);
        if (availableDrivers.isEmpty()) {
            // No toast: the caller already reports the failed action with
            // its own message, and the diagnostics log carries the reason.
            if (logView != null) {
                logView.append("\n" + context.getString(R.string.usb_no_reader_none));
            }
            return new OpenedPort(OpenedPort.NO_DRIVER, null, null, null);
        }
        // Open a connection to the first available driver.
        UsbSerialDriver driver = availableDrivers.get(0);
        UsbDeviceConnection connection = manager.openDevice(driver.getDevice());
        if (connection == null) {
            return new OpenedPort(OpenedPort.OPEN_FAILED, null, null, null);
        }

        UsbSerialPort port = driver.getPorts().get(0); // Most devices have just one port (port 0)
        try {
            if (port.isOpen()) port.close();
            port.open(connection);
            port.setParameters(BAUDRATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
        } catch (Exception e) {
            // No toast here either: the raw error goes to the diagnostics
            // log and the caller reports the failed action itself.
            if (logView != null) logView.append(e.toString());
            try { if (port.isOpen()) port.close(); } catch (Exception ignored) {}
            try { connection.close(); } catch (Exception ignored) {}
            return new OpenedPort(OpenedPort.PORT_ERROR, null, null, null);
        }

        return new OpenedPort(OpenedPort.OK, port, connection, new SerialInputOutputManager(port, listener));
    }

    /**
     * Formats raw bytes as upper-case hex, two characters per byte, each byte
     * followed by a space.
     */
    public static String toSpacedHexString(byte[] data) {
        BigInteger bigInt = new BigInteger(1, data);
        String hexString = bigInt.toString(16);
        // Make sure the string is of pair length
        if (hexString.length() % 2 != 0) {
            hexString = "0" + hexString;
        }
        // Format the string in 2 chars blocks
        hexString = String.format("%0" + (hexString.length() + hexString.length() % 2) + "X", new BigInteger(hexString, 16));
        return hexString.replaceAll("..", "$0 ");//To separate with spaces every hex byte
    }

    private SerialConnectHelper() {
    }
}
