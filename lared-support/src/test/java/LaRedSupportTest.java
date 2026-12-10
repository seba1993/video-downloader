import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.support.*;
import java.io.File;
import java.lang.reflect.Proxy;
import java.util.*;

public class LaRedSupportTest {
    public static void main(String[] args) {
        Context context = (Context) Proxy.newProxyInstance(Context.class.getClassLoader(), new Class<?>[]{Context.class}, (p, m, a) -> {
            if (m.getName().equals("buildPath")) return String.join(File.separator, (String[]) a[0]);
            if (m.getName().equals("getWorkingDir")) return System.getProperty("user.dir");
            return null;
        });
        LaRedSupport support = new LaRedSupport(context) {
            @Override protected String resolveContent(String location) {
                return "[playlist]\r\nFile1=https://12345.live.streamtheworld.com:443/LA_RED_AM910AAC_SC\r\nNumberOfEntries=1\r\n";
            }
        };
        for (String url : new String[]{"https://www.lared.am/", "https://lared.am", "http://lared.am/?test=1"}) {
            if (!support.canHandle(url)) throw new AssertionError("URL not recognized: " + url);
        }
        for (String url : new String[]{"https://lared.am.evil.test/", "https://radiocut.fm/radiostation/lared/", "https://www.lared.am/editorial/news"}) {
            if (support.canHandle(url)) throw new AssertionError("Unrelated URL recognized: " + url);
        }
        String location = "https://www.lared.am/";
        List<Media> medias = support.getMedia(location);
        medias.sort(Comparable::compareTo);
        Media media = medias.get(0);
        if (!(media instanceof Audio) || !media.getUrl().contains("livestream-redirect/LA_RED_AM910AAC.aac")) throw new AssertionError("wrong media");
        for (String type : new String[]{"Audio", "Audio MP3", "Audio Opus"}) {
            FFMPEGTask task = (FFMPEGTask) support.generateTask(location, media, Map.of("output_type", type,
                    "destination_path", System.getProperty("java.io.tmpdir"), "base_file_name", "lared-test", "max_duration_seconds", 12));
            if (!task.getCommand().contains("-t 12") || !task.getCommand().contains("-map 0:a:0 -vn")) throw new AssertionError("wrong audio command");
            if ("Audio Opus".equals(type) && (!task.getFileName().endsWith(".opus") || !task.getCommand().contains("libopus"))) throw new AssertionError("wrong Opus output");
            if (!"Audio Opus".equals(type) && !task.getFileName().endsWith(".mp3")) throw new AssertionError("wrong MP3 output");
        }
        try { support.generateTask(location, media, Map.of("output_type", "Video")); throw new AssertionError("video accepted"); }
        catch (IllegalArgumentException expected) { }
        LaRedSupport invalid = new LaRedSupport(context) { @Override protected String resolveContent(String location) { return "<html>offline</html>"; } };
        try { invalid.getMedia(location); throw new AssertionError("invalid playlist accepted"); }
        catch (MediaOfflineException expected) { }
        if (args.length > 0 && "--live".equals(args[0])) {
            System.out.println("Live source: " + new LaRedSupport(context).getMedia(location).get(0).getUrl());
        }
        System.out.println("LaRedSupportTest passed");
    }
}
