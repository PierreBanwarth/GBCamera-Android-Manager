package com.mraulio.gbcameramanager.gimbal;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;

import com.mraulio.gbcameramanager.telemetry.Telemetry;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Maps the Insta360 Flow 2's Bluetooth HID events to the live camera's
 * capture controls (hardware test 2026-12-29, Fairphone 5 / Android 15 —
 * docs/knowledge/GIMBAL_FLOW2.md): the Shutter sends KEYCODE_VOLUME_DOWN and
 * the zoom wheel sends KEYCODE_ZOOM_IN / KEYCODE_ZOOM_OUT (with auto-repeat
 * on continuous turns). The other gimbal controls never reach Android in
 * system-Bluetooth mode.
 *
 * A command runs only when all of these hold: the setting is enabled
 * (Settings > Live camera), the event comes from the gimbal's input device
 * (name starting with "Flow", so the phone's own volume rocker is never
 * touched), and the live camera fragment has registered its delegate. The
 * Shutter runs the same action as the on-screen shutter button, so in video
 * capture mode it toggles recording. No Bluetooth permission involved: HID
 * key events reach the foreground app through the standard input pipeline.
 */
public final class GimbalInputMapper {

    /** Same tag as the diagnostic: one logcat filter covers everything gimbal. */
    private static final String TAG = "GimbalDiag";
    /** Same preference file as the other live-camera settings. */
    private static final String PREFS = "LiveCamera";
    private static final String PREF_ENABLED = "gimbal_shutter";
    /** The wheel emits up to ~20 repeats per second on a continuous turn. */
    private static final long ZOOM_STEP_MIN_INTERVAL_MS = 150;
    /** Verified device name: "Flow 2 3Y89NB"; covers the other Flow models too. */
    private static final String DEVICE_NAME_PREFIX = "Flow";
    /**
     * Scan code of the Flow 2 button that Android leaves unmapped
     * (KEYCODE_UNKNOWN, verified 2026-12-29 on hardware; probably the
     * Trigger). Mapped to the photo/video capture-mode toggle.
     */
    static final int MODE_TOGGLE_SCAN_CODE = 241;

    /** Implemented by the live camera fragment (UsbSerialFragment). */
    public interface Delegate {
        /** Same action as the on-screen shutter button. */
        void onGimbalShutter();

        /** One zoom-wheel step on the phone camera (no-op on a GB Camera sensor). */
        void onGimbalZoom(boolean zoomIn);

        /** Flip the capture mode between photo and video. */
        void onGimbalTogglePhotoVideo();
    }

    private static volatile Delegate delegate;
    private static volatile Context appContext;
    private static volatile long lastZoomStepMs;

    private GimbalInputMapper() {
    }

    /** Called by the live camera fragment when it starts. */
    public static void setDelegate(Context context, Delegate value) {
        appContext = context != null ? context.getApplicationContext() : null;
        delegate = value;
    }

    /** Only the current registration may clear itself, never a newer one. */
    public static void clearDelegate(Delegate value) {
        if (delegate == value) {
            delegate = null;
            appContext = null;
        }
    }

    /**
     * Hook for {@code Activity.dispatchKeyEvent}, called after the diagnostic
     * hook. Returns true when the event was consumed as a gimbal command.
     */
    public static boolean handleKeyEvent(KeyEvent event) {
        if (event == null) return false;
        int keyCode = event.getKeyCode();
        boolean modeToggle = isModeToggleEvent(keyCode, event.getScanCode());
        if (!isMappedKey(keyCode) && !modeToggle) return false;
        if (!isGimbalDevice(event.getDevice())) return false;
        if (!isEnabled()) return false;
        // The DOWN carries the command; the matching UP is consumed with it
        // so a mapped key never changes the media volume.
        if (event.getAction() == KeyEvent.ACTION_UP) return true;
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        Delegate currentDelegate = delegate;
        if (currentDelegate == null) return false;
        if (modeToggle) {
            // One command per press, like the shutter.
            if (event.getRepeatCount() == 0) {
                currentDelegate.onGimbalTogglePhotoVideo();
                recordCommand("toggle_photo_video");
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            // A single command per press: repeats (unobserved on hardware,
            // but possible on a long press) do not stack captures.
            if (event.getRepeatCount() == 0) {
                currentDelegate.onGimbalShutter();
                recordCommand("shutter");
            }
            return true;
        }
        long now = event.getEventTime();
        if (now - lastZoomStepMs >= ZOOM_STEP_MIN_INTERVAL_MS) {
            lastZoomStepMs = now;
            boolean zoomIn = keyCode == KeyEvent.KEYCODE_ZOOM_IN;
            currentDelegate.onGimbalZoom(zoomIn);
            recordCommand(zoomIn ? "zoom_in" : "zoom_out");
        }
        return true;
    }

    /** The keycodes the Flow 2 emits and the mapper understands (verified). */
    static boolean isMappedKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                || keyCode == KeyEvent.KEYCODE_ZOOM_IN
                || keyCode == KeyEvent.KEYCODE_ZOOM_OUT;
    }

    /** The unmapped Flow 2 button, identified by its verified scan code. */
    static boolean isModeToggleEvent(int keyCode, int scanCode) {
        return keyCode == KeyEvent.KEYCODE_UNKNOWN && scanCode == MODE_TOGGLE_SCAN_CODE;
    }

    static boolean isGimbalDevice(InputDevice device) {
        return device != null && isGimbalDeviceName(device.getName());
    }

    /** Pure name check (JVM-testable): the gimbal's HID device is "Flow ...". */
    static boolean isGimbalDeviceName(String name) {
        return name != null && name.startsWith(DEVICE_NAME_PREFIX);
    }

    private static boolean isEnabled() {
        Context context = appContext;
        if (context == null) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean(PREF_ENABLED, false);
    }

    private static void recordCommand(String command) {
        Log.i(TAG, "gimbal command: " + command);
        JSONObject payload = new JSONObject();
        try {
            payload.put("command", command);
        } catch (JSONException ignored) {
        }
        Telemetry.record("gimbal_command", payload);
    }
}
