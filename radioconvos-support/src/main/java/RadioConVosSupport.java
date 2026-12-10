import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.support.*;
import com.github.luischavez.videodownloader.task.Task;
import org.apache.http.client.HttpClient;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.impl.client.HttpClientBuilder;
import java.util.*;
import java.util.regex.*;

public class RadioConVosSupport extends FFMPEGSupport {
    public RadioConVosSupport(Context context) { super(context); }

    @Override
    protected HttpClient buildHttpClient() {
        return HttpClientBuilder.create().setDefaultRequestConfig(RequestConfig.custom()
                .setConnectTimeout(10000).setConnectionRequestTimeout(10000).setSocketTimeout(10000).build()).build();
    }

    @Override
    protected Pattern[] getLocationPatterns() {
        return patterns(Pattern.compile("^https?://(?:www\\.)?radioconvos\\.com\\.ar/streaming/?(?:[?#].*)?$", Pattern.CASE_INSENSITIVE));
    }

    @Override protected MediaResolver[] getMediaResolvers() { return resolvers(); }
    @Override protected String resolveContent(String location) { return getContent(location); }

    @Override
    public List<Media> getMedia(String location) {
        if (!canHandle(location)) throw new MediaOfflineException("Unsupported Radio Con Vos location");
        Matcher matcher = Pattern.compile("https://server[0-9]+\\.stweb\\.tv/rcvos/live/[^\\s\"'<>]*\\.m3u8").matcher(resolveContent(location));
        if (!matcher.find()) throw new MediaOfflineException("Radio Con Vos live audio URL not found");
        String url = matcher.group();
        String playlist = getContent(url);
        if (!playlist.trim().startsWith("#EXTM3U") || playlist.contains("RESOLUTION=")) {
            throw new MediaOfflineException("Radio Con Vos did not return an audio-only HLS playlist");
        }
        return new ArrayList<>(List.of(new Audio("Radio Con Vos FM 89.9", url, new Audio.AudioQuality(Quality.Type.HIGH), "aac", true)));
    }

    @Override protected Map<String, String> getHeaders(String location) { return Map.of("Referer", "https://radioconvos.com.ar/"); }
    @Override protected Map<String, String> getOptions(Media media) { return Map.of("rw_timeout", "15000000"); }

    @Override
    public Task generateTask(String location, Media media, Map<String, Object> params) {
        String type = String.valueOf(params.getOrDefault("output_type", "Audio MP3"));
        if (!"Audio".equalsIgnoreCase(type) && !"Audio MP3".equalsIgnoreCase(type) && !"Audio Opus".equalsIgnoreCase(type)) {
            throw new IllegalArgumentException("Radio Con Vos only supports Audio MP3 or Audio Opus");
        }
        Map<String, Object> audioParams = new HashMap<>(params);
        audioParams.put("output_type", type);
        return super.generateTask(location, media, audioParams);
    }
}
