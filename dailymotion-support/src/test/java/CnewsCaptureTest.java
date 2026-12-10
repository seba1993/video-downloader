import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.manager.support.PluggableSupportManager;
import com.github.luischavez.videodownloader.support.*;
import com.google.gson.JsonParser;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class CnewsCaptureTest {
    private static final String CNEWS = "https://www.cnews.fr/le-direct";

    public static void main(String[] args) throws Exception {
        Context context = new TestContext();
        DailymotionSupport support = new DailymotionSupport(context);
        List<Media> variants = DailymotionSupport.parseCnewsFormats(JsonParser.parseString("{\"formats\":["
                + "{\"format_id\":\"hls-group_A1-backup-fre\",\"protocol\":\"m3u8_native\",\"vcodec\":\"none\",\"url\":\"https://live.dmcdn.net/backup.m3u8\"},"
                + "{\"format_id\":\"hls-group_A1-fre\",\"protocol\":\"m3u8_native\",\"vcodec\":\"none\",\"url\":\"https://live.dmcdn.net/audio.m3u8\"},"
                + "{\"protocol\":\"m3u8_native\",\"width\":512,\"height\":288,\"acodec\":\"none\",\"url\":\"https://live.dmcdn.net/288.m3u8\"},"
                + "{\"protocol\":\"m3u8_native\",\"width\":848,\"height\":477,\"acodec\":\"none\",\"url\":\"https://live.dmcdn.net/477.m3u8\"}]}")
                .getAsJsonObject());
        if (variants.size() != 2) throw new AssertionError("Missing video variants");
        FFMPEGTask dual = build(support, variants.get(1), ".", "Video + Audio Opus");
        String cmd = dual.getCommand();
        require(cmd.contains("-t 7 -i \"https://live.dmcdn.net/477.m3u8\""));
        require(cmd.contains("-t 7 -i \"https://live.dmcdn.net/audio.m3u8\""));
        require(cmd.contains("-map 0:v:0 -map 1:a:0") && cmd.contains("-map 1:a:0 -vn"));
        require(dual.getFileNames().size() == 2);
        for (String mode : new String[]{"Audio Opus", "Audio MP3"}) {
            FFMPEGTask audio = build(support, variants.get(1), ".", mode);
            require(audio.getCommand().contains("audio.m3u8") && !audio.getCommand().contains("477.m3u8"));
        }
        require(!support.generateCommand("https://www.dailymotion.com/video/example",
                new Video("regular", "https://live.dmcdn.net/regular.m3u8",
                        new Video.VideoQuality(Quality.Type.HIGH, 1280, 720, 0), "", true),
                "regular.mkv").contains("-map 1:"));
        if (args.length == 1) liveTest(context, Paths.get(args[0]));
        System.out.println("CNews capture tests passed");
    }

    private static FFMPEGTask build(Support support, Media media, String dir, String mode) throws Exception {
        return (FFMPEGTask) support.generateTask(CNEWS, media, Map.of(
                "base_file_name", "cnews-sample", "destination_path", dir,
                "output_type", mode, "max_duration_seconds", 7));
    }

    private static void liveTest(Context context, Path output) throws Exception {
        PluggableSupportManager manager = new PluggableSupportManager(context);
        Method load = PluggableSupportManager.class.getDeclaredMethod("doWork");
        load.setAccessible(true);
        load.invoke(manager);
        Support support = manager.get(CNEWS);
        if (support == null || !support.getClass().getSimpleName().equals("DailymotionSupport")) {
            throw new AssertionError("Packaged CNews support was not loaded");
        }
        List<Media> variants = support.getMedia(CNEWS);
        Class<?> scheduler = Class.forName("com.github.luischavez.videodownloader.app.task.ScheduleStreamTask");
        Method choose = scheduler.getDeclaredMethod("selectVideoHeight", List.class, int.class);
        choose.setAccessible(true);
        Media media = (Media) choose.invoke(null, variants, 360);
        System.out.println("Packaged variants=" + variants.size() + " selected=" + media.getQuality());
        FFMPEGTask task = build(support, media, output.toString(), "Video + Audio Opus");
        Method build = FFMPEGTask.class.getDeclaredMethod("buildCommand");
        build.setAccessible(true);
        ProcessBuilder capture = (ProcessBuilder) build.invoke(task);
        Process process = capture.redirectErrorStream(true).redirectOutput(output.resolve("ffmpeg.log").toFile()).start();
        try {
            if (!process.waitFor(75, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new AssertionError("Capture failed; inspect ffmpeg.log");
            }
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private static void require(boolean valid) {
        if (!valid) throw new AssertionError("Unexpected CNews command");
    }

    private static class TestContext implements Context {
        public com.github.luischavez.videodownloader.system.System getSystem() { return null; }
        public String getWorkingDir() { return System.getProperty("user.dir"); }
        public String getFileSeparator() { return File.separator; }
        public String buildPath(String... parts) { return String.join(File.separator, parts); }
        public void log(Class<?> caller, String level, String message, Throwable cause) {}
    }
}
