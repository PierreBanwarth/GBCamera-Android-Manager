package com.mraulio.gbcameramanager.backup;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.OneTimeWorkRequest;
import androidx.work.ExistingWorkPolicy;

import java.util.concurrent.TimeUnit;

public final class AutomaticBackupScheduler {
    public static final String PREFERENCES = "automatic_database_backup";
    public static final String ENABLED = "enabled";
    public static final String STATUS = "status";
    public static final String LAST_SUCCESS = "last_success";
    public static final String FULL_BACKUP_VERSION = "full_backup_version";
    private static final String WORK = "automatic_database_backup";

    public static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    public static void configure(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(ENABLED, enabled).apply();
        WorkManager work = WorkManager.getInstance(context.getApplicationContext());
        if (!enabled) {
            work.cancelUniqueWork(WORK);
            work.cancelUniqueWork(WORK + "_now");
            return;
        }
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                AutomaticBackupWorker.class, 1, TimeUnit.HOURS).build();
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request);
    }

    public static void backupNow(Context context) {
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniqueWork(
                WORK + "_now", ExistingWorkPolicy.REPLACE,
                new OneTimeWorkRequest.Builder(AutomaticBackupWorker.class).build());
    }

    private AutomaticBackupScheduler() { }
}
