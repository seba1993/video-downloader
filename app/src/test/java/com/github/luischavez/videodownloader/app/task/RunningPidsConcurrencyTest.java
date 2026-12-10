package com.github.luischavez.videodownloader.app.task;

import java.util.*;
import java.util.concurrent.*;

public class RunningPidsConcurrencyTest {
    public static void main(String[] args) throws Exception {
        RunningPids registry = new RunningPids() {
            @Override public synchronized void store() { /* Never touch real PID state. */ }
        };
        ExecutorService workers = Executors.newFixedThreadPool(8);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 500; i++) {
                final long pid = 100000000000L + i;
                futures.add(workers.submit(() -> { registry.add(pid); registry.add(pid); }));
            }
            for (Future<?> future : futures) future.get(3, TimeUnit.SECONDS);
            if (registry.pids().size() != 500) throw new AssertionError("lost or duplicate PID");
            registry.pids().clear();
            if (registry.pids().size() != 500) throw new AssertionError("snapshot modified registry");
            System.out.println("RunningPidsConcurrencyTest passed (in memory only)");
        } finally { workers.shutdownNow(); }
    }
}
