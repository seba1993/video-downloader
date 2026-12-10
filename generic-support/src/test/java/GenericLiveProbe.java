import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.support.*;
import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Explicit manual live test; never starts the Downloader or touches its PID registry. */
public class GenericLiveProbe {
    public static void main(String[] args) throws Exception {
        Context context = (Context)Proxy.newProxyInstance(GenericLiveProbe.class.getClassLoader(), new Class<?>[]{Context.class}, (p,m,a) -> {
            if (m.getName().equals("buildPath")) {
                File file = null;
                for (String part : (String[])a[0]) if (part != null && !part.isEmpty()) file = file == null ? new File(part) : new File(file, part);
                return file == null ? "" : file.getPath();
            }
            return null;
        });
        GenericSupport support = new GenericSupport(context) {
            @Override protected Map<String,String> resolveLinkHeaders(String location, String link) {
                Map<String,String> headers = new HashMap<>(super.resolveLinkHeaders(location, link));
                if (args.length > 1 && (args[1].equals("--origin") || args[1].equals("--browser"))) headers.put("Origin", "https://www.newslive.com");
                if (args.length > 1 && args[1].equals("--browser")) headers.put("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_4) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/85.0.4183.102 Safari/537.36");
                return headers;
            }
        };
        try {
            if (args.length > 1 && args[1].equals("--inspect")) {
                String link = support.resolveContent(args[0]);
                java.net.URI uri = new java.net.URI(link);
                System.out.println("URL_HOST=" + uri.getHost() + " QUERY_FIELDS=" + uri.getRawQuery().replaceAll("=[^&]*", "=[redacted]"));
                java.net.HttpURLConnection connection = HttpConnections.open(link);
                connection.setRequestProperty("Referer", args[0]);
                connection.setRequestProperty("Origin", "https://www.newslive.com");
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36");
                try {
                    int status = connection.getResponseCode();
                    System.out.println("URLCONNECTION_HTTP=" + status);
                    InputStream body = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
                    if (body != null) try (InputStream in = body) {
                        byte[] prefix = new byte[150]; int size = in.read(prefix);
                        if (size > 0) System.out.println("BODY_PREFIX=" + new String(prefix, 0, size, java.nio.charset.StandardCharsets.UTF_8));
                    }
                } finally { HttpConnections.close(connection); }
                return;
            }
            List<Media> media = support.getMedia(args[0]);
            media.sort(Comparable::compareTo);
            System.out.println("RESOLVED variants=" + media.size());
            if (media.isEmpty()) throw new IOException("No variants");
            if (args.length < 4) return;
            Path folder = Paths.get(args[3]).toAbsolutePath(); Files.createDirectories(folder);
            FFMPEGTask task = (FFMPEGTask)support.generateTask(args[0], media.get(0), Map.of(
                    "base_file_name", "manual-smoke-" + UUID.randomUUID(), "destination_path", folder.toString(),
                    "output_type", "Audio Opus", "max_duration_seconds", 12));
            Path log = folder.resolve("probe-" + UUID.randomUUID() + ".log");
            ProcessBuilder builder = new ProcessBuilder("cmd.exe", "/c", task.getCommand()).redirectErrorStream(true).redirectOutput(log.toFile());
            builder.environment().put("PATH", Paths.get(args[1]).getParent().toString() + File.pathSeparator + builder.environment().getOrDefault("PATH", ""));
            Process process = builder.start();
            try {
                if (!process.waitFor(75, TimeUnit.SECONDS)) throw new IOException("FFmpeg test timed out");
                if (process.exitValue() != 0) throw new IOException("FFmpeg test failed; inspect local diagnostic log");
                Path output = Paths.get(task.getFileName());
                if (Files.size(output) == 0) throw new IOException("Empty output");
                System.out.println("AUDIO_FILE=" + output + " BYTES=" + Files.size(output));
                Process probe = new ProcessBuilder(args[2], "-v", "error", "-show_entries", "format=duration:stream=codec_type,codec_name", "-of", "json", output.toString()).inheritIO().start();
                try {
                    if (!probe.waitFor(15, TimeUnit.SECONDS)) throw new IOException("ffprobe timed out");
                    if (probe.exitValue() != 0) throw new IOException("ffprobe failed");
                } finally { if (probe.isAlive()) { probe.destroyForcibly(); probe.waitFor(); } }
            } finally {
                if (process.isAlive()) {
                    process.descendants().forEach(child -> child.destroyForcibly());
                    process.destroyForcibly(); process.waitFor();
                }
            }
        } catch (Exception e) {
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                System.err.println(cause.getClass().getSimpleName() + ": " + String.valueOf(cause.getMessage()).replaceAll("https?://[^\\s]+", "[URL]"));
            }
            System.exit(1);
        }
    }
}
