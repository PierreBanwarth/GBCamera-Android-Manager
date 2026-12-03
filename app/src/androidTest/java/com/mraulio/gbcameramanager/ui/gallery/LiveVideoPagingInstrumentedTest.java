package com.mraulio.gbcameramanager.ui.gallery;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.mraulio.gbcameramanager.MainActivity;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.gbxcart.LiveVideoEncoder;
import com.mraulio.gbcameramanager.utils.Utils;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@RunWith(AndroidJUnit4.class)
public class LiveVideoPagingInstrumentedTest {
    @Test
    public void olderVideosRemainAccessibleAfterTwelve() throws Exception {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q);
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        File source = File.createTempFile("live-paging-test", ".mp4", context.getCacheDir());
        Bitmap frame = Bitmap.createBitmap(128, 112, Bitmap.Config.ARGB_8888);
        List<Uri> created = new ArrayList<>();
        Activity activity = null;
        try {
            try (LiveVideoEncoder encoder = new LiveVideoEncoder(source, 128, 112)) {
                encoder.addFrame(frame, 0);
                encoder.finish();
            }
            String prefix = "GBCamera_Live_9999_test_" + UUID.randomUUID() + "_";
            for (int i = 0; i < 13; i++) {
                try (FileInputStream input = new FileInputStream(source)) {
                    created.add(Utils.saveLiveVideoToDeviceGallery(context, input, prefix + i + ".mp4").getUri());
                }
            }
            Intent intent = new Intent(context, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            activity = instrumentation.startActivitySync(intent);
            Activity current = activity;
            waitForPage(instrumentation, current, "1 /", 12);
            instrumentation.runOnMainSync(() -> {
                assertTrue(current.findViewById(R.id.btnNextVideos).isEnabled());
                current.findViewById(R.id.btnNextVideos).performClick();
            });
            waitForPage(instrumentation, current, "2 /", -1);
            instrumentation.runOnMainSync(() -> {
                LinearLayout thumbnails = current.findViewById(R.id.liveVideoThumbnails);
                assertTrue(thumbnails.getChildCount() >= 1);
                assertTrue(thumbnails.getChildAt(0).getContentDescription().toString().contains(prefix));
                assertTrue(current.findViewById(R.id.btnPreviousVideos).isEnabled());
                current.findViewById(R.id.btnPreviousVideos).performClick();
            });
            waitForPage(instrumentation, current, "1 /", 12);
        } finally {
            if (activity != null) {
                Activity finished = activity;
                instrumentation.runOnMainSync(finished::finish);
            }
            for (Uri uri : created) context.getContentResolver().delete(uri, null, null);
            assertTrue(source.delete());
            frame.recycle();
        }
    }

    private static void waitForPage(Instrumentation instrumentation, Activity activity,
                                    String prefix, int count) throws Exception {
        long deadline = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < deadline) {
            AtomicBoolean ready = new AtomicBoolean();
            instrumentation.runOnMainSync(() -> {
                TextView page = activity.findViewById(R.id.tvVideoPage);
                LinearLayout thumbnails = activity.findViewById(R.id.liveVideoThumbnails);
                ready.set(page != null && page.getText().toString().startsWith(prefix)
                        && thumbnails != null && (count < 0 || thumbnails.getChildCount() == count));
            });
            if (ready.get()) return;
            Thread.sleep(100);
        }
        fail("Video gallery page did not load: " + prefix);
    }
}
