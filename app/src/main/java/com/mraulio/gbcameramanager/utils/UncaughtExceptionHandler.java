package com.mraulio.gbcameramanager.utils;

import static com.mraulio.gbcameramanager.utils.StaticValues.dateLocale;
import static com.mraulio.gbcameramanager.utils.Utils.MAIN_FOLDER;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.diagnostics.DiagnosticSession;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class UncaughtExceptionHandler implements Thread.UncaughtExceptionHandler {
    private Context context;

    public UncaughtExceptionHandler(Context context) {
        this.context = context;
    }

    @Override
    public void uncaughtException(Thread thread, Throwable ex) {
        String stackTrace = Log.getStackTraceString(ex);
        DiagnosticSession.recordException("Uncaught " + thread.getName(), ex);
        Log.e("GBCamera Manager", "Unhandled Exception in thread " + thread.getName() + ": " + stackTrace);
        //Saved in internal storage first: it is offered for sharing on the next
        //start, which is the only path when the crash happens at launch.
        CrashReportStore.save(context, thread.getName(), ex);
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("thread", thread.getName());
            telemetryPayload.put("exception", ex.getClass().getName());
        } catch (JSONException ignored) {
        }
        Telemetry.record("crash", telemetryPayload);
        logError(stackTrace);
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                showErrorDialog(context, context.getString(R.string.uncaught_error_message));
            }
        });
    }

    private void showErrorDialog(Context context, String message) {
        try {
            AlertDialog.Builder builder = new AlertDialog.Builder(context);
            builder.setTitle(R.string.uncaught_error_title);
            builder.setMessage(message);
            builder.setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    System.exit(2);
                }
            });
            builder.setCancelable(false);
            builder.show();
        } catch (RuntimeException e) {
            Log.e("GBCamera Manager", "Could not show the crash dialog", e);
        }
    }

    public static void logError(String message) {
        try {
            Date nowDate = new Date();
            SimpleDateFormat sdf = new SimpleDateFormat(dateLocale+" HH:mm:ss", Locale.getDefault());
            String date = sdf.format(nowDate);

            try (BufferedWriter writer = new BufferedWriter(new FileWriter(MAIN_FOLDER + "/error_log.txt", true))) {
            String deviceInfo = "********************************\n";
            deviceInfo += "Date: " + date + "\n";
            deviceInfo += "OS version: " + System.getProperty("os.version") + "\n";
            deviceInfo += "API level: " + Build.VERSION.SDK_INT + "\n";
            deviceInfo += "Manufacturer: " + Build.MANUFACTURER + "\n";
            deviceInfo += "Device: " + Build.DEVICE + "\n";
            deviceInfo += "Model: " + Build.MODEL + "\n";
            deviceInfo += "Product: " + Build.PRODUCT + "\n";
            writer.write(deviceInfo);
            writer.newLine();
            writer.write(message);
            writer.newLine();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

}