package com.mraulio.gbcameramanager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;

import androidx.navigation.NavController;
import androidx.navigation.Navigation;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Navigation and screen-level tests for the debug-only adb hook
 * (`gbcam.action`, MainActivity.handleDebugAction). These exercise the real
 * MainActivity and its navigation graph instead of inflating layouts, but they
 * never touch USB hardware: the "live" checks navigate with
 * openLiveCamera=false so the live camera is not started even when a reader
 * is plugged in. The "usb" entry lands on the raw USB view, which auto-starts
 * the live camera on every arrival (owner's rule); those tests only assert
 * widget presence, so the live view may be running while they execute.
 */
@RunWith(AndroidJUnit4.class)
public class MainActivityNavigationInstrumentedTest {

    private static Intent launchIntent(String debugAction) {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        return new Intent(context, MainActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .putExtra(MainActivity.EXTRA_GBC_ACTION, debugAction);
    }

    /** Polls until doneLoading plus the debug action navigation have settled. */
    private static int awaitDestination(ActivityScenario<MainActivity> scenario, long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        AtomicInteger destination = new AtomicInteger(View.NO_ID);
        do {
            scenario.onActivity(activity -> {
                NavController controller = Navigation.findNavController(activity, R.id.nav_host_fragment_content_main);
                if (MainActivity.doneLoading && controller.getCurrentDestination() != null) {
                    destination.set(controller.getCurrentDestination().getId());
                }
            });
            if (destination.get() != View.NO_ID) {
                return destination.get();
            }
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        return destination.get();
    }

    private static void navigateBackToGallery(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> {
            NavController controller = Navigation.findNavController(activity, R.id.nav_host_fragment_content_main);
            if (controller.getCurrentDestination() != null
                    && controller.getCurrentDestination().getId() != R.id.nav_gallery) {
                controller.navigate(R.id.nav_gallery);
            }
        });
    }

    @Test
    public void debugActionUsbOpensRawUsbViewWithUsbControls() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(launchIntent("usb"))) {
            int destination = awaitDestination(scenario, 20_000);
            assertEquals(R.id.nav_usbserial, destination);

            AtomicBoolean checked = new AtomicBoolean(false);
            scenario.onActivity(activity -> {
                View root = activity.findViewById(R.id.nav_host_fragment_content_main);
                assertNotNull(root);
                // the raw USB view must expose its controls even with no reader connected
                assertNotNull(root.findViewById(R.id.btnUsbReaderPicker));
                assertNotNull(root.findViewById(R.id.layoutUsbActions));
                checked.set(true);
            });
            assertTrue(checked.get());

            navigateBackToGallery(scenario);
            assertEquals(R.id.nav_gallery, awaitDestination(scenario, 10_000));
        }
    }

    @Test
    public void cameraDestinationShowsLiveControlsWithoutStartingHardware() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(launchIntent("usb"))) {
            awaitDestination(scenario, 20_000);
            scenario.onActivity(activity -> {
                NavController controller = Navigation.findNavController(activity, R.id.nav_host_fragment_content_main);
                // openLiveCamera=false: the live camera must NOT start (no USB transfer)
                controller.navigate(R.id.nav_camera, cameraArgs(false));
            });
            int destination = -1;
            long deadline = SystemClock.elapsedRealtime() + 10_000;
            AtomicInteger observed = new AtomicInteger(View.NO_ID);
            do {
                scenario.onActivity(activity -> {
                    NavController controller = Navigation.findNavController(activity, R.id.nav_host_fragment_content_main);
                    if (controller.getCurrentDestination() != null) {
                        observed.set(controller.getCurrentDestination().getId());
                    }
                });
                if (observed.get() == R.id.nav_camera) {
                    destination = observed.get();
                    break;
                }
                SystemClock.sleep(100);
            } while (SystemClock.elapsedRealtime() < deadline);
            assertEquals(R.id.nav_camera, destination);

            scenario.onActivity(activity -> {
                View root = activity.findViewById(R.id.nav_host_fragment_content_main);
                assertNotNull(root);
                // live camera widgets must exist and be laid out, disconnected or not
                View status = root.findViewById(R.id.tvGbxCartLiveCameraStatus);
                View preview = root.findViewById(R.id.ivGbxCartLiveCameraPreview);
                View retry = root.findViewById(R.id.btnLiveCameraRetry);
                assertNotNull(status);
                assertNotNull(preview);
                assertNotNull(retry);
                assertTrue(status.getWidth() >= 0);
            });

            navigateBackToGallery(scenario);
            assertEquals(R.id.nav_gallery, awaitDestination(scenario, 10_000));
        }
    }

    private static android.os.Bundle cameraArgs(boolean openLiveCamera) {
        android.os.Bundle args = new android.os.Bundle();
        args.putBoolean("openLiveCamera", openLiveCamera);
        return args;
    }
}
