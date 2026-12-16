package com.mraulio.gbcameramanager.telemetry;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.mraulio.gbcameramanager.BuildConfig;
import com.mraulio.gbcameramanager.diagnostics.DiagnosticReportUpload;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Flushes queued telemetry events to the collector in batches. The server
 * caps a batch at 500 events; on success the sent events are removed and,
 * if the queue is still non-empty, the work retries.
 */
public final class TelemetryWorker extends Worker {

    static final int MAX_BATCH_EVENTS = 500;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;

    public TelemetryWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        if (!Telemetry.isEnabled(context)) {
            return Result.success();
        }
        TelemetryQueue queue = Telemetry.queue(context);
        List<String> batch = queue.takeBatch(MAX_BATCH_EVENTS);
        if (batch.isEmpty()) {
            return Result.success();
        }
        String body = buildBatchBody(Telemetry.installId(context),
                BuildConfig.VERSION_NAME, batch);
        try {
            int code = postEvents(body);
            if (code != HttpURLConnection.HTTP_CREATED && code != HttpURLConnection.HTTP_OK) {
                return Result.retry();
            }
            queue.removeFirst(batch.size());
            return queue.size() > 0 ? Result.retry() : Result.success();
        } catch (IOException e) {
            return Result.retry();
        }
    }

    private int postEvents(String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        HttpURLConnection connection = null;
        try {
            URL url = new URL(DiagnosticReportUpload.SERVER_BASE_URL + "/api/v1/events");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setFixedLengthStreamingMode(bytes.length);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Authorization",
                    "Bearer " + DiagnosticReportUpload.INGEST_TOKEN);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
            }
            return connection.getResponseCode();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Builds the batch request body from event lines. Pure string building
     * (no org.json) so it is unit-testable on the JVM; each event line is
     * already a valid JSON object produced by {@link Telemetry#record}.
     */
    static String buildBatchBody(String installId, String appVersion, List<String> eventLines) {
        StringBuilder body = new StringBuilder();
        body.append("{\"install_id\":\"").append(escapeJson(installId))
                .append("\",\"app_version\":\"").append(escapeJson(appVersion))
                .append("\",\"events\":[");
        for (int i = 0; i < eventLines.size(); i++) {
            if (i > 0) {
                body.append(',');
            }
            body.append(eventLines.get(i).trim());
        }
        body.append("]}");
        return body.toString();
    }

    static String escapeJson(String value) {
        StringBuilder escaped = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    escaped.append("\\\"");
                    break;
                case '\\':
                    escaped.append("\\\\");
                    break;
                case '\n':
                    escaped.append("\\n");
                    break;
                case '\r':
                    escaped.append("\\r");
                    break;
                case '\t':
                    escaped.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
            }
        }
        return escaped.toString();
    }
}
