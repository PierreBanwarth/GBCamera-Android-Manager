package com.mraulio.gbcameramanager.ui.usbserial;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.Looper;

final class PhoneTorch implements AutoCloseable {
    interface Listener {
        void onStateChanged(boolean available, boolean enabled);
    }

    private final CameraManager manager;
    private final String cameraId;
    private final Listener listener;
    private boolean enabled;
    private boolean requestedOn;
    private boolean closed;
    private final CameraManager.TorchCallback callback = new CameraManager.TorchCallback() {
        @Override
        public void onTorchModeChanged(String id, boolean on) {
            if (!closed && cameraId.equals(id)) {
                enabled = on;
                listener.onStateChanged(true, on);
            }
        }

        @Override
        public void onTorchModeUnavailable(String id) {
            if (!closed && cameraId.equals(id)) {
                enabled = false;
                listener.onStateChanged(false, false);
            }
        }
    };

    PhoneTorch(Context context, Listener listener) throws CameraAccessException {
        manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        this.listener = listener;
        String backCamera = null;
        if (manager != null) {
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics characteristics = manager.getCameraCharacteristics(id);
                Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))
                        && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    backCamera = id;
                    break;
                }
            }
        }
        cameraId = backCamera;
        if (cameraId == null) {
            listener.onStateChanged(false, false);
        } else {
            manager.registerTorchCallback(callback, new Handler(Looper.getMainLooper()));
        }
    }

    void setEnabled(boolean on) throws CameraAccessException {
        if (closed || cameraId == null) throw new IllegalStateException("Phone flash unavailable");
        manager.setTorchMode(cameraId, on);
        requestedOn = on;
    }

    boolean isEnabled() {
        return enabled;
    }

    @Override
    public void close() throws CameraAccessException {
        if (closed) return;
        closed = true;
        if (cameraId != null) {
            try {
                if (requestedOn) manager.setTorchMode(cameraId, false);
            } finally {
                manager.unregisterTorchCallback(callback);
            }
        }
    }
}
