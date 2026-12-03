package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.*;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.Looper;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@RunWith(AndroidJUnit4.class)
public class PhoneTorchInstrumentedTest {
    @Test
    public void torchTurnsOnAndIsReleasedWhenClosed() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        String rearCamera = null;
        for (String id : manager.getCameraIdList()) {
            CameraCharacteristics properties = manager.getCameraCharacteristics(id);
            if (Boolean.TRUE.equals(properties.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))
                    && Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                    .equals(properties.get(CameraCharacteristics.LENS_FACING))) {
                rearCamera = id;
                break;
            }
        }
        Assume.assumeNotNull(rearCamera);
        final String cameraId = rearCamera;
        CountDownLatch available = new CountDownLatch(1);
        CountDownLatch switchedOn = new CountDownLatch(1);
        CountDownLatch switchedOff = new CountDownLatch(1);
        AtomicBoolean on = new AtomicBoolean();
        AtomicBoolean observedOn = new AtomicBoolean();
        CameraManager.TorchCallback observer = new CameraManager.TorchCallback() {
            @Override
            public void onTorchModeChanged(String id, boolean enabled) {
                if (!cameraId.equals(id)) return;
                if (enabled) observedOn.set(true);
                else if (observedOn.get()) switchedOff.countDown();
            }
        };
        manager.registerTorchCallback(observer, new Handler(Looper.getMainLooper()));
        PhoneTorch torch = new PhoneTorch(context, (isAvailable, enabled) -> {
            if (isAvailable) available.countDown();
            on.set(enabled);
            if (enabled) switchedOn.countDown();
        });
        try {
            assertTrue("Torch should be available", available.await(5, TimeUnit.SECONDS));
            torch.setEnabled(true);
            assertTrue("Torch should turn on", switchedOn.await(5, TimeUnit.SECONDS));
            assertTrue(on.get());
        } finally {
            torch.close();
            try {
                assertTrue("Closing should turn the torch off", switchedOff.await(5, TimeUnit.SECONDS));
            } finally {
                manager.unregisterTorchCallback(observer);
            }
        }
    }
}
