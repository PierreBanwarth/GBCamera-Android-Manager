package com.mraulio.gbcameramanager.samba;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.Utils;

import java.io.IOException;

public final class SambaSyncWorker extends Worker {
    public SambaSyncWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        StaticValues.sharedPreferences = context.getSharedPreferences("Preferences", Context.MODE_PRIVATE);
        Utils.configureStorage(context);
        SambaConfigStore.Config config = SambaConfigStore.load(context);
        if (!config.enabled) return Result.success();
        try {
            SambaSyncEngine.Result result = SambaSyncEngine.sync(context, config,
                    (uploaded, skipped, fileName) -> setProgressAsync(new androidx.work.Data.Builder()
                            .putInt("uploaded", uploaded).putInt("skipped", skipped).build()));
            SambaConfigStore.setSyncResult(context, "complete", result.uploaded, result.skipped, null);
            return Result.success();
        } catch (Exception e) {
            String message = e.getMessage();
            if (message == null || message.isEmpty()) message = e.getClass().getSimpleName();
            SambaConfigStore.setSyncResult(context, "failed", 0, 0, message);
            return e instanceof IOException ? Result.retry() : Result.failure();
        }
    }
}