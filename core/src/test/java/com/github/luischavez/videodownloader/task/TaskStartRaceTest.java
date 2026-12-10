package com.github.luischavez.videodownloader.task;

import com.github.luischavez.videodownloader.Context;
import java.lang.reflect.Proxy;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class TaskStartRaceTest {
    static class Manager extends DefaultTaskManager {
        Manager(Context context) { super(context); }
        void tick() throws Exception { doWork(); }
    }
    public static void main(String[] args) throws Exception {
        Context context = (Context)Proxy.newProxyInstance(TaskStartRaceTest.class.getClassLoader(), new Class<?>[]{Context.class}, (p,m,a) -> null);
        Manager manager = new Manager(context);
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicInteger starts = new AtomicInteger();
        Task task = (Task)Proxy.newProxyInstance(TaskStartRaceTest.class.getClassLoader(), new Class<?>[]{Task.class}, (p,m,a) -> {
            if (m.getName().equals("hashCode")) return 1;
            if (m.getName().equals("equals")) return p == a[0];
            if (m.getName().equals("isRunning") || m.getName().equals("isFresh")) return false;
            if (m.getName().equals("start")) { starts.incrementAndGet(); entered.countDown(); release.await(); }
            return null;
        });
        Thread starter = new Thread(() -> manager.add(1, task));
        starter.start();
        try {
            if (!entered.await(2, TimeUnit.SECONDS)) throw new AssertionError("start not reached");
            for (int i = 0; i < 20; i++) manager.tick();
            if (manager.get(1) != task || starts.get() != 1) throw new AssertionError("starting task was removed or started twice");
        } finally { release.countDown(); starter.join(2000); }
        manager.tick();
        if (manager.get(1) != null) throw new AssertionError("failed/ended task not removed");
        System.out.println("TaskStartRaceTest passed");
    }
}
