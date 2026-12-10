package com.github.luischavez.videodownloader.support;

import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.task.Task;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public abstract class FFMPEGSupport extends BaseSupport {

    private static final Pattern LINK_PATTERN = Pattern.compile("(?<link>(https?):\\\\?\\/\\\\?\\/[-a-zA-Z0-9+&@#\\/%?=~_|!:,.\\*;\\[\\]\\\\]*[-a-zA-Z0-9+&@#\\/%=~_|\\[\\]\\\\\\*])");

    public FFMPEGSupport(Context context) {
        super(context);
    }

    protected Map<String, String> getOptions(Media media) {
        return Map.of();
    }

    protected Map<String, String> getHeaders(String location) {
        return Map.of("Referer", LocationRequestUtils.sanitize(location));
    }

    protected String getVideoCopyCodec(Media media) {
        return media instanceof Video ? "-c:v copy" : "";
    }

    protected String getAudioCopyCodec(Media media) {
        return media instanceof Video ? "-c:a copy" : "-vn -f mp3";
    }

    protected String getOutputExtension(Media media) {
        return media instanceof Video ? "mkv" : "mp3";
    }

    protected String getOutputFile(Media media, String baseFileName, String destinationPath) {
        final String extension = getOutputExtension(media);
        final String fileName = String.format("%s.%s", baseFileName, extension);
        final String filePath = buildPath(destinationPath, fileName);

        return filePath;
    }

    protected String getOutputFile(Media media, String baseFileName,
                                   String destinationPath, boolean audioOnly) {
        if (!audioOnly) {
            return getOutputFile(media, baseFileName, destinationPath);
        }

        return buildPath(destinationPath, String.format("%s.mp3", baseFileName));
    }

    protected String getAudioOutputFile(String baseFileName, String destinationPath, String extension) {
        return buildPath(destinationPath, String.format("%s.%s", baseFileName, extension));
    }

    protected String getVideoOutputFile(String baseFileName, String destinationPath) {
        return buildPath(destinationPath, String.format("%s.mkv", baseFileName));
    }

    protected String generateAudioCommand(String location, Media media, String outputFile) {
        final Map<String, String> commandHeaders = new HashMap<>();
        commandHeaders.putAll(getHeaders(location));
        commandHeaders.putAll(LocationRequestUtils.extractHeaders(location));
        commandHeaders.putAll(LocationRequestUtils.extractHeaders(media.getUrl()));

        final String options = getOptions(media).entrySet().stream()
                .map(entry -> String.format("-%s %s", entry.getKey(), entry.getValue()))
                .collect(Collectors.joining(" "));

        final String headers = commandHeaders.isEmpty()
                ? ""
                : String.format("-headers \"%s\"",
                commandHeaders.entrySet().stream()
                        .map(entry -> String.format("%s: %s", entry.getKey(), entry.getValue()))
                        .collect(Collectors.joining("\\r\\n")));

        final String url = LocationRequestUtils.sanitize(media.getUrl());

        return String.format(
                "ffmpeg -nostdin -xerror %s %s -i \"%s\" -map 0:a:0 -vn -c:a libmp3lame -b:a 128k -f mp3 \"%s\"",
                options, headers, url, outputFile
        );
    }

    protected String generateOpusCommand(String location, Media media, String outputFile) {
        final Map<String, String> commandHeaders = new HashMap<>();
        commandHeaders.putAll(getHeaders(location));
        commandHeaders.putAll(LocationRequestUtils.extractHeaders(location));
        commandHeaders.putAll(LocationRequestUtils.extractHeaders(media.getUrl()));

        final String options = getOptions(media).entrySet().stream()
                .map(entry -> String.format("-%s %s", entry.getKey(), entry.getValue()))
                .collect(Collectors.joining(" "));

        final String headers = commandHeaders.isEmpty()
                ? ""
                : String.format("-headers \"%s\"",
                commandHeaders.entrySet().stream()
                        .map(entry -> String.format("%s: %s", entry.getKey(), entry.getValue()))
                        .collect(Collectors.joining("\\r\\n")));

        final String url = LocationRequestUtils.sanitize(media.getUrl());

        return String.format(
                "ffmpeg -nostdin -xerror %s %s -i \"%s\" -map 0:a:0 -vn -ac 2 -ar 48000 "
                        + "-c:a libopus -application audio -b:a 64k -vbr on "
                        + "-compression_level 10 -frame_duration 60 -f opus \"%s\"",
                options, headers, url, outputFile
        );
    }

    protected String generateVideoAndOpusCommand(String location, Media media,
                                                  String videoOutputFile,
                                                  String opusOutputFile) {
        return generateCommand(location, media, videoOutputFile)
                + String.format(
                " -map 0:a:0 -vn -ac 2 -ar 48000 -c:a libopus -application audio "
                        + "-b:a 64k -vbr on -compression_level 10 -frame_duration 60 "
                        + "-f opus \"%s\"",
                opusOutputFile);
    }

    protected String generateCommand(String location, Media media, String outputFile) {
        final Map<String, String> commandHeaders = new HashMap<>();
        commandHeaders.putAll(getHeaders(location));
        commandHeaders.putAll(LocationRequestUtils.extractHeaders(location));

        final String options = getOptions(media).entrySet().stream()
                .map(entry -> String.format("-%s %s", entry.getKey(), entry.getValue()))
                .collect(Collectors.joining(" "));

        final String headers = commandHeaders.isEmpty()
                ? ""
                : String.format("-headers \"%s\"",
                commandHeaders.entrySet().stream()
                        .map(entry -> String.format("%s: %s", entry.getKey(), entry.getValue()))
                        .collect(Collectors.joining("\\r\\n")));

        final String url = LocationRequestUtils.sanitize(media.getUrl());

        final String videoCopyCodec = getVideoCopyCodec(media);
        final String audioCopyCodec = getAudioCopyCodec(media);

        return String.format("ffmpeg -nostdin -xerror %s %s -i \"%s\" %s %s \"%s\"",
                options, headers, url, videoCopyCodec, audioCopyCodec, outputFile);
    }

    protected String addDurationLimit(String command, String outputFile, long durationSeconds) {
        return addDurationLimit(command, Collections.singletonList(outputFile), durationSeconds);
    }

    protected String addDurationLimit(String command, List<String> outputFiles, long durationSeconds) {
        if (durationSeconds <= 0L) {
            return command;
        }

        String limitedCommand = command;
        for (String outputFile : outputFiles) {
            String quotedOutput = String.format("\"%s\"", outputFile);
            int outputIndex = limitedCommand.lastIndexOf(quotedOutput);
            if (outputIndex >= 0) {
                limitedCommand = limitedCommand.substring(0, outputIndex)
                        + String.format("-t %d ", durationSeconds)
                        + limitedCommand.substring(outputIndex);
            }
        }
        return limitedCommand;
    }

    private String limitDualCapture(String command, List<String> outputFiles, long durationSeconds) {
        String inputOption = " -i \"";
        int input = command.indexOf(inputOption);
        if (durationSeconds > 0L && input >= 0 && input == command.lastIndexOf(inputOption)) {
            // An output -t seeds the MKV header with a duration that survives a forced stop.
            return command.substring(0, input) + " -t " + durationSeconds + command.substring(input);
        }
        return addDurationLimit(command, outputFiles, durationSeconds);
    }

    protected abstract String resolveContent(String location) throws MediaOfflineException;

    protected boolean isValidLink(String link) {
        return link.toUpperCase().contains(".M3U8");
    }

    @Override
    protected String[] getLinks(String location) throws MediaOfflineException {
        if (isValidLink(location)) {
            return new String[]{location};
        }

        final String content = resolveContent(location);

        ArrayList<String> links = new ArrayList<>();

        Matcher matcher = LINK_PATTERN.matcher(content);
        while (matcher.find()) {
            String link = matcher.group("link");

            if (link.contains("\\/")) {
                link = link.replaceAll("\\\\/", "/");
            }

            if (!isValidLink(link)) continue;

            if (!links.contains(link)) {
                links.add(link);
            }
        }

        return links.toArray(new String[0]);
    }

    @Override
    public String buildMediaLink(String location, String parentLink, String mediaLink) {
        if (mediaLink.contains("\\/")) {
            mediaLink = mediaLink.replaceAll("\\\\/", "/");
        }

        // Let BaseSupport resolve relative / protocol-relative links against the parent playlist URL.
        String resolved = super.buildMediaLink(location, parentLink, mediaLink);
        if (resolved == null) return null;

        if (!resolved.startsWith("http://") && !resolved.startsWith("https://")) {
            return null;
        }

        return resolved;
    }

    @Override
    public Task generateTask(String location, Media media, Map<String, Object> params) {
        final String baseFileName = params.get("base_file_name").toString();
        final String destinationPath = params.get("destination_path").toString();
        final String outputType = String.valueOf(params.getOrDefault("output_type", "Video"));
        final boolean audioMp3 = "Audio".equalsIgnoreCase(outputType)
                || "Audio MP3".equalsIgnoreCase(outputType);
        final boolean audioOpus = "Audio Opus".equalsIgnoreCase(outputType);
        final boolean videoAndAudioOpus = "Video + Audio Opus".equalsIgnoreCase(outputType);

        final List<String> outputFiles;
        final String outputFile;
        String command;

        if (audioMp3) {
            outputFile = getAudioOutputFile(baseFileName, destinationPath, "mp3");
            outputFiles = Collections.singletonList(outputFile);
            command = generateAudioCommand(location, media, outputFile);
        } else if (audioOpus) {
            outputFile = getAudioOutputFile(baseFileName, destinationPath, "opus");
            outputFiles = Collections.singletonList(outputFile);
            command = generateOpusCommand(location, media, outputFile);
        } else if (videoAndAudioOpus) {
            outputFile = getVideoOutputFile(baseFileName, destinationPath);
            String opusOutputFile = getAudioOutputFile(baseFileName, destinationPath, "opus");
            outputFiles = Arrays.asList(outputFile, opusOutputFile);
            command = generateVideoAndOpusCommand(location, media, outputFile, opusOutputFile);
        } else {
            outputFile = getOutputFile(media, baseFileName, destinationPath);
            outputFiles = Collections.singletonList(outputFile);
            command = generateCommand(location, media, outputFile);
        }

        Object durationValue = params.get("max_duration_seconds");
        if (durationValue != null) {
            try {
                long seconds = Long.parseLong(durationValue.toString());
                command = videoAndAudioOpus
                        ? limitDualCapture(command, outputFiles, seconds)
                        : addDurationLimit(command, outputFiles, seconds);
            } catch (NumberFormatException ignored) {
                // Invalid optional duration keeps the original command.
            }
        }

        return new FFMPEGTask(getWrappedContext(), media, command, outputFiles, destinationPath);
    }
}
