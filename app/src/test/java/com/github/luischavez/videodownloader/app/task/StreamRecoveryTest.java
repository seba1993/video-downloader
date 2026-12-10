package com.github.luischavez.videodownloader.app.task;

import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.app.configuration.StreamConfiguration;
import com.github.luischavez.videodownloader.configuration.ConfigurationManager;
import com.github.luischavez.videodownloader.schedule.ScheduleManager;
import com.github.luischavez.videodownloader.support.*;
import com.github.luischavez.videodownloader.task.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;

public class StreamRecoveryTest {
    @SuppressWarnings("unchecked") static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }
    static class Capture extends FFMPEGTask {
        boolean running;
        Capture(Context context, String folder, String filename) { super(context, null, "unused", filename, folder); }
        @Override public boolean isRunning() { return running; }
        @Override public boolean isFresh() { return false; }
        @Override public void start() { running = true; }
        @Override public void kill() { running = false; }
    }
    public static void main(String[] args) throws Exception {
        Path folder = Files.createTempDirectory("stream-recovery-test-");
        StreamConfiguration config = new StreamConfiguration();
        config.setEnabled(true); config.setAlias("Synthetic"); config.setBaseFileName("Synthetic");
        config.setUrl("https://synthetic.test/live"); config.setType("Audio Opus");
        config.setDestinationPath(folder.toString());
        Map<Class<?>, Object> managers = new HashMap<>();
        Task[] task = new Task[1];
        AtomicInteger resolutions = new AtomicInteger(), starts = new AtomicInteger(), kills = new AtomicInteger();
        AtomicBoolean fail = new AtomicBoolean();
        Context context = proxy(Context.class, (p,m,a) -> {
            if (m.getName().equals("getSystem")) return proxy(com.github.luischavez.videodownloader.system.System.class,
                    (sp,sm,sa) -> sm.getName().equals("getManager") ? managers.get(sa[0]) : null);
            if (m.getName().equals("buildPath")) return folder.toString();
            return null;
        });
        Support support = proxy(Support.class, (p,m,a) -> m.getName().equals("generateTask")
                ? new Capture(context, folder.toString(), folder.resolve("test.opus").toString()) : null);
        managers.put(ConfigurationManager.class, proxy(ConfigurationManager.class, (p,m,a) -> m.getName().equals("find") ? config : null));
        managers.put(ScheduleManager.class, proxy(ScheduleManager.class, (p,m,a) -> null));
        managers.put(TaskManager.class, proxy(TaskManager.class, (p,m,a) -> {
            if (m.getName().equals("get")) return task[0];
            if (m.getName().equals("add")) { task[0] = (Task)a[1]; task[0].start(); starts.incrementAndGet(); }
            if (m.getName().equals("remove")) { task[0].kill(); task[0] = null; kills.incrementAndGet(); }
            return null;
        }));
        managers.put(SupportManager.class, proxy(SupportManager.class, (p,m,a) -> {
            if (m.getName().equals("get")) return support;
            if (m.getName().equals("mediaOrThrow")) {
                resolutions.incrementAndGet();
                if (fail.get()) throw new MediaOfflineException("Synthetic HTTP 403 https://example.test/?token=SECRET");
                return new ArrayList<Media>(Collections.singletonList(new Audio("test", "unused", new Audio.AudioQuality(Quality.Type.HIGH), "aac", true)));
            }
            return null;
        }));
        AtomicLong clock = new AtomicLong();
        StreamDiagnostics diagnostics = new StreamDiagnostics(clock::get, 180000L);
        ScheduleStreamTask schedule = new ScheduleStreamTask(context, config.uid(), diagnostics);
        try {
            schedule.run(); schedule.run();
            if (starts.get() != 1 || resolutions.get() != 1) throw new AssertionError("running capture started twice");
            clock.set(181000000000L); schedule.run();
            if (kills.get() != 1 || task[0] != null) throw new AssertionError("stalled process not stopped");
            fail.set(true);
            try { schedule.run(); throw new AssertionError("expected resolver error"); } catch (MediaOfflineException expected) { }
            String error = diagnostics.snapshot().get("lastError").toString();
            if (!error.contains("403") || error.contains("SECRET")) throw new AssertionError("error not retained/redacted");
            fail.set(false); schedule.run();
            if (starts.get() != 2) throw new AssertionError("did not retry after failure");
            config.setEnabled(false); task[0].kill(); schedule.run();
            if (starts.get() != 2) throw new AssertionError("disabled signal restarted");
            System.out.println("StreamRecoveryTest passed: no duplicates, stalled capture, failure diagnostics, retry, disable");
        } finally { schedule.cancelTimers(); Files.delete(folder); }
    }
}
