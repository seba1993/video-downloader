import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

public class YtDlpProcessRunnerTest {
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("failure")) {
            System.err.println("ERROR: simulated failure");
            System.exit(3);
        }
        if (args.length > 0 && args[0].equals("worker")) {
            Thread.sleep(Long.parseLong(args[1]));
            return;
        }
        if (args.length > 0 && args[0].equals("launcher")) {
            Path extracted = Paths.get(System.getenv("TEMP"), "_MEI-test");
            Files.createDirectories(extracted);
            Files.write(extracted.resolve("fake.dll"), new byte[]{1});
            Process worker = new ProcessBuilder(javaCommand("worker", args[1])).start();
            try { worker.waitFor(); }
            finally {
                Files.delete(extracted.resolve("fake.dll")); Files.delete(extracted);
                Files.write(Paths.get("parent-cleaned.marker"), new byte[]{1});
            }
            return;
        }
        Path work = Files.createTempDirectory("yt-dlp-runner-test-");
        Files.write(work.resolve("unrelated-file.txt"), new byte[]{42});
        Path marker = work.resolve("parent-cleaned.marker");
        YtDlpProcessRunner.Result normal = YtDlpProcessRunner.run(javaCommand("launcher", "100"), work.toFile(), 20, TimeUnit.SECONDS);
        if (normal.exitCode != 0 || !Files.exists(marker)) throw new AssertionError("normal exit failed");
        assertEmpty(work);
        YtDlpProcessRunner.Result failure = YtDlpProcessRunner.run(javaCommand("failure", "0"), work.toFile(), 20, TimeUnit.SECONDS);
        if (failure.exitCode != 3 || !failure.output.contains("simulated failure")) throw new AssertionError("lost error diagnostics");
        assertEmpty(work);
        Files.delete(marker);
        YtDlpProcessRunner.Result timeout = YtDlpProcessRunner.run(javaCommand("launcher", "60000"), work.toFile(), 4, TimeUnit.SECONDS);
        if (timeout.exitCode != -1 || !timeout.output.contains("timed out") || !Files.exists(marker)) {
            throw new AssertionError("timeout killed cleanup parent: " + timeout.output);
        }
        assertEmpty(work);
        try {
            YtDlpProcessRunner.run(Arrays.asList(work.resolve("missing.exe").toString()), work.toFile(), 1, TimeUnit.SECONDS);
            throw new AssertionError("missing executable succeeded");
        } catch (IOException expected) { }
        assertEmpty(work);
        YtDlpProcessRunner.Result fallback = YtDlpProcessRunner.run(javaCommand("worker", "60000"), work.toFile(), 1, TimeUnit.SECONDS);
        if (fallback.exitCode != -1) throw new AssertionError("launcher termination fallback not exercised");
        assertEmpty(work);
        java.util.concurrent.atomic.AtomicReference<Throwable> cancellation = new java.util.concurrent.atomic.AtomicReference<>();
        Thread interruptedCall = new Thread(() -> {
            try {
                YtDlpProcessRunner.run(javaCommand("launcher", "60000"), work.toFile(), 20, TimeUnit.SECONDS);
                cancellation.set(new AssertionError("interrupted call returned normally"));
            } catch (Throwable ex) { cancellation.set(ex); }
        });
        interruptedCall.start();
        Thread.sleep(1500L);
        interruptedCall.interrupt();
        interruptedCall.join(25000L);
        if (interruptedCall.isAlive() || !(cancellation.get() instanceof InterruptedException)) {
            throw new AssertionError("interruption did not terminate the owned process tree");
        }
        assertEmpty(work);
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<YtDlpProcessRunner.Result> slow = executor.submit(() ->
                    YtDlpProcessRunner.run(javaCommand("launcher", "6000"), work.toFile(), 20, TimeUnit.SECONDS));
            java.util.concurrent.Future<YtDlpProcessRunner.Result> fast = executor.submit(() ->
                    YtDlpProcessRunner.run(javaCommand("launcher", "100"), work.toFile(), 20, TimeUnit.SECONDS));
            if (fast.get().exitCode != 0) throw new AssertionError("concurrent fast call failed");
            try (java.util.stream.Stream<Path> entries = Files.list(work.resolve(".yt-dlp-temp"))) {
                if (entries.count() != 1) throw new AssertionError("fast cleanup touched another invocation");
            }
            if (slow.get().exitCode != 0) throw new AssertionError("concurrent slow call failed");
            assertEmpty(work);
        } finally { executor.shutdownNow(); }
        System.out.println("YtDlpProcessRunnerTest passed: normal exit, worker timeout, launch failure, diagnostics, fallback, interruption, concurrent isolation");
    }
    private static List<String> javaCommand(String mode, String delay) {
        return Arrays.asList(Paths.get(System.getProperty("java.home"), "bin", "java.exe").toString(),
                "-cp", absoluteClasspath(), YtDlpProcessRunnerTest.class.getName(), mode, delay);
    }
    private static String absoluteClasspath() {
        String[] entries = System.getProperty("java.class.path").split(java.util.regex.Pattern.quote(File.pathSeparator));
        for (int i = 0; i < entries.length; i++) entries[i] = Paths.get(entries[i]).toAbsolutePath().toString();
        return String.join(File.pathSeparator, entries);
    }
    private static void assertEmpty(Path work) throws IOException {
        if (!Files.exists(work.resolve("unrelated-file.txt"))) throw new AssertionError("cleanup escaped its owned directory");
        try (java.util.stream.Stream<Path> entries = Files.list(work.resolve(".yt-dlp-temp"))) {
            if (entries.findAny().isPresent()) throw new AssertionError("private temporary directory leaked");
        }
    }
}
