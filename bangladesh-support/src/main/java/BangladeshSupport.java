import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.support.*;
import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import org.apache.commons.lang3.StringEscapeUtils;

/** Only the eight broadcaster websites verified by the Bangladesh pilot. */
public class BangladeshSupport extends FFMPEGSupport {
    static final String SA_PLAYER = "https://mcaster.tv/channel/satv.php?u=satv";
    private static final Map<String,String> PATHS = Map.of(
        "radiotodaybd.fm", "/", "jago.fm", "/", "dhakafm904.com", "/",
        "ekattorfm.com", "/", "radiofoorti.fm", "/", "radiodinraat.fm", "/",
        "boishakhionline.com", "/boishakhitv_web_player.html", "satv.tv", "/live/");
    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"'\\\\`]+", Pattern.CASE_INSENSITIVE);

    public BangladeshSupport(Context context) { super(context); }

    private static String host(String url) {
        String host = URI.create(url).getHost();
        return host == null ? "" : host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
    }

    @Override public boolean canHandle(String location) {
        try {
            URI uri = URI.create(location);
            if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) return false;
            if (uri.getUserInfo() != null || uri.getPort() != -1) return false;
            String expected = PATHS.get(host(location));
            String path = uri.getPath().isEmpty() ? "/" : uri.getPath();
            return expected != null && (expected.equals(path) || expected.endsWith("/") && expected.substring(0, expected.length()-1).equals(path));
        } catch (IllegalArgumentException e) { return false; }
    }

    @Override protected Pattern[] getLocationPatterns() { return patterns(); }
    @Override protected MediaResolver[] getMediaResolvers() { return resolvers(); }
    @Override protected String resolveContent(String location) { return getContent(location); }

    @Override protected String getContent(String url) {
        HttpURLConnection connection = null;
        try {
            connection = HttpConnections.open(url);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36");
            if (host(url).endsWith(".ncare.live")) connection.setRequestProperty("Referer", SA_PLAYER);
            if (connection.getResponseCode() != 200) throw new IOException("HTTP " + connection.getResponseCode());
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192]; int count;
                while ((count = in.read(buffer)) != -1) {
                    if (bytes.size() + count > 2_500_000) throw new IOException("Response exceeds 2.5 MB");
                    bytes.write(buffer, 0, count);
                }
                return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new MediaOfflineException("Bangladesh website request failed (" + host(url) + "): " + e.getMessage(), e);
        } finally { HttpConnections.close(connection); }
    }

    static String publishedStream(String content) {
        String text = StringEscapeUtils.unescapeHtml4(content.replaceAll("(?s)<!--.*?-->", "").replace("\\/", "/").replace("\\u0026", "&"));
        Matcher matcher = URL.matcher(text);
        while (matcher.find()) {
            String url = matcher.group();
            if (url.matches("(?i).*\\.m3u8(?:[?#].*)?$")
                    || url.matches("(?i)^https?://stream\\.zeno\\.fm/[^/?]+.*")
                    || url.matches("(?i)^https?://[^/]+:[0-9]{2,5}/(?:stream(?:/.*)?|;.*)$")) return url;
        }
        throw new MediaOfflineException("No published live audio/HLS URL found");
    }

    static String joinJsonArray(String json) {
        JsonArray array = new JsonParser().parse(json).getAsJsonArray();
        StringBuilder value = new StringBuilder();
        for (JsonElement element : array) value.append(element.getAsString());
        return value.toString();
    }

    static String saStream(String html) {
        // The public player randomizes function, variable and element names per response.
        Matcher source = Pattern.compile("type\\s*:\\s*[\"']application/x-mpegurl[\"']\\s*,\\s*src\\s*:\\s*(\\w+)\\(\\)", Pattern.CASE_INSENSITIVE).matcher(html);
        if (!source.find()) throw new MediaOfflineException("SA TV public HLS player was not found");
        String function = source.group(1);
        Matcher expression = Pattern.compile("function\\s+" + Pattern.quote(function)
            + "\\(\\)\\s*\\{\\s*return\\(\\s*(\\[[^\\]]*\\])\\.join\\(\"\"\\)\\s*\\+\\s*(\\w+)\\.join\\(\"\"\\)\\s*\\+\\s*document\\.getElementById\\(\"([^\"]+)\"\\)\\.innerHTML", Pattern.DOTALL).matcher(html);
        if (!expression.find()) throw new MediaOfflineException("SA TV public player expression changed");
        Matcher array = Pattern.compile("var\\s+" + Pattern.quote(expression.group(2)) + "\\s*=\\s*(\\[[^\\]]*\\]);", Pattern.DOTALL).matcher(html);
        Matcher span = Pattern.compile("\\bid\\s*=\\s*[\"']?" + Pattern.quote(expression.group(3)) + "[\"']?\\s*>([^<]+)</span>").matcher(html);
        if (!array.find() || !span.find()) throw new MediaOfflineException("SA TV public player fields missing");
        String url = joinJsonArray(expression.group(1)) + joinJsonArray(array.group(1)) + StringEscapeUtils.unescapeHtml4(span.group(1));
        URI uri = URI.create(url);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || !uri.getHost().endsWith(".ncare.live") || !uri.getPath().endsWith(".m3u8")) {
            throw new MediaOfflineException("Unexpected SA TV public stream URL");
        }
        return url;
    }

    private static String resolveLink(String parent, String link) {
        URI base = URI.create(parent);
        URI resolved = base.resolve(link.trim());
        // Wowza child playlists/segments share the signature of their master.
        if (resolved.getRawQuery() == null && base.getRawQuery() != null) return resolved.toString() + "?" + base.getRawQuery();
        return resolved.toString();
    }

    @Override public List<Media> getMedia(String location) {
        if (!canHandle(location)) throw new MediaOfflineException("Unsupported Bangladesh location");
        String host = host(location);
        String url = host.equals("satv.tv") ? saStream(getContent(SA_PLAYER))
            : host.equals("radiofoorti.fm") ? "https://www.radiofoorti.fm/api/stream"
            : host.equals("dhakafm904.com") ? "http://118.179.219.244:8000/;"
            : publishedStream(resolveContent(location));
        // Let FFmpeg read Boishakhi's published HLS directly: the bundled Java 9
        // cannot validate that CDN's certificate chain. No TLS settings are changed.
        if (host.equals("boishakhionline.com")) {
            return new ArrayList<>(Collections.singletonList(new Video(host, url,
                new Video.VideoQuality(Quality.Type.LOW, 0, 0, 0), "", true)));
        }
        if (url.contains(".m3u8") && !host.equals("boishakhionline.com")) {
            String playlist = getContent(url);
            if (!playlist.trim().startsWith("#EXTM3U")) throw new MediaOfflineException("Bangladesh HLS response is not a playlist");
            if (playlist.contains("RESOLUTION=")) {
                List<Media> media = new M3U8VideoResolver(getWrappedContext()).findMedia(location, url, playlist,
                    (original,parent,child) -> resolveLink(parent, child));
                if (media.isEmpty()) throw new MediaOfflineException("No Bangladesh HLS variants found");
                return media;
            }
        }
        return new ArrayList<>(Collections.singletonList(new Audio(host, url, new Audio.AudioQuality(Quality.Type.HIGH), "", true)));
    }

    @Override protected Map<String,String> getHeaders(String location) {
        return Map.of("Referer", host(location).equals("satv.tv") ? SA_PLAYER : location);
    }

    @Override protected Map<String,String> getOptions(Media media) {
        Map<String,String> options = new LinkedHashMap<>();
        options.put("rw_timeout", "15000000");
        if (media.getUrl().contains(".m3u8")) {
            options.put("allowed_extensions", "ALL");
            options.put("allowed_segment_extensions", "ALL");
            options.put("extension_picky", "0");
        }
        return options;
    }
}
