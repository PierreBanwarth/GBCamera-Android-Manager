package com.mraulio.gbcameramanager.gimbal;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.hardware.input.InputManager;
import android.os.Build;
import android.text.method.ScrollingMovementMethod;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.mraulio.gbcameramanager.R;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Diagnostic for external Bluetooth input devices, built for the Insta360
 * Flow 2 compatibility test (owner request, 2026-12). Shipped in every build
 * so the owner's beta-channel update routine can carry it: inert until the
 * user opens the dialog and starts the test mode.
 *
 * While the diagnostic dialog is open and the test mode is running, every key
 * event and generic motion event reaching {@code MainActivity.dispatchKeyEvent}
 * / {@code dispatchGenericMotionEvent} is logged (Logcat tag {@link #TAG} and
 * the on-screen list) and consumed, so a gimbal button can never trigger app
 * navigation or capture during the test. The BACK key closes the diagnostic.
 * When the test mode is off, the handlers return false and the app behaves
 * exactly as before the diagnostic existed.
 *
 * Nothing here is verified against the physical Flow 2 yet: the keycode
 * classification below is a candidate list based on what Bluetooth shutter
 * remotes commonly send (volume up, camera key, enter). The real values must
 * be observed with this screen before any command mapping is implemented.
 */
public final class GimbalInputDiagnostic {

    private static final String TAG = "GimbalDiag";
    private static final int MAX_LOG_LINES = 400;

    /** True only while the user explicitly started the test mode in the dialog. */
    private static volatile boolean running = false;

    private static AlertDialog dialog;
    private static TextView logView;
    private static final ArrayDeque<String> lines = new ArrayDeque<>();

    private GimbalInputDiagnostic() {
    }

    /** Opens the diagnostic dialog (see SettingsFragment for the entry point). */
    public static void show(Activity activity) {
        InputManager inputManager = activity.getSystemService(InputManager.class);

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(activity, 12);
        content.setPadding(padding, padding, padding, 0);

        TextView devicesHeader = new TextView(activity);
        devicesHeader.setText(R.string.gimbal_diag_devices);
        devicesHeader.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(devicesHeader);
        TextView devicesView = new TextView(activity);
        devicesView.setTypeface(Typeface.MONOSPACE);
        devicesView.setTextIsSelectable(true);
        devicesView.setText(deviceListText(inputManager));
        content.addView(devicesView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button refreshButton = new Button(activity);
        refreshButton.setText(R.string.gimbal_diag_refresh_devices);
        refreshButton.setOnClickListener(v ->
                devicesView.setText(deviceListText(inputManager)));
        content.addView(refreshButton);

        Button startStopButton = new Button(activity);
        startStopButton.setText(running
                ? R.string.gimbal_diag_stop : R.string.gimbal_diag_start);
        startStopButton.setOnClickListener(v -> {
            running = !running;
            startStopButton.setText(running
                    ? R.string.gimbal_diag_stop : R.string.gimbal_diag_start);
            appendLine(running ? "Test mode started" : "Test mode stopped");
        });
        content.addView(startStopButton);

        logView = new TextView(activity);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        logView.setMovementMethod(new ScrollingMovementMethod());
        logView.setText(logText());
        ScrollView logScroll = new ScrollView(activity);
        logScroll.addView(logView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(logScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Button clearButton = new Button(activity);
        clearButton.setText(R.string.gimbal_diag_clear);
        clearButton.setOnClickListener(v -> {
            lines.clear();
            if (logView != null) logView.setText("");
            Log.i(TAG, "Log cleared");
        });
        content.addView(clearButton);

        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.gimbal_diag_title)
                .setView(content)
                .setNegativeButton(R.string.cancel, null)
                .create();
        // The dialog is a separate window that would capture key events before
        // MainActivity.dispatchKeyEvent ever sees them. A non-focusable window
        // keeps key and motion input flowing to the activity's window, which
        // is where the diagnostic hook lives.
        if (dialog.getWindow() != null) {
            dialog.getWindow().setFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        dialog.setOnDismissListener(d -> {
            running = false;
            dialog = null;
            logView = null;
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 620));
        }
    }

    /**
     * Hook for {@code Activity.dispatchKeyEvent}. Returns true only while the
     * test mode is running, in which case the event is logged and consumed.
     * BACK closes the diagnostic instead of reaching the normal UI.
     */
    public static boolean dispatchKeyEvent(KeyEvent event) {
        if (!running || event == null) return false;
        // BACK always leaves the diagnostic: closing the dialog also stops the
        // test mode (see the dismiss listener in show()).
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (dialog != null) dialog.dismiss();
            return true;
        }
        appendLine(timeStamp() + " KEY " + keyActionName(event.getAction())
                + " code=" + event.getKeyCode()
                + " " + KeyEvent.keyCodeToString(event.getKeyCode())
                + " scan=" + event.getScanCode()
                + " repeat=" + event.getRepeatCount()
                + " dev=" + deviceLabel(event.getDevice())
                + " src=" + sourceName(event.getSource())
                + " -> " + classifyKey(event.getKeyCode()));
        return true;
    }

    /**
     * Hook for {@code Activity.dispatchGenericMotionEvent} (joystick axes,
     * rotary encoder / zoom wheel scrolls). Same rules as the key hook.
     */
    public static boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (!running || event == null) return false;
        StringBuilder line = new StringBuilder(timeStamp())
                .append(" MOTION ").append(motionActionName(event.getAction()))
                .append(" dev=").append(deviceLabel(event.getDevice()))
                .append(" src=").append(sourceName(event.getSource()));
        InputDevice device = event.getDevice();
        if (device != null && device.getMotionRanges() != null) {
            for (InputDevice.MotionRange range : device.getMotionRanges()) {
                line.append(' ').append(MotionEvent.axisToString(range.getAxis()))
                        .append('=')
                        .append(String.format(Locale.US, "%.2f",
                                event.getAxisValue(range.getAxis())));
            }
        }
        line.append(" -> UNKNOWN (no candidate mapping yet)");
        appendLine(line.toString());
        return true;
    }

    /**
     * Candidate classification of a keycode observed during the Flow 2 test.
     * These are hypotheses, not verified Flow 2 behaviour: they only say what
     * the keycode usually means on Bluetooth shutter remotes.
     */
    static String classifyKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_VOLUME_UP:
                return "CANDIDATE shutter (volume up — classic BT remote shutter)";
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                return "CANDIDATE (volume down)";
            case KeyEvent.KEYCODE_CAMERA:
                return "CANDIDATE shutter (camera key)";
            case KeyEvent.KEYCODE_FOCUS:
                return "CANDIDATE half-press / focus";
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return "CANDIDATE shutter (confirm)";
            case KeyEvent.KEYCODE_HEADSETHOOK:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                return "CANDIDATE video toggle (media play/pause)";
            case KeyEvent.KEYCODE_MEDIA_RECORD:
                return "CANDIDATE video record";
            case KeyEvent.KEYCODE_ZOOM_IN:
            case KeyEvent.KEYCODE_ZOOM_OUT:
                return "CANDIDATE zoom";
            default:
                return "UNKNOWN (no candidate mapping yet)";
        }
    }

    /** Human-readable input device sources (pure int logic, JVM-testable). */
    static String sourceName(int sources) {
        StringBuilder name = new StringBuilder("0x").append(Integer.toHexString(sources)).append('(');
        boolean first = true;
        int[] flags = {
                InputDevice.SOURCE_KEYBOARD,
                InputDevice.SOURCE_DPAD,
                InputDevice.SOURCE_GAMEPAD,
                InputDevice.SOURCE_TOUCHSCREEN,
                InputDevice.SOURCE_MOUSE,
                InputDevice.SOURCE_TOUCHPAD,
                InputDevice.SOURCE_TRACKBALL,
                InputDevice.SOURCE_JOYSTICK,
                InputDevice.SOURCE_ROTARY_ENCODER,
        };
        String[] labels = {
                "keyboard", "dpad", "gamepad", "touchscreen",
                "mouse", "touchpad", "trackball", "joystick", "rotary",
        };
        for (int i = 0; i < flags.length; i++) {
            if ((sources & flags[i]) == flags[i]) {
                if (!first) name.append(',');
                name.append(labels[i]);
                first = false;
            }
        }
        return name.append(')').toString();
    }

    private static String deviceListText(InputManager inputManager) {
        StringBuilder text = new StringBuilder();
        if (inputManager != null) {
            for (int id : inputManager.getInputDeviceIds()) {
                InputDevice device = inputManager.getInputDevice(id);
                if (device == null) continue;
                text.append("id=").append(device.getId())
                        .append(device.isVirtual() ? " [virtual] " : " ")
                        .append('"').append(device.getName()).append('"')
                        .append(" src=").append(sourceName(device.getSources()));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    text.append(" vid=").append(device.getVendorId())
                            .append(" pid=").append(device.getProductId());
                }
                text.append('\n');
            }
        }
        if (text.length() == 0) {
            text.append("(no input devices)\n");
        }
        return text.toString();
    }

    private static String deviceLabel(InputDevice device) {
        if (device == null) return "null";
        return "\"" + device.getName() + "\"(id=" + device.getId() + ")";
    }

    private static String keyActionName(int action) {
        if (action == KeyEvent.ACTION_DOWN) return "DOWN";
        if (action == KeyEvent.ACTION_UP) return "UP";
        return "MULTIPLE(" + action + ")";
    }

    private static String motionActionName(int action) {
        if (action == MotionEvent.ACTION_DOWN) return "DOWN";
        if (action == MotionEvent.ACTION_UP) return "UP";
        if (action == MotionEvent.ACTION_MOVE) return "MOVE";
        if (action == MotionEvent.ACTION_SCROLL) return "SCROLL";
        return "OTHER(" + action + ")";
    }

    private static String timeStamp() {
        return new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
    }

    private static synchronized void appendLine(String line) {
        Log.i(TAG, line);
        while (lines.size() >= MAX_LOG_LINES) {
            lines.removeFirst();
        }
        lines.addLast(line);
        TextView view = logView;
        if (view != null) {
            view.append(line);
            view.append("\n");
        }
    }

    private static String logText() {
        if (lines.isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        List<String> snapshot = new ArrayList<>(lines);
        for (String line : snapshot) {
            text.append(line).append('\n');
        }
        return text.toString();
    }

    private static int dp(Activity activity, int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density);
    }
}
