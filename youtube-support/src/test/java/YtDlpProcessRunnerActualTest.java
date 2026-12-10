import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Run manually against the bundled exe, with the downloader closed. */
public class YtDlpProcessRunnerActualTest {
    public static void main(String[] args) throws Exception {
        Path working = Paths.get(args[0]).toRealPath();
        String executable = working.resolve("yt-dlp.exe").toString();
        YtDlpProcessRunner.Result version = YtDlpProcessRunner.run(
                Arrays.asList(executable, "--ignore-config", "--version"), working.toFile(), 20, TimeUnit.SECONDS);
        if (version.exitCode != 0) throw new AssertionError("version failed: " + version.output);
        assertEmpty(working);
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Thread proxy = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(20000);
                    // Accept the CONNECT request but do not send a response.
                    while (socket.getInputStream().read() != -1) { }
                } catch (IOException ignored) { }
            }, "SilentTestProxy");
            proxy.setDaemon(true); proxy.start();
            YtDlpProcessRunner.Result timeout = YtDlpProcessRunner.run(Arrays.asList(executable,
                    "--ignore-config", "--cookies-from-browser", "firefox",
                    "--proxy", "http://127.0.0.1:" + server.getLocalPort(), "--socket-timeout", "120",
                    "--skip-download", "--dump-single-json", "https://www.youtube.com/watch?v=FEWZjXJ7M0c"),
                    working.toFile(), 4, TimeUnit.SECONDS);
            if (timeout.exitCode != -1 || !timeout.output.contains("timed out")) throw new AssertionError("timeout not exercised");
            assertEmpty(working);
        }
        System.out.println("Bundled yt-dlp passed: normal exit and forced timeout, no private temporary folders left");
    }
    private static void assertEmpty(Path working) throws IOException {
        try (java.util.stream.Stream<Path> entries = Files.list(working.resolve(".yt-dlp-temp"))) {
            if (entries.findAny().isPresent()) throw new AssertionError("private temporary directory leaked");
        }
    }
}
