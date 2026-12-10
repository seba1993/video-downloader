package com.github.luischavez.videodownloader.schedule;

import com.github.luischavez.videodownloader.Context;
import java.lang.reflect.Proxy;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class ScheduleIsolationTest {
    private static final Context CONTEXT = (Context) Proxy.newProxyInstance(Context.class.getClassLoader(),
            new Class<?>[]{Context.class}, (p, m, a) -> null);

    static class Manager extends DefaultScheduleManager {
        Manager() { super(CONTEXT); }
        void tick() throws Exception { doWork(); }
        void close() { try { stop(); } catch (Exception ignored) { } }
    }
    static class Job extends KeepRunningScheduleTask {
        final CountDownLatch entered = new CountDownLatch(1), gate;
        final AtomicInteger calls = new AtomicInteger();
        volatile boolean recording;
        Job(CountDownLatch gate) { super(CONTEXT); this.gate = gate; }
        @Override protected void doTask() throws Exception {
            calls.incrementAndGet(); entered.countDown();
            if (gate != null) gate.await();
        }
        @Override protected void doDisable() { recording = false; }
        @Override public boolean isRunning() { return recording; }
    }
    private static void await(CountDownLatch latch, String message) throws Exception {
        if (!latch.await(3, TimeUnit.SECONDS)) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        Manager manager = new Manager();
        CountDownLatch release = new CountDownLatch(1);
        try {
            Job slow = new Job(release), fast = new Job(null);
            manager.add(1, new AllTimeSchedule(), slow);
            manager.tick(); await(slow.entered, "slow source not started");
            manager.add(2, new AllTimeSchedule(), fast);
            for (int i = 0; i < 20; i++) manager.tick();
            await(fast.entered, "one source blocked unrelated source");
            if (slow.calls.get() != 1) throw new AssertionError("duplicate concurrent resolution");
            Job replacement = new Job(null);
            manager.remove(1); manager.add(1, new AllTimeSchedule(), replacement);
            manager.tick();
            if (replacement.entered.await(100, TimeUnit.MILLISECONDS)) throw new AssertionError("same UID ran concurrently");
            release.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (replacement.calls.get() == 0 && System.nanoTime() < deadline) { manager.tick(); Thread.sleep(10); }
            await(replacement.entered, "replacement never became eligible");
        } finally { release.countDown(); manager.close(); }

        manager = new Manager(); release = new CountDownLatch(1);
        try {
            Job[] slow = new Job[8];
            for (int i = 0; i < slow.length; i++) { slow[i] = new Job(release); manager.add(i, new AllTimeSchedule(), slow[i]); }
            manager.tick();
            for (Job job : slow) await(job.entered, "source pool not filled");
            Job health = new Job(null); health.recording = true;
            manager.add(20, new AllTimeSchedule(), health);
            Job removed = new Job(null); manager.add(21, new AllTimeSchedule(), removed);
            manager.tick();
            await(health.entered, "source requests blocked health checks");
            manager.remove(21);
            release.countDown();
            Thread.sleep(200);
            if (removed.calls.get() != 0) throw new AssertionError("removed queued schedule executed");
        } finally { release.countDown(); manager.close(); }
        System.out.println("ScheduleIsolationTest passed: isolation, per-UID exclusion, replacement, health lane, stale queue");
    }
}
