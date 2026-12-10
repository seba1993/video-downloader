package com.github.luischavez.videodownloader.support;

import com.github.luischavez.videodownloader.Context;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

public class FFMPEGOutputModeTest {

    public static void main(String[] args) throws Exception {
        TestSupport support = new TestSupport(new TestContext());
        Media media = new Video(
                "test",
                "https://example.test/live.m3u8",
                new Video.VideoQuality(Quality.Type.MEDIUM, 640, 360, 800_000),
                "h264",
                true
        );

        assertMode(support, media, "Video", ".mkv", null, false);
        assertMode(support, media, "Audio MP3", ".mp3", "libmp3lame", false);
        assertMode(support, media, "Audio Opus", ".opus", "libopus", false);
        assertMode(support, media, "Video + Audio Opus", ".mkv", "libopus", true);
        if (args.length == 2) verifyCaptureStop(support, args[0], Paths.get(args[1]));

        java.lang.System.out.println("FFMPEG output mode tests passed");
    }

    private static void verifyCaptureStop(TestSupport support, String input, Path work) throws Exception {
        Media media = new Video("fixture", input, new Video.VideoQuality(Quality.Type.MEDIUM, 640, 360, 0), "", true);
        for (String name : new String[]{"graceful", "forced", "boundary"}) {
            long seconds = name.equals("boundary") ? 3L : 76197L;
            FFMPEGTask task = (FFMPEGTask) support.generateTask(input, media, Map.of(
                    "base_file_name", name, "destination_path", work.toString(),
                    "output_type", "Video + Audio Opus", "max_duration_seconds", seconds));
            String realtime = task.getCommand().replace(" -i \"", " -re -i \"");
            ProcessFixture fixture = new ProcessFixture(media, realtime, task);
            Process child = fixture.startCapture(work.resolve(name + ".log"));
            try {
                if (name.equals("boundary")) {
                    require(child.waitFor(15, TimeUnit.SECONDS) && child.exitValue() == 0, "input duration did not end both outputs");
                } else {
                    Path mkv = Paths.get(task.getFileName());
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
                    while (child.isAlive() && (!Files.exists(mkv) || Files.size(mkv) < 4096)
                            && System.nanoTime() < deadline) Thread.sleep(100);
                    require(child.isAlive() && Files.exists(mkv) && Files.size(mkv) >= 4096, "fixture produced no MKV packets");
                    if (name.equals("graceful")) {
                        fixture.stopProcess();
                        require(child.waitFor(2, TimeUnit.SECONDS) && child.exitValue() == 0,
                                "FFmpeg did not exit normally after q");
                    }
                }
            } finally {
                child.descendants().forEach(ProcessHandle::destroyForcibly);
                if (child.isAlive()) child.destroyForcibly();
                child.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private static final class ProcessFixture extends FFMPEGTask {
        private ProcessFixture(Media media, String command, FFMPEGTask task) {
            super(new TestContext(), media, command, task.getFileNames(), task.getDestinationPath());
        }

        private Process startCapture(Path log) throws Exception {
            process = buildCommand().redirectErrorStream(true).redirectOutput(log.toFile()).start();
            return process;
        }
    }

    private static void assertMode(TestSupport support, Media media, String mode,
                                   String primaryExtension, String codec,
                                   boolean dual) {
        FFMPEGTask task = (FFMPEGTask) support.generateTask(
                "https://example.test/watch",
                media,
                Map.of(
                        "base_file_name", "output-mode-test",
                        "destination_path", java.lang.System.getProperty("java.io.tmpdir"),
                        "output_type", mode,
                        "max_duration_seconds", 120
                )
        );

        require(task.getFileName().endsWith(primaryExtension), mode + " primary extension");
        require(task.getFileNames().size() == (dual ? 2 : 1), mode + " output count");
        require(count(task.getCommand(), "-t 120") == 1, mode + " duration count");

        if (codec != null) {
            require(task.getCommand().contains(codec), mode + " codec");
        } else {
            require(!task.getCommand().contains("libopus"), mode + " unexpected Opus codec");
        }

        if (dual) {
            require(task.getFileNames().get(1).endsWith(".opus"), mode + " secondary extension");
            require(task.getCommand().contains("-t 120 -i "), mode + " shared input duration");
        }
    }

    private static int count(String value, String pattern) {
        int count = 0;
        int offset = 0;
        while ((offset = value.indexOf(pattern, offset)) >= 0) {
            count++;
            offset += pattern.length();
        }
        return count;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static final class TestSupport extends FFMPEGSupport {
        private TestSupport(Context context) {
            super(context);
        }

        @Override
        protected Map<String, String> getHeaders(String location) {
            return location.startsWith("https://") ? super.getHeaders(location) : Map.of();
        }

        @Override
        protected Pattern[] getLocationPatterns() {
            return new Pattern[]{Pattern.compile(".*")};
        }

        @Override
        protected MediaResolver[] getMediaResolvers() {
            return new MediaResolver[0];
        }

        @Override
        protected String resolveContent(String location) {
            return "";
        }
    }

    private static final class TestContext implements Context {
        @Override
        public com.github.luischavez.videodownloader.system.System getSystem() {
            return null;
        }

        @Override
        public String getWorkingDir() {
            return java.lang.System.getProperty("user.dir");
        }

        @Override
        public String getFileSeparator() {
            return File.separator;
        }

        @Override
        public String buildPath(String... elements) {
            File result = null;
            for (String element : elements) {
                if (element == null || element.isEmpty()) {
                    continue;
                }
                result = result == null ? new File(element) : new File(result, element);
            }
            return result == null ? "" : result.getPath();
        }

        @Override
        public void log(Class<?> caller, String level, String message, Throwable cause) {
        }
    }
}
