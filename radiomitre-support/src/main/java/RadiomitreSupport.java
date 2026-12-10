import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.support.FFMPEGSupport;
import com.github.luischavez.videodownloader.support.M3U8VideoResolver;
import com.github.luischavez.videodownloader.support.MediaOfflineException;
import com.github.luischavez.videodownloader.support.MediaResolver;
import com.github.luischavez.videodownloader.support.Audio;
import com.github.luischavez.videodownloader.support.Media;
import com.github.luischavez.videodownloader.support.Quality;
import com.github.luischavez.videodownloader.task.Task;
import com.github.luischavez.videodownloader.util.CryptoUtils;

import java.util.Arrays;
import java.util.Map;
import java.util.List;
import java.util.Properties;
import java.util.HashMap;
import java.io.StringReader;
import java.net.URI;
import org.apache.http.client.HttpClient;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.impl.client.HttpClientBuilder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class RadiomitreSupport extends FFMPEGSupport {

    @Override
    protected HttpClient buildHttpClient() {
        return HttpClientBuilder.create().setDefaultRequestConfig(RequestConfig.custom()
                .setConnectTimeout(10000).setConnectionRequestTimeout(10000).setSocketTimeout(10000).build()).build();
    }

    private boolean isAudioPlayer(String location) {
        try {
            URI uri = URI.create(location);
            return "radiomitre.cienradios.com".equalsIgnoreCase(uri.getHost())
                    && uri.getPath().matches("/player/mitre-am790/?");
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @Override
    public List<Media> getMedia(String location) {
        if (!isAudioPlayer(location)) return super.getMedia(location);
        try {
            Properties playlist = new Properties();
            playlist.load(new StringReader(getContent("https://playerservices.streamtheworld.com/pls/AM790_56AAC.pls")));
            URI source = URI.create(playlist.getProperty("File1", "").trim());
            if (!"https".equalsIgnoreCase(source.getScheme()) || source.getHost() == null
                    || !source.getHost().endsWith(".live.streamtheworld.com")
                    || !"/AM790_56AAC_SC".equals(source.getPath())) {
                throw new MediaOfflineException("Radio Mitre playlist did not contain live audio");
            }
            return new java.util.ArrayList<>(List.of(new Audio("Radio Mitre AM 790",
                    "https://playerservices.streamtheworld.com/api/livestream-redirect/AM790_56AAC.aac",
                    new Audio.AudioQuality(Quality.Type.HIGH), "aac", true)));
        } catch (MediaOfflineException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new MediaOfflineException("Invalid Radio Mitre playlist", ex);
        }
    }

    @Override
    public Task generateTask(String location, Media media, Map<String, Object> params) {
        if (!isAudioPlayer(location)) return super.generateTask(location, media, params);
        String type = String.valueOf(params.getOrDefault("output_type", "Audio MP3"));
        if (!"Audio".equalsIgnoreCase(type) && !"Audio MP3".equalsIgnoreCase(type) && !"Audio Opus".equalsIgnoreCase(type)) {
            throw new IllegalArgumentException("Radio Mitre audio player only supports Audio MP3 or Audio Opus");
        }
        Map<String, Object> audioParams = new HashMap<>(params);
        audioParams.put("output_type", type);
        return super.generateTask(location, media, audioParams);
    }

    public RadiomitreSupport(Context context) {
        super(context);
    }

    @Override
    protected Pattern[] getLocationPatterns() {
        return patterns(
                Pattern.compile("^https?://.*radiomitre\\.cienradios\\.com.*$"));
    }

    @Override
    protected MediaResolver[] getMediaResolvers() {
        return resolvers(new M3U8VideoResolver(getWrappedContext()));
    }

    @Override
    protected Map<String, String> getHeaders(String location) {
        if (isAudioPlayer(location)) return Map.of("Referer", "https://radiomitre.cienradios.com/");
        return Map.of("Referer", "https://vmf.edge-apps.net");
    }

    @Override
    public String buildMediaLink(String location, String parentLink, String mediaLink) {
        if (!mediaLink.toUpperCase().contains("HTTP")) {
            String[] split = parentLink.split("/");
            split[split.length - 1] = mediaLink;
            mediaLink = Arrays.asList(split).stream().collect(Collectors.joining("/"));
        }

        return super.buildMediaLink(location, parentLink, mediaLink);
    }

    @Override
    protected Map<String, String> resolveLinkHeaders(String location, String link) {
        return Map.of("Referer", "https://vmf.edge-apps.net");
    }

    @Override
    protected String resolveContent(String location) throws MediaOfflineException {
        String content = getContent(location);

        Matcher matcher = Pattern.compile("src=\\\"(?<link>.[^\\\"]*)\\\"").matcher(content);

        String mitreLink = null;
        while (matcher.find()) {
            String link = matcher.group("link");

            if (!link.contains("MITREHD")) continue;

            mitreLink = link;
            break;
        }

        if (mitreLink != null) {
            content = getContent(mitreLink,
                    Map.of(
                            "Referer", "https://radiomitre.cienradios.com/",
                            "Host", "vmf.edge-apps.net"));

            matcher = Pattern.compile("atob\\(\\\"(?<base64>.*[^\\\"])\\\"\\)").matcher(content);

            if (matcher.find()) {
                String base64 = matcher.group("base64");

                return CryptoUtils.base64Decode(base64);
            }
        }

        return "";
    }
}
