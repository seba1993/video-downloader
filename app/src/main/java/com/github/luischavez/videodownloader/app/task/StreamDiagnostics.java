package com.github.luischavez.videodownloader.app.task;

import com.github.luischavez.videodownloader.support.FFMPEGTask;
import com.github.luischavez.videodownloader.task.Task;
import java.io.File;
import java.time.Instant;
import java.util.*;
import java.util.function.LongSupplier;

/** Session-local diagnostics; reading a snapshot never accesses the disk or network. */
public final class StreamDiagnostics {
    private final LongSupplier clock;
    private final long stallNanos;
    private Task observedTask;
    private final Map<File, Long> sizes = new LinkedHashMap<>();
    private final Map<File, Long> changedAt = new LinkedHashMap<>();
    private final Set<File> growing = new HashSet<>();
    private String state = "waiting", lastAttemptAt, lastAttemptFinishedAt, lastError, lastErrorAt, lastProgressAt;
    private int attempts, restarts;
    private boolean resolving;
    private long noProgressMillis;

    public StreamDiagnostics() { this(System::nanoTime, 180000L); }

    StreamDiagnostics(LongSupplier clock, long stallMillis) {
        this.clock = clock;
        this.stallNanos = stallMillis * 1000000L;
    }

    public synchronized void attemptStarted() {
        lastAttemptAt = Instant.now().toString();
        attempts++;
        resolving = true;
        state = "resolving";
    }

    public synchronized void attemptFinished() {
        lastAttemptFinishedAt = Instant.now().toString();
        resolving = false;
        if ("resolving".equals(state)) state = "waiting";
    }

    public synchronized void failed(Throwable error) {
        Throwable cause = error;
        for (int i = 0; i < 10 && cause.getCause() != null && cause.getCause() != cause; i++) cause = cause.getCause();
        failed(error.getClass().getSimpleName() + ": " + error.getMessage()
                + (cause == error ? "" : " (" + cause.getClass().getSimpleName() + ": " + cause.getMessage() + ")"));
    }

    public synchronized void failed(String message) {
        lastError = message.replaceAll("https?://[^\\s<>\"']+", "[URL]")
                .replaceAll("(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]+=*", "Bearer [redacted]")
                .replaceAll("(?i)(authorization|cookie|token|signature|sig|password)\\s*[:=]\\s*[^\\s,;]+", "$1=[redacted]")
                .replaceAll("[\\r\\n]+", " ");
        if (lastError.length() > 600) lastError = lastError.substring(0, 600);
        lastErrorAt = Instant.now().toString();
        state = "error";
    }

    public synchronized void captureStarted(Task task) {
        observedTask = task;
        sizes.clear(); changedAt.clear(); growing.clear();
        noProgressMillis = 0;
        state = task instanceof FFMPEGTask ? "starting" : "unmonitored";
        if (task instanceof FFMPEGTask) {
            FFMPEGTask ff = (FFMPEGTask) task;
            long now = clock.getAsLong();
            for (String name : ff.getFileNames()) {
                File file = new File(name);
                if (!file.isAbsolute()) file = new File(ff.getDestinationPath(), name);
                sizes.put(file, 0L);
                changedAt.put(file, now);
            }
        }
    }

    public synchronized boolean sample(Task task) {
        if (observedTask != task) captureStarted(task);
        if (!(task instanceof FFMPEGTask)) return false;
        long now = clock.getAsLong(), maxIdle = 0;
        boolean stalled = false;
        for (File file : sizes.keySet()) {
            long size = file.isFile() ? file.length() : 0L;
            if (size > sizes.get(file)) {
                changedAt.put(file, now);
                growing.add(file);
                lastProgressAt = Instant.now().toString();
            }
            sizes.put(file, size);
            long idle = now - changedAt.get(file);
            maxIdle = Math.max(maxIdle, idle);
            stalled |= idle >= stallNanos;
        }
        noProgressMillis = maxIdle / 1000000L;
        state = stalled ? "stalled" : growing.size() == sizes.size() ? "recording" : "starting";
        return stalled;
    }

    public synchronized void restartingStalledCapture() {
        failed("No output progress for " + noProgressMillis / 1000L + " seconds; restarting this capture");
        state = "stalled";
        restarts++;
    }

    public synchronized String getState() { return state; }

    public synchronized Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("progressState", state);
        result.put("resolving", resolving);
        result.put("lastAttemptAt", lastAttemptAt);
        result.put("lastAttemptFinishedAt", lastAttemptFinishedAt);
        result.put("attemptCount", attempts);
        result.put("lastError", lastError);
        result.put("lastErrorAt", lastErrorAt);
        result.put("lastProgressAt", lastProgressAt);
        result.put("noProgressMillis", noProgressMillis);
        result.put("stallTimeoutSeconds", stallNanos / 1000000000L);
        result.put("stallRestartCount", restarts);
        Map<String, Long> bytes = new LinkedHashMap<>();
        sizes.forEach((file, size) -> bytes.put(file.getPath(), size));
        result.put("outputBytes", bytes);
        return result;
    }
}
