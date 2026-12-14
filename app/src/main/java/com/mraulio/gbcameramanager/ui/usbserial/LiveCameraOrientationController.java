package com.mraulio.gbcameramanager.ui.usbserial;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.WindowManager;

/**
 * Keeps the device-locked viewfinder correctly mapped on whatever the display
 * does. The frames themselves are produced in one fixed portrait reference
 * (the scene turns inside the frame as the phone turns, like the sensor bolted
 * to a real Game Boy Camera), so the only display-side rotation is cancelling
 * the UI's own rotation: {@code Display.getRotation()} * 90. With the system
 * rotation lock on the display never rotates and the viewfinder stays bolted
 * to the panel without any adjustment.
 */
final class LiveCameraOrientationController {
    interface Listener {
        /** Called on the main thread with the new content rotation in degrees. */
        void onPreviewRotationChanged(int degrees);
    }

    private final Display display;
    private final DisplayManager displayManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int displayId) {
        }

        @Override
        public void onDisplayRemoved(int displayId) {
        }

        @Override
        public void onDisplayChanged(int displayId) {
            updateRotation();
        }
    };
    private Listener listener;
    private int rotationDegrees;

    LiveCameraOrientationController(Context context) {
        Context appContext = context.getApplicationContext();
        WindowManager windowManager = appContext.getSystemService(WindowManager.class);
        display = windowManager == null ? null : windowManager.getDefaultDisplay();
        displayManager = appContext.getSystemService(DisplayManager.class);
    }

    void start(Listener listener) {
        stop();
        this.listener = listener;
        if (displayManager != null) displayManager.registerDisplayListener(displayListener, handler);
        updateRotation();
    }

    void stop() {
        if (displayManager != null) displayManager.unregisterDisplayListener(displayListener);
        listener = null;
        rotationDegrees = 0;
    }

    int getRotationDegrees() {
        return rotationDegrees;
    }

    private void updateRotation() {
        int displayRotation = display != null ? display.getRotation() : 0;
        int degrees = previewRotation(displayRotation);
        if (degrees == rotationDegrees) return;
        rotationDegrees = degrees;
        Listener current = listener;
        if (current != null) current.onPreviewRotationChanged(degrees);
    }

    /**
     * Content rotation cancelling the display's own rotation
     * ({@link android.view.Display#getRotation()} counts counterclockwise
     * quarter turns from the natural orientation; the drawable applies
     * clockwise degrees on screen).
     */
    static int previewRotation(int displayRotation) {
        return (((displayRotation * 90) % 360) + 360) % 360;
    }
}
