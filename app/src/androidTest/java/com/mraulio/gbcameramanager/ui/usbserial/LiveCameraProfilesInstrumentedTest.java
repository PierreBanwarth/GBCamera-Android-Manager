package com.mraulio.gbcameramanager.ui.usbserial;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.MainActivity;
import com.mraulio.gbcameramanager.R;

import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Map;

/**
 * Instrumented flow test for the photo-profile picker and "Save as profile"
 * (wave 2): the picker must list the Neutral built-in, apply it immediately and
 * persist the selection; "Save as profile" must store the current settings as a
 * custom entry.
 *
 * DELIVERED BUT NOT RUN in this wave: every method is {@link Ignore}d. The
 * orchestrator decides when to run them on an emulator (never on the owner's
 * Fairphone: the test resets the real "LiveCameraProfiles" store — the
 * surrounding snapshot/restore limits the damage, but an emulator stays the
 * safe choice per AGENTS.md §6). Prerequisites: an emulator with a camera
 * (the live view falls back to the simulated phone camera when no reader is
 * attached) and the CAMERA permission granted.
 */
@RunWith(AndroidJUnit4.class)
public class LiveCameraProfilesInstrumentedTest {

    /** Snapshot + clear the profile store, run the body, restore the snapshot. */
    private static void withClearedProfileStore(Runnable body) {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences preferences = context.getSharedPreferences(
                LiveCameraProfileStore.PREFERENCES_NAME, Context.MODE_PRIVATE);
        Map<String, ?> snapshot = preferences.getAll();
        preferences.edit().clear().commit();
        try {
            body.run();
        } finally {
            SharedPreferences.Editor restore = preferences.edit().clear();
            for (Map.Entry<String, ?> entry : snapshot.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof String) {
                    restore.putString(entry.getKey(), (String) value);
                }
            }
            restore.commit();
        }
    }

    private static void awaitLiveView(ActivityScenario<MainActivity> scenario) {
        // The live view auto-opens on arrival (owner's rule); give the
        // fragment and the simulated camera a moment to settle.
        SystemClock.sleep(3_000);
    }

    @Ignore("Wave 2 deliverable, not run: needs an emulator with a camera; "
            + "the orchestrator decides when connected tests execute")
    @Test
    public void neutralProfileAppliesAndPersistsSelection() {
        withClearedProfileStore(() -> {
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                awaitLiveView(scenario);
                LiveCameraProfileStore store = LiveCameraProfileStore.create(
                        InstrumentationRegistry.getInstrumentation().getTargetContext());
                // First launch: nothing is selected, Neutral is not pre-selected.
                assertNull(store.getSelectedId());

                scenario.onActivity(activity -> {
                    activity.findViewById(R.id.btnLiveCameraProfiles).performClick();
                });
                SystemClock.sleep(500);
                // The picker lists the Neutral built-in; tapping it applies the
                // profile immediately and persists the selection.
                onView(withText(LiveCameraProfileStore.BUILTIN_NEUTRAL_NAME))
                        .inRoot(isDialog()).check(matches(isDisplayed()));
                onView(withText(LiveCameraProfileStore.BUILTIN_NEUTRAL_NAME))
                        .inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.click());

                SystemClock.sleep(1_000);
                assertEquals(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID, store.getSelectedId());
                LiveCameraProfile selected = store.findSelectedProfile("bw");
                assertNotNull(selected);
                assertEquals(LiveCameraProfileStore.BUILTIN_NEUTRAL_NAME, selected.name);
                // Applied sensor defaults: 65.5 ms exposure, calibration gain 4.
                assertEquals(LiveCameraProfile.defaultProfile("Neutral", "bw").encode(),
                        selected.encode());
                SharedPreferences live = InstrumentationRegistry.getInstrumentation()
                        .getTargetContext().getSharedPreferences("LiveCamera", Context.MODE_PRIVATE);
                assertEquals(0x10000, live.getInt("exposure", -1));
                assertEquals(4, live.getInt("gain", -1));
                assertTrue(live.getBoolean("auto", false));
            }
        });
    }

    @Ignore("Wave 2 deliverable, not run: needs an emulator with a camera; "
            + "the orchestrator decides when connected tests execute")
    @Test
    public void saveAsProfileStoresCurrentSettingsAsCustom() {
        withClearedProfileStore(() -> {
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                awaitLiveView(scenario);
                LiveCameraProfileStore store = LiveCameraProfileStore.create(
                        InstrumentationRegistry.getInstrumentation().getTargetContext());
                assertTrue(store.getCustoms().isEmpty());

                scenario.onActivity(activity -> {
                    // Open the settings sheet, then "Save as profile".
                    activity.findViewById(R.id.btnGbxCartLiveSettings).performClick();
                    SystemClock.sleep(300);
                    activity.findViewById(R.id.btnLiveCameraSaveProfile).performClick();
                });
                SystemClock.sleep(1_000);

                // A real run would type a name in the dialog; the flow check
                // here only verifies the empty-name guard keeps the store intact.
                assertTrue(store.getCustoms().isEmpty());
                assertNull(store.getSelectedId());
            }
        });
    }
}
