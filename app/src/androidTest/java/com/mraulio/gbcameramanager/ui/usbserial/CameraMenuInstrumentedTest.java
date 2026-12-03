package com.mraulio.gbcameramanager.ui.usbserial;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbManager;
import android.os.SystemClock;
import android.view.MenuItem;
import android.widget.PopupMenu;

import androidx.navigation.NavController;
import androidx.navigation.NavDestination;
import androidx.navigation.Navigation;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.mraulio.gbcameramanager.MainActivity;
import com.mraulio.gbcameramanager.R;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public class CameraMenuInstrumentedTest {
    @Test
    public void cameraEntryTargetsUsbFragmentWithAutomaticStart() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                PopupMenu menu = new PopupMenu(activity, activity.findViewById(android.R.id.content));
                menu.getMenuInflater().inflate(R.menu.activity_main_drawer, menu.getMenu());
                MenuItem item = menu.getMenu().findItem(R.id.nav_camera);
                assertNotNull(item);
                assertEquals(activity.getString(R.string.menu_camera), item.getTitle());
                assertEquals(R.id.nav_camera, menu.getMenu().getItem(0).getItemId());
                assertEquals(R.id.nav_gallery, menu.getMenu().getItem(1).getItemId());
                NavController controller = Navigation.findNavController(activity, R.id.nav_host_fragment_content_main);
                NavDestination destination = controller.getGraph().findNode(R.id.nav_camera);
                assertNotNull(destination);
                assertNotNull(destination.getArguments().get("openLiveCamera"));
                assertEquals(Boolean.TRUE, destination.getArguments().get("openLiveCamera").getDefaultValue());
                assertNotNull(controller.getGraph().findNode(R.id.nav_usbserial));
            });
        }
    }

    @Test
    public void launcherUsesDetectedReaderAndRestorationKeepsGallery() {
        Context context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean connected = CameraUsbDevices.hasCandidate((UsbManager) context.getSystemService(Context.USB_SERVICE));
        Intent launch = new Intent(context, MainActivity.class).setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(launch)) {
            int expected = connected ? R.id.nav_camera : R.id.nav_gallery;
            long deadline = SystemClock.elapsedRealtime() + 20_000;
            AtomicInteger destination = new AtomicInteger();
            do {
                scenario.onActivity(activity -> {
                    NavController controller = Navigation.findNavController(activity, R.id.nav_host_fragment_content_main);
                    if (MainActivity.doneLoading && controller.getCurrentDestination() != null) {
                        destination.set(controller.getCurrentDestination().getId());
                    }
                });
                if (destination.get() == expected) break;
                SystemClock.sleep(100);
            } while (SystemClock.elapsedRealtime() < deadline);
            assertEquals(expected, destination.get());
            scenario.onActivity(activity -> {
                NavController controller = Navigation.findNavController(activity, R.id.nav_host_fragment_content_main);
                if (controller.getCurrentDestination().getId() != R.id.nav_gallery) {
                    controller.navigate(R.id.nav_gallery);
                }
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                NavController controller = Navigation.findNavController(activity, R.id.nav_host_fragment_content_main);
                assertEquals(R.id.nav_gallery, controller.getCurrentDestination().getId());
            });
        }
    }
}
