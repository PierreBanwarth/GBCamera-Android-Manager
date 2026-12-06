package com.mraulio.gbcameramanager.samba;

import android.content.Context;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

public final class SambaSyncScheduler {
    private static final String PERIODIC_WORK = "gbcamera_samba_periodic_sync";
    private static final String MANUAL_WORK = "gbcamera_samba_manual_sync";

    public static void configure(Context context, boolean enabled) {
        WorkManager workManager = WorkManager.getInstance(context.getApplicationContext());
        if (!enabled) {
            workManager.cancelUniqueWork(PERIODIC_WORK);
            return;
        }
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .build();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                SambaSyncWorker.class, 1, TimeUnit.HOURS, 15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build();
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request);
    }

    public static void syncNow(Context context) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(SambaSyncWorker.class)
                .setConstraints(constraints)
                .build();
        WorkManager.getInstance(context.getApplicationContext())
                .enqueueUniqueWork(MANUAL_WORK, ExistingWorkPolicy.REPLACE, request);
    }

    private SambaSyncScheduler() {
    }
}