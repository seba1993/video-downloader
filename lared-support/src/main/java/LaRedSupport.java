import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.support.*;
import com.github.luischavez.videodownloader.task.Task;
import org.apache.http.client.HttpClient;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.impl.client.HttpClientBuilder;

import java.io.StringReader;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

public class LaRedSupport extends FFMPEGSupport {
    // Station identifier published by the official site's td-player widget.
    private static final String STATION = "LA_RED_AM910AAC";
    private static final String PLAYLIST = "https://playerservices.streamtheworld.com/pls/" + STATION + ".pls";
    private static final String STREAM = "https://playerservices.streamtheworld.com/api/livestream-redirect/" + STATION + ".aac";

    public LaRedSupport(Context context) {
        super(context);
    }

    @Override
    protected HttpClient buildHttpClient() {
        return HttpClientBuilder.create().setDefaultRequestConfig(RequestConfig.custom()
                .setConnectTimeout(10000).setConnectionRequestTimeout(10000).setSocketTimeout(10000).build()).build();
    }

    @Override
    protected Pattern[] getLocationPatterns() {
        return patterns(Pattern.compile("^https?://(?:www\\.)?lared\\.am/?(?:[?#].*)?$", Pattern.CASE_INSENSITIVE));
    }

    @Override
    protected MediaResolver[] getMediaResolvers() {
        return resolvers();
    }

    @Override
    protected String resolveContent(String location) {
        return getContent(PLAYLIST, getHeaders(location));
    }

    @Override
    public List<Media> getMedia(String location) {
        if (!canHandle(location)) throw new MediaOfflineException("Unsupported La Red location");
        try {
            Properties playlist = new Properties();
            playlist.load(new StringReader(resolveContent(location)));
            URI source = URI.create(playlist.getProperty("File1", "").trim());
            if (!"https".equalsIgnoreCase(source.getScheme()) || source.getHost() == null
                    || !source.getHost().endsWith(".live.streamtheworld.com")
                    || !("/" + STATION + "_SC").equals(source.getPath())) {
                throw new MediaOfflineException("La Red playlist did not contain the expected live audio");
            }
            // Use the provider redirect rather than pinning a temporary CDN host.
            return Collections.singletonList(new Audio("Radio La Red AM 910", STREAM,
                    new Audio.AudioQuality(Quality.Type.HIGH), "aac", true));
        } catch (MediaOfflineException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new MediaOfflineException("Invalid La Red playlist", ex);
        }
    }

    @Override
    protected Map<String, String> getHeaders(String location) {
        return Map.of("Referer", "https://www.lared.am/");
    }

    @Override
    protected Map<String, String> getOptions(Media media) {
        return Map.of("reconnect", "1", "reconnect_streamed", "1",
                "reconnect_on_network_error", "1", "reconnect_delay_max", "5", "rw_timeout", "15000000");
    }

    @Override
    public Task generateTask(String location, Media media, Map<String, Object> params) {
        String type = String.valueOf(params.getOrDefault("output_type", "Audio MP3"));
        if (!"Audio".equalsIgnoreCase(type) && !"Audio MP3".equalsIgnoreCase(type) && !"Audio Opus".equalsIgnoreCase(type)) {
            throw new IllegalArgumentException("La Red only supports Audio MP3 or Audio Opus");
        }
        Map<String, Object> audioParams = new HashMap<>(params);
        audioParams.put("output_type", type);
        return super.generateTask(location, media, audioParams);
    }
}
