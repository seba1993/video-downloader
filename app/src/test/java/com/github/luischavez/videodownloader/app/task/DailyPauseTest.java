package com.github.luischavez.videodownloader.app.task;

import com.github.luischavez.videodownloader.app.configuration.StreamConfiguration;
import java.io.*;
import java.time.*;

public class DailyPauseTest {
    public static void main(String[] args) throws Exception {
        StreamConfiguration c = new StreamConfiguration();
        equal(false, c.isDailyPause(), "legacy default");
        c.setDailyPause(true);
        c.setTimeZoneId("America/New_York");
        check(c, "2026-10-11T03:59:59Z", false);
        check(c, "2026-10-11T04:00:00Z", true);
        check(c, "2026-10-11T08:59:59Z", true);
        check(c, "2026-10-11T09:00:00Z", false);
        equal(Instant.parse("2026-10-12T04:00:00Z"), StreamTime.nextDailyPauseBoundary(c, Instant.parse("2026-10-11T09:00:00Z")).toInstant(), "next stop");
        c.setTimeZoneId("America/Los_Angeles");
        check(c, "2026-10-11T06:59:59Z", false);
        check(c, "2026-10-11T07:00:00Z", true);
        check(c, "2026-10-11T12:00:00Z", false);
        c.setTimeZoneId("America/New_York");
        c.setDailyPauseAt(LocalTime.of(23, 0));
        c.setDailyResumeAt(LocalTime.of(6, 0));
        check(c, "2026-10-11T03:00:00Z", true);
        check(c, "2026-10-11T09:59:59Z", true);
        check(c, "2026-10-11T10:00:00Z", false);
        c.setDailyPauseAt(LocalTime.MIDNIGHT);
        c.setDailyResumeAt(LocalTime.of(5, 0));
        equal(Instant.parse("2026-03-08T09:00:00Z"), StreamTime.nextDailyPauseBoundary(c, Instant.parse("2026-03-08T05:00:00Z")).toInstant(), "spring DST resume");
        equal(Instant.parse("2026-11-01T10:00:00Z"), StreamTime.nextDailyPauseBoundary(c, Instant.parse("2026-11-01T04:00:00Z")).toInstant(), "autumn DST resume");
        c.setDailyResumeAt(LocalTime.of(2, 30));
        check(c, "2026-03-08T07:29:59Z", true);
        check(c, "2026-03-08T07:30:00Z", false);
        c.setDailyResumeAt(LocalTime.of(1, 30));
        check(c, "2026-11-01T05:29:59Z", true);
        check(c, "2026-11-01T06:15:00Z", false);
        StreamConfiguration copy = new StreamConfiguration(c.uid());
        copy.copy(c);
        equal(c.getDailyResumeAt(), copy.getDailyResumeAt(), "copy resume");
        equal(true, copy.isDailyPause(), "copy pause");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) { out.writeObject(copy); }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            StreamConfiguration restored = (StreamConfiguration) in.readObject();
            equal(true, restored.isDailyPause(), "serialized pause");
            equal(copy.getDailyResumeAt(), restored.getDailyResumeAt(), "serialized resume");
        }
        c.setDailyResumeAt(c.getDailyPauseAt());
        try { c.validateDailyPause(); throw new AssertionError("equal times accepted"); }
        catch (IllegalArgumentException expected) { }
        c.setDailyPause(false);
        check(c, "2026-10-11T04:00:00Z", false);
        System.out.println("DailyPauseTest passed");
    }
    private static void check(StreamConfiguration c, String instant, boolean expected) {
        equal(expected, StreamTime.isDailyPaused(c, Instant.parse(instant)), instant);
    }
    private static void equal(Object expected, Object actual, String label) {
        if (!expected.equals(actual)) throw new AssertionError(label + ": " + expected + " != " + actual);
    }
}
