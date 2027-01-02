package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.MainActivity;
import com.mraulio.gbcameramanager.R;

import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Instrumented flow test for the live camera self-timer: arming a 3 s
 * countdown must disable the white photo trigger for the whole countdown and
 * show the remaining seconds over the preview.
 *
 * DELIVERED BUT NOT RUN here: every method is {@link Ignore}d. The
 * orchestrator decides when connected tests execute; they need an emulator
 * with a camera (the live view falls back to the simulated phone camera when
 * no reader is attached) and the CAMERA permission granted, like
 * LiveCameraProfilesInstrumentedTest. Never run this on the owner's Fairphone:
 * the countdown never reaches expiry in this test (the scenario closes
 * first), but the live view still runs against the real app (AGENTS.md §6).
 */
@RunWith(AndroidJUnit4.class)
public class LiveCameraSelfTimerInstrumentedTest {

    /** Snapshot the LiveCamera store, reset the self-timer key, run, restore. */
    private static void withResetSelfTimerPreference(Runnable body) {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences preferences = context.getSharedPreferences(
                "LiveCamera", Context.MODE_PRIVATE);
        Map<String, ?> snapshot = preferences.getAll();
        preferences.edit().putInt("self_timer_seconds", SelfTimerState.OFF).commit();
        try {
            body.run();
        } finally {
            SharedPreferences.Editor restore = preferences.edit().clear();
            for (Map.Entry<String, ?> entry : snapshot.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof Integer) {
                    restore.putInt(entry.getKey(), (Integer) value);
                } else if (value instanceof Boolean) {
                    restore.putBoolean(entry.getKey(), (Boolean) value);
                } else if (value instanceof String) {
                    restore.putString(entry.getKey(), (String) value);
                } else if (value instanceof Float) {
                    restore.putFloat(entry.getKey(), (Float) value);
                } else if (value instanceof Long) {
                    restore.putLong(entry.getKey(), (Long) value);
                }
            }
            restore.commit();
        }
    }

    /** Polls until the white photo trigger is enabled (frames are flowing). */
    private static void awaitShutterEnabled(ActivityScenario<MainActivity> scenario,
                                            long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        AtomicBoolean enabled = new AtomicBoolean(false);
        do {
            scenario.onActivity(activity -> {
                Button shutter = activity.findViewById(R.id.btnSaveGbxCartLiveCameraFrame);
                enabled.set(shutter != null && shutter.isEnabled());
            });
            if (enabled.get()) return;
            SystemClock.sleep(200);
        } while (SystemClock.elapsedRealtime() < deadline);
    }

    private static int parseRemainingSeconds(CharSequence text) {
        try {
            return Integer.parseInt(text.toString().trim());
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    @Ignore("Needs an emulator with a camera; the orchestrator decides when "
            + "connected tests execute")
    @Test
    public void armedThreeSecondTimerDisablesShutterDuringCountdown() {
        withResetSelfTimerPreference(() -> {
            try (ActivityScenario<MainActivity> scenario =
                         ActivityScenario.launch(MainActivity.class)) {
                // The live view auto-opens on arrival (owner's rule): wait for
                // the simulated camera to deliver its first frames.
                awaitShutterEnabled(scenario, 20_000);

                // Cycle the quick-row duration button to the 3 s setting.
                AtomicBoolean armedThreeSeconds = new AtomicBoolean(false);
                scenario.onActivity(activity -> {
                    ImageButton selfTimerButton = activity.findViewById(R.id.btnLiveCameraSelfTimer);
                    String expected = activity.getString(R.string.live_camera_self_timer_set, 3);
                    for (int i = 0; i < 3
                            && !expected.contentEquals(selfTimerButton.getContentDescription());
                            i++) {
                        selfTimerButton.performClick();
                    }
                    armedThreeSeconds.set(expected.contentEquals(
                            selfTimerButton.getContentDescription()));
                });
                assertTrue("The duration button must cycle OFF -> 3 s -> 10 s",
                        armedThreeSeconds.get());

                // Tap the white photo trigger: a countdown starts instead of an
                // immediate capture.
                scenario.onActivity(activity -> activity
                        .findViewById(R.id.btnSaveGbxCartLiveCameraFrame).performClick());

                AtomicReference<Button> shutterRef = new AtomicReference<>();
                AtomicReference<TextView> overlayRef = new AtomicReference<>();
                scenario.onActivity(activity -> {
                    shutterRef.set(activity.findViewById(R.id.btnSaveGbxCartLiveCameraFrame));
                    overlayRef.set(activity.findViewById(R.id.liveSelfTimerCountdown));
                });
                Button shutter = shutterRef.get();
                TextView overlay = overlayRef.get();
                assertTrue("The trigger must be disabled right after arming",
                        !shutter.isEnabled());
                assertTrue("The countdown overlay must be visible",
                        overlay.getVisibility() == View.VISIBLE);
                int remaining = parseRemainingSeconds(overlay.getText());
                assertTrue("The overlay must show the remaining seconds (got: "
                        + overlay.getText() + ")", remaining > 0 && remaining <= 3);

                // One second into the countdown the trigger must still be
                // locked and the overlay must still count down.
                SystemClock.sleep(1_200);
                AtomicBoolean stillDisabled = new AtomicBoolean(false);
                AtomicBoolean overlayStillVisible = new AtomicBoolean(false);
                scenario.onActivity(activity -> {
                    Button shutterButton = activity.findViewById(
                            R.id.btnSaveGbxCartLiveCameraFrame);
                    stillDisabled.set(!shutterButton.isEnabled());
                    TextView countdown = activity.findViewById(R.id.liveSelfTimerCountdown);
                    overlayStillVisible.set(countdown.getVisibility() == View.VISIBLE);
                });
                assertTrue("The trigger must stay disabled during the whole countdown",
                        stillDisabled.get());
                assertTrue("The countdown overlay must stay visible", overlayStillVisible.get());

                // Closing the scenario stops the live camera and cancels the
                // timer: the countdown never reaches expiry here, so no photo
                // is saved by this test.
            }
        });
    }
}
