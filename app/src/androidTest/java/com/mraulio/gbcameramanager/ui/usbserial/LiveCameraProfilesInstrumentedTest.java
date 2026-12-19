package com.mraulio.gbcameramanager.ui.usbserial;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import androidx.navigation.NavController;
import androidx.navigation.Navigation;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.mraulio.gbcameramanager.MainActivity;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.ui.profiles.ProfileManagerFragment;

import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Map;

/**
 * Instrumented flow test for the magnetic scene selector (wave 3) and the
 * profile manager page: the selector must apply the Neutral built-in when it
 * settles on it and persist the selection; the manager page's "New profile
 * from current settings" must keep the store intact while the name is empty.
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
        Context context = getInstrumentation().getTargetContext();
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

    @Ignore("Wave 3 deliverable, not run: needs an emulator with a camera; "
            + "the orchestrator decides when connected tests execute")
    @Test
    public void neutralProfileAppliesAndPersistsSelection() {
        withClearedProfileStore(() -> {
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                awaitLiveView(scenario);
                LiveCameraProfileStore store = LiveCameraProfileStore.create(
                        getInstrumentation().getTargetContext());
                // First launch: nothing is selected; the strip centers Neutral
                // without applying it.
                assertNull(store.getSelectedId());

                // Recentre the strip on Neutral; the magnetic settle applies
                // the profile through the live view's existing path.
                scenario.onActivity(activity -> {
                    SceneProfileCarouselView carousel =
                            activity.findViewById(R.id.liveSceneProfileCarousel);
                    carousel.selectProfile(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID);
                });
                SystemClock.sleep(2_000);
                assertEquals(LiveCameraProfileStore.BUILTIN_NEUTRAL_ID, store.getSelectedId());
                LiveCameraProfile selected = store.findSelectedProfile("bw");
                assertNotNull(selected);
                assertEquals(LiveCameraProfileStore.BUILTIN_NEUTRAL_NAME, selected.name);
                // Applied sensor defaults: 65.5 ms exposure, calibration gain 4.
                assertEquals(LiveCameraProfile.defaultProfile("Neutral", "bw").encode(),
                        selected.encode());
                SharedPreferences live = getInstrumentation()
                        .getTargetContext().getSharedPreferences("LiveCamera", Context.MODE_PRIVATE);
                assertEquals(0x10000, live.getInt("exposure", -1));
                assertEquals(4, live.getInt("gain", -1));
                assertTrue(live.getBoolean("auto", false));
            }
        });
    }

    @Ignore("Wave 3 deliverable, not run: needs an emulator with a camera; "
            + "the orchestrator decides when connected tests execute")
    @Test
    public void managerPageKeepsTheStoreIntactOnEmptyName() {
        withClearedProfileStore(() -> {
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                awaitLiveView(scenario);
                LiveCameraProfileStore store = LiveCameraProfileStore.create(
                        getInstrumentation().getTargetContext());
                assertTrue(store.getCustoms().isEmpty());

                // Open the profile manager page, then the editor with a
                // snapshot of the current settings.
                scenario.onActivity(activity -> {
                    NavController navController = Navigation.findNavController(
                            activity, R.id.nav_host_fragment_content_main);
                    navController.navigate(R.id.nav_profile_manager);
                });
                SystemClock.sleep(1_000);
                scenario.onActivity(activity -> {
                    ProfileManagerFragment manager = (ProfileManagerFragment)
                            activity.getSupportFragmentManager().findFragmentById(
                                    R.id.nav_host_fragment_content_main)
                                    .getChildFragmentManager().getPrimaryNavigationFragment();
                    manager.requireView().findViewById(R.id.btnProfileNewFromCurrent)
                            .performClick();
                    SystemClock.sleep(300);
                    // The name is still empty: the editor's validation must
                    // keep the store intact.
                    manager.requireView().findViewById(R.id.btnProfileEditorSave)
                            .performClick();
                });
                SystemClock.sleep(1_000);
                assertTrue(store.getCustoms().isEmpty());
                assertNull(store.getSelectedId());
            }
        });
    }
}
