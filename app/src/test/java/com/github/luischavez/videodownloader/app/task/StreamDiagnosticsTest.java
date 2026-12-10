package com.github.luischavez.videodownloader.app.task;

import com.github.luischavez.videodownloader.support.FFMPEGTask;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

public class StreamDiagnosticsTest {
    public static void main(String[] args) throws Exception {
        Path folder = Files.createTempDirectory("stream-progress-test-");
        Path video = folder.resolve("sample.mkv"), opus = folder.resolve("sample.opus");
        try {
            com.github.luischavez.videodownloader.Context context = (com.github.luischavez.videodownloader.Context)
                    java.lang.reflect.Proxy.newProxyInstance(StreamDiagnosticsTest.class.getClassLoader(),
                            new Class<?>[]{com.github.luischavez.videodownloader.Context.class}, (p,m,a) -> null);
            AtomicLong clock = new AtomicLong();
            StreamDiagnostics diagnostics = new StreamDiagnostics(clock::get, 180000);
            FFMPEGTask task = new FFMPEGTask(context, null, "unused", Arrays.asList(video.toString(), opus.toString()), folder.toString());
            diagnostics.attemptStarted(); diagnostics.captureStarted(task); diagnostics.attemptFinished();
            if (diagnostics.sample(task) || !"starting".equals(diagnostics.getState())) throw new AssertionError("empty outputs counted as recording");
            clock.set(179999000000L);
            if (diagnostics.sample(task)) throw new AssertionError("premature stall before grace");
            Files.write(video, new byte[]{1}); Files.write(opus, new byte[]{1});
            if (diagnostics.sample(task) || !"recording".equals(diagnostics.getState())) throw new AssertionError("growth not recognized");
            clock.addAndGet(179999000000L);
            if (diagnostics.sample(task)) throw new AssertionError("buffered output prematurely stalled");
            Files.write(video, new byte[]{1, 2});
            diagnostics.sample(task);
            clock.addAndGet(2000000L);
            if (!diagnostics.sample(task)) throw new AssertionError("growing video hid stalled Opus");
            diagnostics.restartingStalledCapture();
            if (!Integer.valueOf(1).equals(diagnostics.snapshot().get("stallRestartCount"))) throw new AssertionError("restart missing");
            diagnostics.failed(new java.io.IOException("Failed https://example.test/live?token=PRIVATE Cookie=PRIVATE"));
            if (diagnostics.snapshot().get("lastError").toString().contains("PRIVATE")) throw new AssertionError("diagnostic leaked secret");
            FFMPEGTask next = new FFMPEGTask(context, null, "unused", opus.toString(), folder.toString());
            diagnostics.captureStarted(next);
            if (diagnostics.sample(next)) throw new AssertionError("new capture inherited old stall timer");
            Map<String,Object> snapshot = diagnostics.snapshot(); snapshot.put("progressState", "tampered");
            if ("tampered".equals(diagnostics.getState())) throw new AssertionError("snapshot changed state");
            System.out.println("StreamDiagnosticsTest passed: grace, growth, dual-output stall, restart, redaction, snapshot isolation");
        } finally { Files.deleteIfExists(video); Files.deleteIfExists(opus); Files.delete(folder); }
    }
}
