import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.support.*;
import java.io.File;
import java.lang.reflect.Proxy;
import java.util.*;

public class BangladeshSupportTest {
    static Context context() {
        return (Context)Proxy.newProxyInstance(BangladeshSupportTest.class.getClassLoader(), new Class<?>[]{Context.class}, (p,m,a) -> {
            if (m.getName().equals("buildPath")) {
                File result=null;
                for(String part:(String[])a[0]) if(part!=null&&!part.isEmpty()) result=result==null?new File(part):new File(result,part);
                return result==null?"":result.getPath();
            }
            return null;
        });
    }
    static void check(boolean value,String message) { if(!value)throw new AssertionError(message); }
    static class Fixture extends BangladeshSupport {
        Map<String,String> pages=new HashMap<>();
        Fixture(){super(context());}
        @Override protected String getContent(String url){String result=pages.get(url);if(result==null)throw new AssertionError("Unexpected request: "+url);return result;}
    }
    public static void main(String[] args) {
        Fixture support=new Fixture();
        for(String url:Arrays.asList("https://www.satv.tv/live/","https://radiotodaybd.fm/","http://jago.fm/","https://www.dhakafm904.com/","https://ekattorfm.com/","https://www.radiofoorti.fm/","https://radiodinraat.fm/","https://boishakhionline.com/boishakhitv_web_player.html"))check(support.canHandle(url),url);
        for(String url:Arrays.asList("https://www.youtube.com/watch?v=abc","https://www.nbcnews.com/watch","https://radiotodaybd.fm.evil.invalid/","https://radiotodaybd.fm@evil.invalid/","file:///radiotodaybd.fm/","https://radiotodaybd.fm/article","https://www.satv.tv:99/live/"))check(!support.canHandle(url),"Scope leaked: "+url);
        check(BangladeshSupport.publishedStream("<video src='banner.mp4'></video><audio src='http://stream.zeno.fm/abc'></audio>").equals("http://stream.zeno.fm/abc"),"Radio Today");
        check(BangladeshSupport.publishedStream("'https://play.dhakafm904.com/' 'http://118.179.219.244:8000/;'").endsWith("/;"),"Ignore HTML player");
        check(BangladeshSupport.publishedStream("<!--<audio src='http://old.invalid:8000/stream'>--><audio src='http://current.invalid:8000/stream'>").contains("current.invalid"),"Ignore commented-out stale streams");
        check(BangladeshSupport.publishedStream("'https:\\/\\/cdn.invalid\\/live.m3u8?a=1&amp;b=2'").endsWith("?a=1&b=2"),"Escaped HLS");
        boolean rejected=false;try{BangladeshSupport.publishedStream("<source src='banner.mp4'>");}catch(MediaOfflineException e){rejected=true;}check(rejected,"Reject nonlive banner");
        for(String suffix:Arrays.asList("First","RandomSecond")) {
            String html="{type: \"application/x-mpegurl\", src: hls"+suffix+"()} var parts"+suffix+"=[\"abc\"]; <span id='token"+suffix+"'>123</span> function hls"+suffix+"(){return([\"https://cdn.ncare.live/live/playlist.m3u8?token=\"].join(\"\") + parts"+suffix+".join(\"\") + document.getElementById(\"token"+suffix+"\").innerHTML);}";
            check(BangladeshSupport.saStream(html).endsWith("?token=abc123"),"Dynamic names");
        }
        rejected=false;try{BangladeshSupport.saStream("invalid player");}catch(MediaOfflineException e){rejected=true;}check(rejected,"Fail closed on missing player");
        String location="https://radiodinraat.fm/";
        support.pages.put(location,"<source src='https://cdn.invalid/live.m3u8'>");
        support.pages.put("https://cdn.invalid/live.m3u8","#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=200000,RESOLUTION=256x144\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360\nhigh.m3u8\n");
        List<Media> media=support.getMedia(location);
        check(media.size()==2,"HLS variants");check(media.get(0).getUrl().equals("https://cdn.invalid/low.m3u8"),"Relative child URL");
        FFMPEGTask task=(FFMPEGTask)support.generateTask(location,media.get(0),Map.of("base_file_name","pilot","destination_path","D:\\test","output_type","Audio Opus","max_duration_seconds",15));
        check(task.getCommand().contains("-c:a libopus"),"Opus encoder");check(task.getCommand().contains("-vn"),"No video output");
        check(task.getCommand().contains("-t 15"),"Daily duration");check(task.getFileName().endsWith(".opus"),"Opus extension");
        check(task.getCommand().contains("-allowed_segment_extensions ALL"),"Nonstandard HLS segments");
        String boishakhi="https://boishakhionline.com/boishakhitv_web_player.html";
        support.pages.put(boishakhi,"<source src='https://cdn.invalid/live.m3u8'>");
        Media boishakhiMedia=support.getMedia(boishakhi).get(0);
        check(boishakhiMedia instanceof Video,"Boishakhi preserves video capability");
        FFMPEGTask videoTask=(FFMPEGTask)support.generateTask(boishakhi,boishakhiMedia,Map.of("base_file_name","pilot","destination_path","D:\\test","output_type","Video"));
        check(videoTask.getFileName().endsWith(".mkv")&&videoTask.getCommand().contains("-c:v copy")&&!videoTask.getCommand().contains("-vn"),"Boishakhi Video command");
        check(new BangladeshSupportLoader().load().length==0,"Plugin loader");
        System.out.println("BangladeshSupportTest PASS: scope, published URLs, dynamic player, HLS variants, Opus and duration");
    }
}
