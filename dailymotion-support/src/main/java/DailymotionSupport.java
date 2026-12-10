import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.support.Audio;
import com.github.luischavez.videodownloader.support.FFMPEGSupport;
import com.github.luischavez.videodownloader.support.M3U8VideoResolver;
import com.github.luischavez.videodownloader.support.Media;
import com.github.luischavez.videodownloader.support.MediaOfflineException;
import com.github.luischavez.videodownloader.support.MediaNotFoundException;
import com.github.luischavez.videodownloader.support.MediaResolver;
import com.github.luischavez.videodownloader.support.Quality;
import com.github.luischavez.videodownloader.support.Video;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class DailymotionSupport extends FFMPEGSupport {

    private static final Pattern DAILYMOTION_VIDEO_ID_PATTERN = Pattern.compile("\\\"dm_player_live_dailymotion\\\":.*\\\"video_id\\\":\\\"(?<id>.[^\"]+)\\\"");

    private static final String DAILYMOTION_M3U8_ENDPOINT = "https://www.dailymotion.com/player/metadata/video/%s";
    private static final String CNEWS_DAILYMOTION_URL = "https://www.dailymotion.com/video/x3b68jn";
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36";
    private static final String SPLIT_MAP = " -map 0:v:0 -map 1:a:0 ";
    private static final String INPUT_OPTION = " -i \"";

    private static final class CnewsVideo extends Video {
        private final String audioUrl;

        private CnewsVideo(String url, VideoQuality quality, String audioUrl) {
            super("CNews", url, quality, "", true);
            this.audioUrl = audioUrl;
        }
    }

    public DailymotionSupport(Context context) {
        super(context);
    }

    @Override
    protected Pattern[] getLocationPatterns() {
        return patterns(
                Pattern.compile("^https?://.*cnews\\.fr.*$"),
                Pattern.compile("^https?://.*dailymotion\\.com/video/(?<video>.+)$"));
    }

    @Override
    protected MediaResolver[] getMediaResolvers() {
        return resolvers(new M3U8VideoResolver(getWrappedContext()));
    }

    @Override
    protected Map<String, String> getHeaders(String location) {
        if (isCnewsLocation(location)) {
            return Map.of("User-Agent", USER_AGENT);
        }

        return Map.of();
    }

    private boolean isCnewsLocation(String location) {
        return location != null && (location.contains("cnews.fr") || location.contains("dailymotion.com/video/x3b68jn"));
    }

    private List<Media> resolveMediaWithYtDlp(String location) throws MediaOfflineException, MediaNotFoundException {
        final String workingDirectory = getWrappedContext().getWorkingDir();
        final File youtubeDirectory = new File(buildPath(workingDirectory, "youtube"));
        final File executableFile = new File(youtubeDirectory, "yt-dlp.exe");

        try {
            ProcessBuilder processBuilder = new ProcessBuilder(
                    executableFile.getPath(),
                    "--ignore-config",
                    "--socket-timeout", "8",
                    "--retries", "0",
                    "--extractor-retries", "0",
                    "--dump-single-json",
                    "--no-warnings",
                    "--skip-download",
                    location
            );
            processBuilder.directory(youtubeDirectory);
            processBuilder.redirectErrorStream(true);

            Process process = processBuilder.start();
            StringBuilder output = new StringBuilder();

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;

                while ((line = reader.readLine()) != null) {
                    output.append(line).append('\n');
                }
            }

            int exitCode = process.waitFor();

            if (process.isAlive()) {
                process.destroyForcibly();
            }

            if (exitCode != 0 || output.length() == 0) {
                throw new MediaOfflineException(String.format("yt-dlp failed for location %s", location));
            }

            return parseCnewsFormats(JsonParser.parseString(output.toString()).getAsJsonObject());
        } catch (MediaOfflineException | MediaNotFoundException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new MediaOfflineException(String.format("yt-dlp request failed for location %s", location), ex);
        }
    }

    static List<Media> parseCnewsFormats(JsonObject json) throws MediaNotFoundException {
        JsonArray formats = json.getAsJsonArray("formats");
        List<Media> medias = new ArrayList<>();
        String audio = null;
        int bestAudioRank = -1;
        if (formats != null) {
            for (JsonElement entry : formats) {
                if (!entry.isJsonObject()) continue;
                JsonObject f = entry.getAsJsonObject();
                String url = hlsUrl(f);
                if (url == null || !"none".equals(field(f, "vcodec")) || "none".equals(field(f, "acodec"))) continue;
                String id = field(f, "format_id");
                boolean french = id.endsWith("-fre") || "fr".equals(field(f, "language"));
                int rank = (french ? 2 : 0) + (id.contains("backup") ? 0 : 1);
                if (rank > bestAudioRank) {
                    audio = url;
                    bestAudioRank = rank;
                }
            }
            for (JsonElement entry : formats) {
                if (!entry.isJsonObject()) continue;
                JsonObject f = entry.getAsJsonObject();
                String url = hlsUrl(f);
                int height = number(f, "height");
                int width = number(f, "width");
                if (url == null || height <= 0 || width <= 0 || "none".equals(field(f, "vcodec"))) continue;
                String codec = field(f, "acodec");
                boolean muxed = !codec.isEmpty() && !"none".equals(codec);
                if (!muxed && audio == null) continue;
                Quality.Type type = height >= 720 ? Quality.Type.HIGH : height >= 360 ? Quality.Type.MEDIUM : Quality.Type.LOW;
                medias.add(new CnewsVideo(url, new Video.VideoQuality(type, width, height,
                        number(f, "tbr") * 1000), muxed ? null : audio));
            }
        }
        if (medias.isEmpty()) throw new MediaNotFoundException("CNews: no video variant with audio");
        return medias;
    }

    private static String field(JsonObject obj, String name) {
        JsonElement value = obj.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static int number(JsonObject obj, String name) {
        JsonElement value = obj.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                ? value.getAsInt() : 0;
    }

    private static String hlsUrl(JsonObject format) {
        if (!field(format, "protocol").startsWith("m3u8")) return null;
        try {
            URI uri = URI.create(field(format, "url"));
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
                    && uri.getFragment() == null && uri.getHost().toLowerCase(java.util.Locale.ROOT).endsWith(".dmcdn.net")) {
                return uri.toASCIIString();
            }
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        return null;
    }

    @Override
    protected String[] getLinks(String location) throws MediaOfflineException {
        if (isCnewsLocation(location)) {
            return new String[0];
        }

        String[] links = super.getLinks(location);

        return Arrays.asList(links).stream()
                .filter(link -> link.contains("sec="))
                .collect(Collectors.toList())
                .toArray(new String[0]);
    }

    @Override
    public String buildMediaLink(String location, String parentLink, String mediaLink) {
        String[] split = mediaLink.split("\\.m3u8");
        mediaLink = split[0] + ".m3u8";

        return super.buildMediaLink(location, parentLink, mediaLink);
    }

    @Override
    protected String generateCommand(String location, Media media, String outputFile) {
        String command = super.generateCommand(location, media, outputFile);
        if (!(media instanceof CnewsVideo)) return command;
        String audio = ((CnewsVideo) media).audioUrl;
        String inputs = audio == null ? " -map 0:v:0 -map 0:a:0 " :
                " -rw_timeout 12000000 -user_agent \"" + USER_AGENT + "\" -i \"" + audio + "\"" + SPLIT_MAP;
        return command.replace(" -c:v copy -c:a copy ",
                inputs + "-c:v copy -c:a aac -profile:a aac_low -b:a 128k ");
    }

    @Override
    protected Map<String, String> getOptions(Media media) {
        return media instanceof CnewsVideo ? Map.of("rw_timeout", "12000000") : super.getOptions(media);
    }

    @Override
    protected String generateVideoAndOpusCommand(String location, Media media, String video, String opus) {
        String command = super.generateVideoAndOpusCommand(location, media, video, opus);
        return command.contains(SPLIT_MAP) ? command.replace(" -map 0:a:0 -vn ", " -map 1:a:0 -vn ") : command;
    }

    @Override
    protected String generateOpusCommand(String location, Media media, String outputFile) {
        return super.generateOpusCommand(location, audioInput(media), outputFile);
    }

    @Override
    protected String generateAudioCommand(String location, Media media, String outputFile) {
        return super.generateAudioCommand(location, audioInput(media), outputFile);
    }

    private Media audioInput(Media media) {
        if (!(media instanceof CnewsVideo) || ((CnewsVideo) media).audioUrl == null) return media;
        return new Audio("CNews", ((CnewsVideo) media).audioUrl, new Audio.AudioQuality(Quality.Type.HIGH), "", true);
    }

    @Override
    protected String addDurationLimit(String command, List<String> outputFiles, long seconds) {
        // Bound both inputs without pre-filling the MKV duration with the scheduled limit.
        if (seconds > 0 && command.contains(SPLIT_MAP)) {
            return command.replace(INPUT_OPTION, " -t " + seconds + INPUT_OPTION);
        }
        return super.addDurationLimit(command, outputFiles, seconds);
    }

    @Override
    public List<Media> getMedia(String location) throws MediaNotFoundException, MediaOfflineException {
        if (isCnewsLocation(location)) {
            return resolveMediaWithYtDlp(CNEWS_DAILYMOTION_URL);
        }

        return super.getMedia(location);
    }

    @Override
    protected String resolveContent(String location) throws MediaOfflineException {
        Matcher dailymotionPageMatcher = getLocationPatterns()[1].matcher(location);

        String videoId = null;
        if (dailymotionPageMatcher.matches()) {
            videoId = dailymotionPageMatcher.group("video");
        } else {
            String content = getContent(location);

            Matcher matcher = DAILYMOTION_VIDEO_ID_PATTERN.matcher(content);
            if (matcher.find()) {
                videoId = matcher.group("id");
            }
        }

        if (videoId != null) {
            String m3u8Endpoint = String.format(DAILYMOTION_M3U8_ENDPOINT, videoId);

            return getContent(m3u8Endpoint);
        }

        return "";
    }
}
