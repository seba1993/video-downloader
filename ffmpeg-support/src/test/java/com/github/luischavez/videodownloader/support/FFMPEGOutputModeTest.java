package com.github.luischavez.videodownloader.support;

import com.github.luischavez.videodownloader.Context;

import java.io.File;
import java.util.Map;
import java.util.regex.Pattern;

public class FFMPEGOutputModeTest {

    public static void main(String[] args) {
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

        java.lang.System.out.println("FFMPEG output mode tests passed");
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
        require(count(task.getCommand(), "-t 120") == (dual ? 2 : 1), mode + " duration count");

        if (codec != null) {
            require(task.getCommand().contains(codec), mode + " codec");
        } else {
            require(!task.getCommand().contains("libopus"), mode + " unexpected Opus codec");
        }

        if (dual) {
            require(task.getFileNames().get(1).endsWith(".opus"), mode + " secondary extension");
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
