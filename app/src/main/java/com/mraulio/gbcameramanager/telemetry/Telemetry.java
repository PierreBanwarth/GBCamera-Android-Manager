package com.mraulio.gbcameramanager.telemetry;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;

/**
 * Opt-in usage telemetry facade. Static, like {@code DiagnosticSession}:
 * protocol code ({@code GBxCartCommands}) can record events without holding
 * a Context; the application context is captured once in
 * {@code MainActivity.onCreate} via {@link #init(Context)}.
 *
 * Every event is appended to a local JSON-Lines queue (never sent one by
 * one); a WorkManager job flushes batches to the collector
 * ({@code /api/v1/events}, see the gbcamera-telemetry sibling repository). Nothing is
 * recorded before the user accepts the consent dialog, and the queue is
 * wiped when telemetry is turned off.
 */
public final class Telemetry {

    /** Queue cap: oldest events are dropped beyond this. */
    private static final int MAX_QUEUED_EVENTS = 5000;
    /** Flush the queue opportunistically once this many events wait. */
    private static final int FLUSH_THRESHOLD = 20;

    private static Context appContext;
    private static TelemetryQueue queue;

    public static void init(Context context) {
        appContext = context.getApplicationContext();
    }

    public static boolean isEnabled(Context context) {
        return TelemetryPrefs.isEnabled(context);
    }

    /** Enables or disables telemetry; disabling wipes the pending queue. */
    public static void setEnabled(Context context, boolean enabled) {
        TelemetryPrefs.setEnabled(context, enabled);
        if (enabled) {
            //noinspection ResultOfMethodCallIgnored
            TelemetryPrefs.installId(context);
            TelemetryScheduler.configurePeriodic(context);
            TelemetryScheduler.requestFlush(context);
        } else {
            queue(context).clear();
            TelemetryScheduler.cancel(context);
        }
    }

    /** Shows the consent dialog once, on first launch. */
    public static void maybeShowConsent(Context context) {
        if (TelemetryPrefs.consentShown(context)) {
            return;
        }
        TelemetryConsent.show(context, accepted -> {
            TelemetryPrefs.setConsentShown(context);
            setEnabled(context, accepted);
        });
    }

    /**
     * Records an event. Safe to call from any thread and from code without
     * a Context (protocol layer); no-op when telemetry is off or not
     * initialized. {@code payload} may be null. The queue file is written
     * on a single background thread (strict recording order), so this
     * never does disk I/O on the calling thread; only crash events, which
     * must reach the disk before the process dies, are written synchronously.
     */
    public static void record(String name, JSONObject payload) {
        Context context = appContext;
        if (context == null || !TelemetryPrefs.isEnabled(context)) {
            return;
        }
        JSONObject event = new JSONObject();
        try {
            event.put("ts_ms", System.currentTimeMillis());
            event.put("name", name);
            event.put("payload", payload == null ? new JSONObject() : payload);
        } catch (org.json.JSONException ignored) {
            return;
        }
        String line = event.toString();
        Runnable append = () -> {
            TelemetryQueue telemetryQueue = queue(context);
            if (telemetryQueue.size() >= MAX_QUEUED_EVENTS) {
                telemetryQueue.removeFirst(telemetryQueue.size() - MAX_QUEUED_EVENTS + 1);
            }
            telemetryQueue.append(line);
            if (telemetryQueue.size() >= FLUSH_THRESHOLD
                    || "live_camera_failed".equals(name)
                    || "crash".equals(name)) {
                TelemetryScheduler.requestFlush(context);
            }
        };
        if ("crash".equals(name)) {
            TelemetryIo.submitAndWait(append);
        } else {
            TelemetryIo.post(append);
        }
    }

    /** Pending event count, for the Settings status line. */
    public static int pendingCount(Context context) {
        if (!TelemetryPrefs.isEnabled(context)) {
            return 0;
        }
        return queue(context).size();
    }

    /**
     * Requests an opportunistic flush of the pending queue; WorkManager runs
     * it as soon as any network is available. Called when the app
     * goes to the background so light usage does not wait for the flush
     * threshold or the daily periodic flush. No-op when telemetry is off.
     */
    public static void requestFlush(Context context) {
        if (TelemetryPrefs.isEnabled(context)) {
            Context applicationContext = context.getApplicationContext();
            // Posted on the I/O thread so the flush is requested after any
            // event already recorded (queued appends run first there).
            TelemetryIo.post(() -> TelemetryScheduler.requestFlush(applicationContext));
        }
    }

    /** Generates a fresh anonymous install ID. */
    public static void resetInstallId(Context context) {
        if (TelemetryPrefs.isEnabled(context)) {
            //noinspection ResultOfMethodCallIgnored
            TelemetryPrefs.resetInstallId(context);
        }
    }

    static String installId(Context context) {
        return TelemetryPrefs.installId(context);
    }

    /**
     * The anonymous install ID when telemetry is enabled, null otherwise.
     * Lets the diagnostic report link a device model to its telemetry events
     * without ever generating an ID for users who opted out.
     */
    public static String installIdOrNull(Context context) {
        return TelemetryPrefs.isEnabled(context) ? TelemetryPrefs.installId(context) : null;
    }

    static synchronized TelemetryQueue queue(Context context) {
        if (queue == null) {
            File file = new File(context.getApplicationContext().getFilesDir(),
                    "telemetry_queue.jsonl");
            queue = new TelemetryQueue(file);
        }
        return queue;
    }

    private Telemetry() {
    }
}
