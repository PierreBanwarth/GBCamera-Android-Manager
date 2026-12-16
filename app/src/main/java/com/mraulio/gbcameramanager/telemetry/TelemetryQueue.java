package com.mraulio.gbcameramanager.telemetry;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * File-backed queue of telemetry events, one JSON object per line
 * (JSON Lines). Pure Java (no Android imports) so it is unit-testable on
 * the JVM. All operations are synchronized; the queue is capped in memory
 * by the caller (see {@link Telemetry}).
 */
public final class TelemetryQueue {

    private final File file;
    private int knownSize = -1;

    public TelemetryQueue(File file) {
        this.file = file;
    }

    /** Appends one event line. Silently drops the event on I/O failure. */
    public synchronized void append(String jsonLine) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            Files.write(file.toPath(), (jsonLine + "\n").getBytes(StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
            if (knownSize >= 0) {
                knownSize++;
            }
        } catch (IOException ignored) {
            // Telemetry must never disturb the app.
        }
    }

    /** Number of queued events (cached after the first count). */
    public synchronized int size() {
        if (knownSize < 0) {
            knownSize = readLines().size();
        }
        return knownSize;
    }

    /** Returns at most {@code max} oldest events, without removing them. */
    public synchronized List<String> takeBatch(int max) {
        List<String> lines = readLines();
        if (lines.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(lines.subList(0, Math.min(max, lines.size())));
    }

    /** Removes the {@code count} oldest events (used after a successful upload). */
    public synchronized void removeFirst(int count) {
        try {
            List<String> lines = readLines();
            if (count <= 0 || lines.isEmpty()) {
                return;
            }
            List<String> remaining = lines.subList(Math.min(count, lines.size()), lines.size());
            Files.write(file.toPath(), remaining, StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                    java.nio.file.StandardOpenOption.WRITE);
            knownSize = remaining.size();
        } catch (IOException ignored) {
            // Keep the queue as-is; the events will be re-sent next time.
        }
    }

    public synchronized void clear() {
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException ignored) {
        }
        knownSize = 0;
    }

    private List<String> readLines() {
        if (!file.isFile()) {
            knownSize = 0;
            return new ArrayList<>();
        }
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            List<String> nonEmpty = new ArrayList<>(lines.size());
            for (String line : lines) {
                if (!line.trim().isEmpty()) {
                    nonEmpty.add(line);
                }
            }
            knownSize = nonEmpty.size();
            return nonEmpty;
        } catch (IOException e) {
            knownSize = 0;
            return new ArrayList<>();
        }
    }
}
