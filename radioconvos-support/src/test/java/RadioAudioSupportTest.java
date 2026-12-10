import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.support.*;
import java.io.File;
import java.lang.reflect.Proxy;
import java.util.*;

public class RadioAudioSupportTest {
    public static void main(String[] args) {
        Context context = (Context) Proxy.newProxyInstance(Context.class.getClassLoader(), new Class<?>[]{Context.class}, (p, m, a) -> {
            if (m.getName().equals("buildPath")) return String.join(File.separator, (String[]) a[0]);
            if (m.getName().equals("getWorkingDir")) return System.getProperty("user.dir");
            return null;
        });
        String mitreUrl = "https://radiomitre.cienradios.com/player/mitre-am790/";
        String convosUrl = "https://radioconvos.com.ar/streaming/";
        RadiomitreSupport mitre = new RadiomitreSupport(context) {
            @Override protected String getContent(String url) {
                if (!url.endsWith("AM790_56AAC.pls")) throw new AssertionError("unexpected Mitre request");
                return "[playlist]\nFile1=https://12345.live.streamtheworld.com:443/AM790_56AAC_SC\n";
            }
        };
        RadioConVosSupport convos = new RadioConVosSupport(context) {
            @Override protected String getContent(String url) {
                return url.contains("stweb.tv") ? "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=65920,CODECS=\"mp4a.40.2\"\nchunks.m3u8\n"
                        : "rcvPlayer.src(\"https://server1.stweb.tv/rcvos/live/playlist.m3u8\");";
            }
        };
        if (!mitre.canHandle(mitreUrl) || !mitre.canHandle("https://radiomitre.cienradios.com/")) throw new AssertionError("Mitre patterns changed");
        if (!convos.canHandle(convosUrl) || convos.canHandle("https://radioconvos.com.ar.evil.test/streaming/")) throw new AssertionError("Con Vos patterns incorrect");
        check(mitre, mitreUrl);
        check(convos, convosUrl);
        RadioConVosSupport invalid = new RadioConVosSupport(context) { @Override protected String getContent(String url) { return "<html>offline</html>"; } };
        try { invalid.getMedia(convosUrl); throw new AssertionError("invalid page accepted"); }
        catch (MediaOfflineException expected) { }
        if (args.length > 0 && "--live".equals(args[0])) {
            System.out.println("Mitre source: " + new RadiomitreSupport(context).getMedia(mitreUrl).get(0).getUrl());
            System.out.println("Con Vos source: " + new RadioConVosSupport(context).getMedia(convosUrl).get(0).getUrl());
        }
        System.out.println("RadioAudioSupportTest passed");
    }
    private static void check(FFMPEGSupport support, String url) {
        List<Media> medias = support.getMedia(url);
        medias.sort(Comparable::compareTo);
        Media media = medias.get(0);
        if (!(media instanceof Audio)) throw new AssertionError("not audio");
        for (String type : new String[]{"Audio", "Audio MP3", "Audio Opus"}) {
            FFMPEGTask task = (FFMPEGTask) support.generateTask(url, media, Map.of("output_type", type,
                    "destination_path", System.getProperty("java.io.tmpdir"), "base_file_name", "radio-test", "max_duration_seconds", 12));
            if (!task.getCommand().contains("-map 0:a:0 -vn") || !task.getCommand().contains("-t 12")) throw new AssertionError("incorrect command");
            if ("Audio Opus".equals(type) && !task.getFileName().endsWith(".opus")) throw new AssertionError("not Opus");
            if (!"Audio Opus".equals(type) && !task.getFileName().endsWith(".mp3")) throw new AssertionError("not MP3");
        }
        for (String type : new String[]{"Video", "Video + Audio Opus"}) {
            try { support.generateTask(url, media, Map.of("output_type", type)); throw new AssertionError("video accepted"); }
            catch (IllegalArgumentException expected) { }
        }
    }
}
