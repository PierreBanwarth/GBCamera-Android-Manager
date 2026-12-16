package com.mraulio.gbcameramanager.telemetry;

import android.content.Context;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

/** WorkManager scheduling, following the SambaSyncScheduler pattern. */
public final class TelemetryScheduler {

    private static final String PERIODIC_WORK = "gbcamera_telemetry_periodic_flush";
    private static final String FLUSH_WORK = "gbcamera_telemetry_flush";

    /** Daily safety flush for leftover events (the flush also runs on demand). */
    static void configurePeriodic(Context context) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .build();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                TelemetryWorker.class, 1, TimeUnit.DAYS, 6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build();
        WorkManager.getInstance(context.getApplicationContext())
                .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request);
    }

    /** Flushes the queue as soon as an unmetered network is available. */
    static void requestFlush(Context context) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(TelemetryWorker.class)
                .setConstraints(constraints)
                .build();
        WorkManager.getInstance(context.getApplicationContext())
                .enqueueUniqueWork(FLUSH_WORK, ExistingWorkPolicy.KEEP, request);
    }

    static void cancel(Context context) {
        WorkManager workManager = WorkManager.getInstance(context.getApplicationContext());
        workManager.cancelUniqueWork(PERIODIC_WORK);
        workManager.cancelUniqueWork(FLUSH_WORK);
    }

    private TelemetryScheduler() {
    }
}
