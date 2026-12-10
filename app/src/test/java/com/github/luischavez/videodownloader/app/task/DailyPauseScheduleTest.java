package com.github.luischavez.videodownloader.app.task;

import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.app.configuration.StreamConfiguration;
import com.github.luischavez.videodownloader.configuration.ConfigurationManager;
import com.github.luischavez.videodownloader.schedule.*;
import com.github.luischavez.videodownloader.support.SupportManager;
import com.github.luischavez.videodownloader.task.TaskManager;
import com.github.luischavez.videodownloader.task.Task;
import java.lang.reflect.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public class DailyPauseScheduleTest {
    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler);
    }

    public static void main(String[] args) throws Exception {
        StreamConfiguration c = new StreamConfiguration();
        c.setEnabled(true);
        c.setDailyPause(true);
        c.setTimeZoneId("UTC");
        c.setUrl("https://example.test/live");
        LocalTime now = LocalTime.now(ZoneOffset.UTC);
        c.setDailyPauseAt(now.minusHours(1));
        c.setDailyResumeAt(now.plusHours(1));
        AtomicInteger sourceCalls = new AtomicInteger();
        AtomicInteger removals = new AtomicInteger();
        Task[] currentTask = {proxy(Task.class, (p, m, a) -> m.getName().equals("isRunning") ? true : null)};
        ScheduleManager.ScheduleEntry[] entry = new ScheduleManager.ScheduleEntry[1];
        Map<Class<?>, Object> managers = new HashMap<>();
        managers.put(ConfigurationManager.class, proxy(ConfigurationManager.class,
                (p, m, a) -> m.getName().equals("find") ? c : null));
        managers.put(TaskManager.class, proxy(TaskManager.class, (p, m, a) -> {
            if (m.getName().equals("get")) return currentTask[0];
            if (m.getName().equals("remove")) {
                removals.incrementAndGet();
                currentTask[0] = null;
            }
            return null;
        }));
        managers.put(ScheduleManager.class, proxy(ScheduleManager.class, (p, m, a) -> entry[0]));
        managers.put(SupportManager.class, proxy(SupportManager.class, (p, m, a) -> {
            sourceCalls.incrementAndGet();
            return m.getName().equals("mediaOrThrow") ? Collections.emptyList()
                    : proxy(com.github.luischavez.videodownloader.support.Support.class, (sp, sm, sa) -> null);
        }));
        com.github.luischavez.videodownloader.system.System system = proxy(
                com.github.luischavez.videodownloader.system.System.class,
                (p, m, a) -> m.getName().equals("getManager") ? managers.get(a[0]) : null);
        Context context = proxy(Context.class, (p, m, a) -> m.getName().equals("getSystem") ? system : null);
        ScheduleStreamTask task = new ScheduleStreamTask(context, c.uid());
        entry[0] = new ScheduleManager.ScheduleEntry(new AllTimeSchedule(), task);
        Method boundary = ScheduleStreamTask.class.getDeclaredMethod("onDailyPauseBoundary");
        boundary.setAccessible(true);
        try {
            task.run();
            if (sourceCalls.get() != 0 || removals.get() == 0) throw new AssertionError("pause must stop task without resolving source");
            task.run();
            if (removals.get() != 1) throw new AssertionError("must not remove a missing task repeatedly");
            c.setDailyPauseAt(now.plusHours(1));
            c.setDailyResumeAt(now.plusHours(2));
            boundary.invoke(task);
            if (sourceCalls.get() != 2) throw new AssertionError("resume must resolve source again");
            int previous = sourceCalls.get();
            entry[0] = null;
            boundary.invoke(task);
            if (sourceCalls.get() != previous) throw new AssertionError("replaced schedule resumed");
            c.setEnabled(false);
            task.run();
            if (sourceCalls.get() != previous) throw new AssertionError("disabled schedule resolved source");
        } finally {
            task.cancelTimers();
        }
        System.out.println("DailyPauseScheduleTest passed");
    }
}
