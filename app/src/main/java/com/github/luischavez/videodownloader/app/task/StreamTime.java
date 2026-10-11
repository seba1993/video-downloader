package com.github.luischavez.videodownloader.app.task;

import com.github.luischavez.videodownloader.app.configuration.StreamConfiguration;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

public final class StreamTime {

    private StreamTime() {
    }

    public static ZoneId zone(StreamConfiguration configuration) {
        if (configuration == null) {
            return ZoneId.systemDefault();
        }

        try {
            return ZoneId.of(configuration.getTimeZoneId());
        } catch (DateTimeException ex) {
            return ZoneId.systemDefault();
        }
    }

    public static ZonedDateTime now(StreamConfiguration configuration) {
        return ZonedDateTime.now(zone(configuration));
    }

    public static ZonedDateTime nextDailySplit(StreamConfiguration configuration, Instant now) {
        ZoneId zone = zone(configuration);
        ZonedDateTime localNow = now.atZone(zone);
        LocalDate date = localNow.toLocalDate();
        LocalTime splitAt = configuration == null
                ? LocalTime.MIDNIGHT
                : configuration.getDailySplitAt();
        ZonedDateTime boundary = ZonedDateTime.of(date, splitAt, zone);

        if (!boundary.isAfter(localNow)) {
            boundary = boundary.plusDays(1);
        }

        return boundary;
    }

    public static long millisUntilNextDailySplit(StreamConfiguration configuration, Instant now) {
        return Math.max(1L, Duration.between(now, nextDailySplit(configuration, now).toInstant()).toMillis());
    }

    public static boolean isDailyPaused(StreamConfiguration configuration, Instant now) {
        if (configuration == null || !configuration.isDailyPause()) {
            return false;
        }
        configuration.validateDailyPause();
        LocalDate today = now.atZone(zone(configuration)).toLocalDate();
        // Compare instants, not wall-clock times, so a repeated DST hour does
        // not pause the recording a second time after it has resumed.
        for (int day = -1; day <= 0; day++) {
            LocalDate date = today.plusDays(day);
            Instant start = pauseStart(configuration, date).toInstant();
            Instant end = pauseEnd(configuration, date).toInstant();
            if (!now.isBefore(start) && now.isBefore(end)) {
                return true;
            }
        }
        return false;
    }

    private static ZonedDateTime pauseStart(StreamConfiguration configuration, LocalDate date) {
        return ZonedDateTime.of(date, configuration.getDailyPauseAt(), zone(configuration));
    }

    private static ZonedDateTime pauseEnd(StreamConfiguration configuration, LocalDate date) {
        if (!configuration.getDailyResumeAt().isAfter(configuration.getDailyPauseAt())) {
            date = date.plusDays(1);
        }
        return ZonedDateTime.of(date, configuration.getDailyResumeAt(), zone(configuration));
    }

    public static ZonedDateTime nextDailyPauseBoundary(StreamConfiguration configuration, Instant now) {
        configuration.validateDailyPause();
        LocalDate today = now.atZone(zone(configuration)).toLocalDate();
        ZonedDateTime next = null;
        for (int day = -1; day <= 2; day++) {
            LocalDate date = today.plusDays(day);
            for (ZonedDateTime candidate : new ZonedDateTime[] {
                    pauseStart(configuration, date), pauseEnd(configuration, date) }) {
                if (candidate.toInstant().isAfter(now)
                        && (next == null || candidate.toInstant().isBefore(next.toInstant()))) {
                    next = candidate;
                }
            }
        }
        return next;
    }
}
