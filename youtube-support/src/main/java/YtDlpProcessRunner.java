import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/** Owns the process tree and temporary directory of one yt-dlp invocation. */
public final class YtDlpProcessRunner {
    private YtDlpProcessRunner() { }

    public static final class Result {
        public final int exitCode;
        public final String output;
        public final String cleanupWarning;
        private Result(int exitCode, String output, String cleanupWarning) {
            this.exitCode = exitCode;
            this.output = output;
            this.cleanupWarning = cleanupWarning;
        }
    }

    public static Result run(List<String> command, File workingDirectory,
                             long timeout, TimeUnit unit) throws Exception {
        Path working = workingDirectory.toPath().toRealPath();
        Path root = working.resolve(".yt-dlp-temp");
        Files.createDirectories(root);
        if (Files.isSymbolicLink(root) || !root.toRealPath().startsWith(working)) {
            throw new IOException("Unsafe yt-dlp temporary root");
        }
        Path temporary = Files.createTempDirectory(root, "run-").toRealPath();
        Process process = null;
        Thread reader = null;
        List<ProcessHandle> descendants = new ArrayList<>();
        StringBuffer output = new StringBuffer();
        StringBuilder cleanupWarning = new StringBuilder();
        int exitCode = -1;
        try {
            ProcessBuilder builder = new ProcessBuilder(command).directory(workingDirectory).redirectErrorStream(true);
            for (String variable : Arrays.asList("TEMP", "TMP", "TMPDIR")) {
                builder.environment().put(variable, temporary.toString());
            }
            process = builder.start();
            final Process startedProcess = process;
            reader = new Thread(() -> {
                try (BufferedReader input = new BufferedReader(new InputStreamReader(startedProcess.getInputStream()))) {
                    String line;
                    while ((line = input.readLine()) != null) output.append(line).append('\n');
                } catch (IOException ex) {
                    output.append("WARNING: yt-dlp output reader closed: ").append(ex.getMessage()).append('\n');
                }
            }, "YouTubeSupport-yt-dlp-output");
            reader.setDaemon(true);
            reader.start();
            if (process.waitFor(timeout, unit)) {
                exitCode = process.exitValue();
            } else {
                output.append("ERROR: yt-dlp timed out after ")
                        .append(unit.toSeconds(timeout)).append(" seconds\n");
            }
        } finally {
            boolean interrupted = Thread.interrupted();
            try {
                if (process != null && process.isAlive()) terminate(process, descendants);
                if (reader != null) {
                    try { reader.join(5000L); }
                    catch (InterruptedException ex) { interrupted = true; }
                    if (reader.isAlive() && process != null) {
                        try { process.getInputStream().close(); } catch (IOException ignored) { }
                        reader.interrupt();
                        try { reader.join(1000L); }
                        catch (InterruptedException ex) { interrupted = true; }
                    }
                }
                if (process != null && !process.isAlive()) {
                    try { process.getOutputStream().close(); } catch (IOException ignored) { }
                    try { process.getErrorStream().close(); } catch (IOException ignored) { }
                    try { process.getInputStream().close(); } catch (IOException ignored) { }
                }
                if ((process == null || !process.isAlive())
                        && descendants.stream().noneMatch(ProcessHandle::isAlive)) {
                    try { deleteOwnedDirectory(root, temporary); }
                    catch (IOException ex) {
                        cleanupWarning.append("yt-dlp temporary cleanup deferred: ").append(temporary);
                    }
                } else {
                    cleanupWarning.append("yt-dlp temporary cleanup deferred; process still running");
                }
            } finally {
                if (interrupted || Thread.interrupted()) Thread.currentThread().interrupt();
            }
        }
        return new Result(exitCode, output.toString(), cleanupWarning.toString());
    }

    private static void terminate(Process parent, List<ProcessHandle> tracked) {
        boolean interrupted = Thread.interrupted();
        try {
            tracked.addAll(parent.descendants().collect(Collectors.toList()));
            // The one-file parent owns PyInstaller cleanup. Stop workers first,
            // and leave the parent alive long enough to remove its _MEI folder.
            List<ProcessHandle> reverse = new ArrayList<>(tracked);
            Collections.reverse(reverse);
            for (ProcessHandle child : reverse) if (child.isAlive()) child.destroy();
            if (!waitFor(parent, 8000L)) {
                tracked.addAll(parent.descendants().collect(Collectors.toList()));
                for (ProcessHandle child : tracked) if (child.isAlive()) child.destroyForcibly();
                parent.destroy();
                if (!waitFor(parent, 2000L)) {
                    parent.destroyForcibly();
                    waitFor(parent, 3000L);
                }
            }
            for (ProcessHandle child : tracked) if (child.isAlive()) child.destroyForcibly();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (tracked.stream().anyMatch(ProcessHandle::isAlive) && System.nanoTime() < deadline) {
                try { Thread.sleep(50L); } catch (InterruptedException ex) { interrupted = true; }
            }
        } finally {
            if (interrupted || Thread.interrupted()) Thread.currentThread().interrupt();
        }
    }

    private static boolean waitFor(Process process, long millis) {
        boolean interrupted = false;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        try {
            while (process.isAlive() && System.nanoTime() < deadline) {
                try { if (process.waitFor(100L, TimeUnit.MILLISECONDS)) return true; }
                catch (InterruptedException ex) { interrupted = true; }
            }
            return !process.isAlive();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private static void deleteOwnedDirectory(Path root, Path directory) throws IOException {
        Path absolute = directory.toAbsolutePath().normalize();
        if (!absolute.getParent().equals(root.toAbsolutePath().normalize())
                || !absolute.getFileName().toString().startsWith("run-")
                || Files.isSymbolicLink(absolute) || !absolute.toRealPath().equals(absolute)) {
            throw new IOException("Unsafe yt-dlp temporary directory");
        }
        Files.walkFileTree(absolute, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (!dir.toRealPath().startsWith(absolute)) throw new IOException("Temporary directory escapes its root");
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path dir, IOException ex) throws IOException {
                if (ex != null) throw ex;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
