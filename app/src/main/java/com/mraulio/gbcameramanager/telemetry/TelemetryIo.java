package com.mraulio.gbcameramanager.telemetry;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Single background thread for the telemetry queue's file I/O, so
 * {@link Telemetry#record} never reads or writes the queue file on the
 * calling (often main) thread. The single thread also keeps events in the
 * exact order they were recorded, and orders the WorkManager flush
 * requests behind the appends that triggered them. The WorkManager drain
 * ({@code TelemetryWorker}) still touches the queue from its own thread;
 * that is safe because every {@link TelemetryQueue} operation is
 * synchronized.
 */
final class TelemetryIo {

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "TelemetryIo");
        thread.setDaemon(true);
        return thread;
    });

    private TelemetryIo() {
    }

    /** Runs the task on the I/O thread, in recording order, without waiting. */
    static void post(Runnable task) {
        EXECUTOR.execute(task);
    }

    /**
     * Runs the task on the I/O thread and waits for it. Used for crash
     * events, which must be on disk before the process dies.
     */
    static void submitAndWait(Runnable task) {
        try {
            EXECUTOR.submit(task).get();
        } catch (ExecutionException ignored) {
            // Telemetry must never disturb the app.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
