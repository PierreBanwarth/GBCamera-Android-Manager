package com.mraulio.gbcameramanager.ui.usbserial;

import androidx.media3.common.util.UnstableApi;

/**
 * Camera-first destination over the USB serial screen: auto-opens the live
 * camera view, hides the raw-USB mode selector and sends the stop button back
 * to the gallery. Shares everything else with {@link UsbSerialFragment}.
 */
@UnstableApi // extends UsbSerialFragment, which is media3-unstable
public class CameraFragment extends UsbSerialFragment {

    public CameraFragment() {
        // Required empty constructor: instantiated by the navigation graph.
    }

    @Override
    protected boolean shouldOpenCameraOnStart() {
        return true;
    }

    @Override
    protected boolean isCameraDestination() {
        return true;
    }
}
