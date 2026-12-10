package com.github.luischavez.videodownloader.app.task;

import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.app.configuration.StreamConfiguration;
import com.github.luischavez.videodownloader.configuration.ConfigurationManager;
import com.github.luischavez.videodownloader.schedule.KeepRunningScheduleTask;
import com.github.luischavez.videodownloader.schedule.ScheduleManager.ScheduleEntry;
import com.github.luischavez.videodownloader.schedule.ScheduleManager;
import com.github.luischavez.videodownloader.support.*;
import com.github.luischavez.videodownloader.task.Task;
import com.github.luischavez.videodownloader.task.TaskManager;

import java.io.File;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class ScheduleStreamTask extends KeepRunningScheduleTask {

    private static final DateTimeFormatter DIRECTORY_FORMATTER = DateTimeFormatter.ofPattern("yyyy'_'MM'_'dd");
    private static final DateTimeFormatter FILE_NAME_FORMATTER = DateTimeFormatter.ofPattern("yyyy'_'MM'_'dd_HH_mm_ss");
    private static final ScheduledExecutorService DAILY_ROTATION_EXECUTOR = Executors.newScheduledThreadPool(4, runnable -> {
        Thread thread = new Thread(runnable, "DailyStreamRotation");
        thread.setDaemon(true);
        return thread;
    });

    private final long tag;
    private final StreamDiagnostics diagnostics;

    public Map<String, Object> diagnosticsSnapshot() { return diagnostics.snapshot(); }
    public String progressState() { return diagnostics.getState(); }
    public void recordTaskFailure(Throwable error) { diagnostics.failed(error); }

    private volatile StreamConfiguration streamConfiguration;
    private volatile Task task;
    private ScheduledFuture<?> dailyRotationFuture;
    private Task dailyRotationTask;
    private String dailyRotationSignature;
    private ScheduledFuture<?> dailyPauseFuture;
    private volatile boolean cancelled;

    public ScheduleStreamTask(Context context, long tag) {
        this(context, tag, new StreamDiagnostics());
    }

    ScheduleStreamTask(Context context, long tag, StreamDiagnostics diagnostics) {
        super(context);

        this.tag = tag;
        this.diagnostics = diagnostics;

        refresh();
        scheduleDailyRotationIfNeeded();
        scheduleDailyPauseIfNeeded();
    }

    public void refresh() {
        streamConfiguration = (StreamConfiguration) getSystem().getManager(ConfigurationManager.class).find(tag);
        task = getSystem().getManager(TaskManager.class).get(tag);
    }

    private boolean isYouTubeStream() {
        return streamConfiguration != null
                && streamConfiguration.getUrl() != null
                && streamConfiguration.getUrl().toLowerCase().contains("youtube.com");
    }

    private boolean usesPreferredVideoQuality() {
        if (streamConfiguration == null || streamConfiguration.getUrl() == null) {
            return false;
        }

        String location = streamConfiguration.getUrl().toLowerCase();
        return isYouTubeStream()
                || location.contains("cnnbrasil.com.br/ao-vivo")
                || location.contains("nbcnews.com/watch")
                || location.contains("cbsnews.com/");
    }

    private String buildDailyRotationSignature() {
        if (streamConfiguration == null) {
            return "";
        }

        return StreamTime.zone(streamConfiguration).getId()
                + "|" + streamConfiguration.getDailySplitAt();
    }

    private synchronized void cancelDailyRotation() {
        if (dailyRotationFuture != null) {
            dailyRotationFuture.cancel(false);
        }

        dailyRotationFuture = null;
        dailyRotationTask = null;
        dailyRotationSignature = null;
    }

    public synchronized void cancelTimers() {
        cancelled = true;
        cancelDailyRotation();
        if (dailyPauseFuture != null) {
            dailyPauseFuture.cancel(false);
            dailyPauseFuture = null;
        }
    }

    private void stopForDailyPause() {
        cancelDailyRotation();
        TaskManager manager = getSystem().getManager(TaskManager.class);
        if (manager.get(tag) != null) {
            manager.remove(tag);
        }
        task = null;
    }

    private synchronized void scheduleDailyPauseIfNeeded() {
        if (streamConfiguration == null || !streamConfiguration.isEnabled()
                || !streamConfiguration.isDailyPause()) {
            if (dailyPauseFuture != null) {
                dailyPauseFuture.cancel(false);
                dailyPauseFuture = null;
            }
            return;
        }
        if (dailyPauseFuture != null && !dailyPauseFuture.isDone()) {
            return;
        }
        Instant now = Instant.now();
        ZonedDateTime boundary = StreamTime.nextDailyPauseBoundary(streamConfiguration, now);
        long delay = Math.max(1L, java.time.Duration.between(now, boundary.toInstant()).toMillis());
        dailyPauseFuture = DAILY_ROTATION_EXECUTOR.schedule(this::onDailyPauseBoundary, delay, TimeUnit.MILLISECONDS);
        debug(ScheduleStreamTask.class, String.format("daily pause boundary tag=%d next=%s", tag, boundary));
    }

    private synchronized void onDailyPauseBoundary() {
        dailyPauseFuture = null;
        ScheduleEntry entry = getSystem().getManager(ScheduleManager.class).get(tag);
        if (entry == null || entry.getTask() != this) {
            return;
        }
        refresh();
        if (streamConfiguration == null || !streamConfiguration.isEnabled()
                || !streamConfiguration.isDailyPause()) {
            return;
        }
        try {
            if (StreamTime.isDailyPaused(streamConfiguration, Instant.now())) {
                stopForDailyPause();
                debug(ScheduleStreamTask.class, "daily pause started tag=" + tag);
            } else if (entry.getSchedule().calculateScheduleRange().isValid()) {
                debug(ScheduleStreamTask.class, "daily pause ended tag=" + tag);
                generateTask();
            }
        } catch (Exception ex) {
            error(ScheduleStreamTask.class, "daily pause transition failed tag=" + tag, ex);
        } finally {
            scheduleDailyPauseIfNeeded();
        }
    }

    private synchronized void scheduleDailyRotationIfNeeded() {
        if (streamConfiguration == null || !streamConfiguration.isDailySplit() || streamConfiguration.isDailyPause()
                || task == null || !task.isRunning()) {
            cancelDailyRotation();
            return;
        }

        String signature = buildDailyRotationSignature();
        if (dailyRotationFuture != null && !dailyRotationFuture.isDone()
                && dailyRotationTask == task
                && signature.equals(dailyRotationSignature)) {
            return;
        }

        cancelDailyRotation();

        Instant now = Instant.now();
        ZonedDateTime nextSplit = StreamTime.nextDailySplit(streamConfiguration, now);
        long delay = StreamTime.millisUntilNextDailySplit(streamConfiguration, now);
        Task expectedTask = task;

        dailyRotationTask = expectedTask;
        dailyRotationSignature = signature;
        dailyRotationFuture = DAILY_ROTATION_EXECUTOR.schedule(
                () -> rotateAtDailyBoundary(expectedTask, signature),
                delay,
                TimeUnit.MILLISECONDS);

        debug(ScheduleStreamTask.class, String.format(
                "daily rotation scheduled tag=%d zone=%s split_at=%s next=%s",
                tag, StreamTime.zone(streamConfiguration).getId(),
                streamConfiguration.getDailySplitAt(), nextSplit));
    }

    private synchronized void rotateAtDailyBoundary(Task expectedTask, String expectedSignature) {
        dailyRotationFuture = null;
        dailyRotationTask = null;
        dailyRotationSignature = null;
        refresh();

        if (streamConfiguration == null || !streamConfiguration.isEnabled()
                || !streamConfiguration.isDailySplit()
                || streamConfiguration.isDailyPause()
                || !expectedSignature.equals(buildDailyRotationSignature())) {
            scheduleDailyRotationIfNeeded();
            return;
        }

        if (task != null && task != expectedTask) {
            scheduleDailyRotationIfNeeded();
            return;
        }

        debug(ScheduleStreamTask.class, String.format(
                "daily rotation started tag=%d alias=%s zone=%s",
                tag, streamConfiguration.getAlias(), StreamTime.zone(streamConfiguration).getId()));

        try {
            if (task == expectedTask) {
                getSystem().getManager(TaskManager.class).remove(tag);
            }
            task = null;
            generateTask();
        } catch (Exception ex) {
            error(ScheduleStreamTask.class,
                    String.format("daily rotation failed tag=%d alias=%s", tag, streamConfiguration.getAlias()),
                    ex);
        }
    }

    private synchronized void generateTask() throws Exception {
        try {
            generateTaskInternal();
        } catch (Exception ex) {
            diagnostics.failed(ex);
            throw ex;
        } finally {
            if (Boolean.TRUE.equals(diagnostics.snapshot().get("resolving"))) diagnostics.attemptFinished();
        }
    }

    private void generateTaskInternal() throws Exception {
        refresh();

        if (cancelled || streamConfiguration == null || !streamConfiguration.isEnabled()) {
            cancelTimers();
            return;
        }

        scheduleDailyPauseIfNeeded();
        if (StreamTime.isDailyPaused(streamConfiguration, Instant.now())) {
            stopForDailyPause();
            return;
        }

        if (task != null) {
            if (task.isRunning() && diagnostics.sample(task)) {
                diagnostics.restartingStalledCapture();
                error(ScheduleStreamTask.class, "capture stalled; restarting tag=" + tag);
                getSystem().getManager(TaskManager.class).remove(tag);
                task = null;
                cancelDailyRotation();
                // Resolve on the next source-worker cycle, not on a control worker.
                return;
            }
            if (task != null && (task.isFresh() || task.isRunning())) {
                scheduleDailyRotationIfNeeded();
                return;
            }
            if (task != null) diagnostics.failed("Capture process exited; resolving again");
        }

        String location = streamConfiguration.getUrl();
        diagnostics.attemptStarted();
        Support support = getSystem().getManager(SupportManager.class).get(location);
        if (support == null) throw new IllegalStateException("No support for this source");
        List<Media> medias = getSystem().getManager(SupportManager.class).mediaOrThrow(location);

        // Resolution may block on a remote site. Re-read the configuration before
        // starting FFmpeg so a disable performed in the meantime takes effect.
        refresh();
        if (cancelled || streamConfiguration == null || !streamConfiguration.isEnabled()
                || StreamTime.isDailyPaused(streamConfiguration, Instant.now())
                || !location.equals(streamConfiguration.getUrl())
                || (task != null && (task.isFresh() || task.isRunning()))) {
            cancelDailyRotation();
            return;
        }

        if (!medias.isEmpty()) {
            final ZonedDateTime currentTime = StreamTime.now(streamConfiguration);

            String destinationPath = streamConfiguration.getDestinationPath();
            String alias = streamConfiguration.getAlias();
            destinationPath = buildPath(destinationPath, currentTime.format(DIRECTORY_FORMATTER), alias);

            File destinationFolderFile = new File(destinationPath);
            java.nio.file.Files.createDirectories(destinationFolderFile.toPath());

            if (streamConfiguration.getConcatenationPath() != null && !streamConfiguration.getConcatenationPath().isEmpty()) {
                File concatenationFolderFile = new File(streamConfiguration.getDestinationPath());

                if (!concatenationFolderFile.exists()) concatenationFolderFile.mkdirs();
            }

            // Keep the legacy ordering for ties and sources without resolution metadata.
            medias.sort(Comparable::compareTo);
            Media selectedMedia = selectPreferredMedia(medias);

            String baseFileName = streamConfiguration.getBaseFileName() + "_" + currentTime.format(FILE_NAME_FORMATTER);

            Map<String, Object> taskParameters = new HashMap<>();
            taskParameters.put("base_file_name", baseFileName);
            taskParameters.put("destination_path", destinationPath);
            taskParameters.put("output_type", streamConfiguration.getType());

            if (streamConfiguration.isDailySplit() || streamConfiguration.isDailyPause()) {
                Instant now = Instant.now();
                long millisUntilSplit = streamConfiguration.isDailyPause()
                        ? java.time.Duration.between(now, StreamTime.nextDailyPauseBoundary(streamConfiguration, now).toInstant()).toMillis()
                        : StreamTime.millisUntilNextDailySplit(streamConfiguration, now);
                long secondsUntilSplit = Math.max(1L, (millisUntilSplit + 999L) / 1_000L);
                taskParameters.put("max_duration_seconds", secondsUntilSplit);
            }

            Task generatedTask = support.generateTask(location, selectedMedia, taskParameters);

            refresh();
            if (cancelled || streamConfiguration == null || !streamConfiguration.isEnabled()
                    || StreamTime.isDailyPaused(streamConfiguration, Instant.now())
                    || !location.equals(streamConfiguration.getUrl())
                    || (task != null && (task.isFresh() || task.isRunning()))) {
                cancelDailyRotation();
                return;
            }

            task = generatedTask;
            getSystem().getManager(TaskManager.class).add(tag, task);
            if (!task.isRunning()) {
                if (!"error".equals(diagnostics.getState())) diagnostics.failed("Capture process failed to start; check task error log");
            } else {
                diagnostics.captureStarted(task);
                diagnostics.sample(task);
            }
            scheduleDailyRotationIfNeeded();
        } else {
            diagnostics.failed("Source resolution returned no live media variants");
        }
    }

    @Override
    protected void doTask() throws Exception {
        generateTask();
    }

    @Override
    protected synchronized void doDisable() throws Exception {
        cancelTimers();
        if (task != null) {
            task.kill();
        }
    }

    private Media selectPreferredMedia(List<Media> medias) {
        if (medias == null || medias.isEmpty()) {
            return null;
        }

        StreamConfiguration configuration = streamConfiguration;
        int preferredQuality = configuration != null ? configuration.getPreferredQuality() : 0;
        String type = configuration != null ? configuration.getType() : null;
        if (preferredQuality > 0 && ("Video".equalsIgnoreCase(type) || "Video + Audio Opus".equalsIgnoreCase(type))) {
            return selectVideoHeight(medias, preferredQuality);
        }

        if (usesPreferredVideoQuality()) {
            Media exactMedia = medias.stream()
                    .filter(media -> media instanceof Video && media.getQuality() instanceof Video.VideoQuality)
                    .filter(media -> Video.VideoQuality.class.cast(media.getQuality()).getHeight() == preferredQuality)
                    .findFirst()
                    .orElse(null);

            if (exactMedia != null) {
                return exactMedia;
            }

            Media preferredMedia = medias.stream()
                    .filter(media -> media instanceof Video && media.getQuality() instanceof Video.VideoQuality)
                    .filter(media -> Video.VideoQuality.class.cast(media.getQuality()).getHeight() >= preferredQuality)
                    .findFirst()
                    .orElse(null);

            if (preferredMedia != null) {
                return preferredMedia;
            }

            Media fallbackMedia = medias.stream()
                    .filter(media -> media instanceof Video && media.getQuality() instanceof Video.VideoQuality)
                    .reduce((first, second) -> second)
                    .orElse(null);

            if (fallbackMedia != null) {
                return fallbackMedia;
            }
        }

        return medias.get(0);
    }

    static Media selectVideoHeight(List<Media> medias, int preferredHeight) {
        Media atOrAbove = null;
        Media below = null;
        Media unknownVideo = null;
        int aboveHeight = Integer.MAX_VALUE;
        int belowHeight = 0;
        for (Media media : medias) {
            if (!(media instanceof Video)) continue;
            int height = media.getQuality() instanceof Video.VideoQuality
                    ? ((Video.VideoQuality) media.getQuality()).getHeight() : 0;
            if (height == preferredHeight) return media;
            if (height > preferredHeight && (atOrAbove == null || height < aboveHeight)) {
                atOrAbove = media;
                aboveHeight = height;
            } else if (height > belowHeight && height < preferredHeight) {
                below = media;
                belowHeight = height;
            } else if (height <= 0 && unknownVideo == null) {
                unknownVideo = media;
            }
        }
        if (atOrAbove != null) return atOrAbove;
        if (below != null) return below;
        return unknownVideo != null ? unknownVideo : medias.get(0);
    }

    @Override
    public boolean isRunning() {
        return task != null && task.isRunning();
    }
}
