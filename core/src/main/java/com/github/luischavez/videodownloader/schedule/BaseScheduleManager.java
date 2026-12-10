package com.github.luischavez.videodownloader.schedule;

import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.manager.BaseManager;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import com.github.luischavez.videodownloader.manager.ManagerStateException;
import java.util.stream.Collectors;

public abstract class BaseScheduleManager extends BaseManager implements ScheduleManager {

    protected final Map<Long, ScheduleEntry> scheduleMap;
    private final Map<Long, ScheduleWork> inFlight = new ConcurrentHashMap<>();
    private ThreadPoolExecutor sourceWorkers = workers(8, "ScheduleSource");
    private ThreadPoolExecutor controlWorkers = workers(2, "ScheduleControl");

    private static ThreadPoolExecutor workers(int size, String name) {
        return new ThreadPoolExecutor(size, size, 30L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(256), runnable -> {
                    Thread thread = new Thread(runnable, name);
                    thread.setDaemon(true);
                    return thread;
                });
    }

    @Override
    public synchronized void start() throws ManagerStateException {
        if (sourceWorkers.isShutdown()) sourceWorkers = workers(8, "ScheduleSource");
        if (controlWorkers.isShutdown()) controlWorkers = workers(2, "ScheduleControl");
        super.start();
    }

    @Override
    public synchronized void stop() throws ManagerStateException {
        try { super.stop(); }
        finally {
            sourceWorkers.shutdownNow().forEach(r -> ((ScheduleWork) r).release());
            controlWorkers.shutdownNow().forEach(r -> ((ScheduleWork) r).release());
        }
    }

    private void dispatch(Schedule schedule, ScheduleTask task, boolean disable) {
        Long tag = scheduleMap.entrySet().stream().filter(e -> e.getValue().getTask() == task)
                .map(Map.Entry::getKey).findFirst().orElse(null);
        if (tag == null) return;
        boolean control = disable || task.isRunning();
        ScheduleWork work = new ScheduleWork(tag, schedule, task, disable, control);
        if (inFlight.putIfAbsent(tag, work) != null) return;
        ThreadPoolExecutor executor = control ? controlWorkers : sourceWorkers;
        try {
            executor.execute(work);
        } catch (RejectedExecutionException ex) {
            // Leave it eligible for the next scheduler cycle, without blocking this one.
            work.release();
        }
    }

    private final class ScheduleWork implements Runnable {
        private final long tag;
        private final Schedule schedule;
        private final ScheduleTask task;
        private final boolean disable, control;

        private ScheduleWork(long tag, Schedule schedule, ScheduleTask task, boolean disable, boolean control) {
            this.tag = tag; this.schedule = schedule; this.task = task;
            this.disable = disable; this.control = control;
        }

        private void release() { inFlight.remove(tag, this); }

        @Override public void run() {
            String previousName = Thread.currentThread().getName();
            Thread.currentThread().setName(previousName + "-" + tag);
            try {
                ScheduleEntry current = scheduleMap.get(tag);
                if (current == null || current.getTask() != task
                        || disable == schedule.calculateScheduleRange().isValid()) return;
                if (disable) {
                    getListeners(ScheduleListener.class).forEach(l -> l.onScheduleDisabled(schedule, task));
                    task.disable();
                } else {
                    // A process may have ended since this health check was queued.
                    if (control && !task.isRunning()) return;
                    getListeners(ScheduleListener.class).forEach(l -> l.onScheduleTask(schedule, task));
                    task.run();
                }
            } catch (Exception ex) {
                getListeners(ScheduleListener.class).forEach(l -> l.onScheduleException(schedule, task, ex));
            } finally {
                release();
                Thread.currentThread().setName(previousName);
            }
        }
    }

    public BaseScheduleManager(Context context) {
        super(context);

        this.scheduleMap = new ConcurrentHashMap<>();
    }

    @Override
    public void clear() {
        scheduleMap.clear();
    }

    @Override
    public ScheduleEntry get(long tag) {
        return scheduleMap.get(tag);
    }

    @Override
    public void add(long tag, Schedule schedule, ScheduleTask task) {
        scheduleMap.put(tag, new ScheduleEntry(schedule, task));
    }

    @Override
    public ScheduleEntry remove(long tag) {
        return scheduleMap.remove(tag);
    }

    protected Map<Schedule, ScheduleTask> getShouldRunningSchedules() {
        return scheduleMap.entrySet().stream()
                .map(entry -> entry.getValue())
                .filter(scheduleScheduleTaskEntry -> !(scheduleScheduleTaskEntry.getSchedule() instanceof NeverSchedule))
                .filter(scheduleScheduleTaskEntry -> scheduleScheduleTaskEntry.getSchedule().calculateScheduleRange().isValid())
                .filter(scheduleScheduleTaskEntry -> (scheduleScheduleTaskEntry.getTask().getType().equals(ScheduleTask.Type.SINGLE_RUN) && !scheduleScheduleTaskEntry.getTask().wasRun())
                                                     || scheduleScheduleTaskEntry.getTask().getType().equals(ScheduleTask.Type.KEEP_RUNNING))
                //.filter(scheduleScheduleTaskEntry -> !scheduleScheduleTaskEntry.getValue().isRunning())
                .collect(Collectors.toMap(scheduleScheduleTaskEntry -> scheduleScheduleTaskEntry.getSchedule(), scheduleScheduleTaskEntry -> scheduleScheduleTaskEntry.getTask()));
    }

    protected Map<Schedule, ScheduleTask> getShouldNotRunningSchedules() {
        return scheduleMap.entrySet().stream()
                .map(entry -> entry.getValue())
                .filter(scheduleScheduleTaskEntry -> !scheduleScheduleTaskEntry.getSchedule().calculateScheduleRange().isValid())
                //.filter(scheduleScheduleTaskEntry -> scheduleScheduleTaskEntry.getValue().isRunning())
                .collect(Collectors.toMap(scheduleScheduleTaskEntry -> scheduleScheduleTaskEntry.getSchedule(), scheduleScheduleTaskEntry -> scheduleScheduleTaskEntry.getTask()));
    }

    protected void runScheduleTasks(Map<Schedule, ScheduleTask> scheduleTaskMap) {
        Iterator<Map.Entry<Schedule, ScheduleTask>> iterator = scheduleTaskMap.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<Schedule, ScheduleTask> entry = iterator.next();

            final Schedule schedule = entry.getKey();
            final ScheduleTask task = entry.getValue();

            if (task.isRunning() && task.getType() != ScheduleTask.Type.KEEP_RUNNING) continue;
            dispatch(schedule, task, false);
        }
    }

    protected void disableSchedules(Map<Schedule, ScheduleTask> scheduleTaskMap) {
        Iterator<Map.Entry<Schedule, ScheduleTask>> iterator = scheduleTaskMap.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<Schedule, ScheduleTask> entry = iterator.next();

            final Schedule schedule = entry.getKey();
            final ScheduleTask task = entry.getValue();

            if (!task.isRunning()) continue;

            dispatch(schedule, task, true);
        }
    }
}
