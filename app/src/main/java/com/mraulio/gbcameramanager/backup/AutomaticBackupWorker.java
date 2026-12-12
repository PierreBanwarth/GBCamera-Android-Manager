package com.mraulio.gbcameramanager.backup;

import android.content.Context;
import android.util.Log;
import android.os.Build;
import android.content.pm.PackageManager;
import androidx.core.content.ContextCompat;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.mraulio.gbcameramanager.utils.Utils;

import java.io.IOException;

public final class AutomaticBackupWorker extends Worker {
    public AutomaticBackupWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        if (!AutomaticBackupScheduler.preferences(context)
                .getBoolean(AutomaticBackupScheduler.ENABLED, true)) return Result.success();
        if (!hasMediaPermission(context)) {
            // Permanent failure: retrying without the permission would loop forever.
            String message = context.getString(com.mraulio.gbcameramanager.R.string.automatic_backup_permission_needed);
            Log.e("AutomaticBackup", "Automatic database backup skipped: " + message);
            AutomaticBackupScheduler.preferences(context).edit()
                    .putString(AutomaticBackupScheduler.STATUS, message)
                    .apply();
            return Result.failure();
        }
        try {
            Utils.createAutomaticDatabaseBackup(context);
            AutomaticBackupScheduler.preferences(context).edit()
                    .putString(AutomaticBackupScheduler.STATUS, "success")
                    .putInt(AutomaticBackupScheduler.FULL_BACKUP_VERSION, 1)
                    .putLong(AutomaticBackupScheduler.LAST_SUCCESS, System.currentTimeMillis())
                    .apply();
            return Result.success();
        } catch (IOException | RuntimeException error) {
            Log.e("AutomaticBackup", "Automatic database backup failed", error);
            String message = error.getMessage();
            AutomaticBackupScheduler.preferences(context).edit()
                    .putString(AutomaticBackupScheduler.STATUS,
                            message == null ? error.getClass().getSimpleName() : message)
                    .apply();
            return Result.retry();
        }
    }

    private static boolean hasMediaPermission(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                    && ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
        }
        return ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }
}
