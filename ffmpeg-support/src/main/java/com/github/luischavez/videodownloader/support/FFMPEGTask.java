package com.github.luischavez.videodownloader.support;

import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.task.LocalProcessTask;
import com.github.luischavez.videodownloader.util.PlatformUtils;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class FFMPEGTask extends LocalProcessTask {

    private final Media media;
    private final String command;
    private final String fileName;
    private final List<String> fileNames;
    private final String destinationPath;

    public FFMPEGTask(Context context, Media media,
                      String command,
                      String fileName, String destinationPath) {
        super(context);

        this.media = media;

        this.command = command;

        this.fileName = fileName;
        this.fileNames = Collections.singletonList(fileName);
        this.destinationPath = destinationPath;
    }

    public FFMPEGTask(Context context, Media media,
                      String command,
                      List<String> fileNames, String destinationPath) {
        super(context);

        if (fileNames == null || fileNames.isEmpty()) {
            throw new IllegalArgumentException("at least one output file is required");
        }

        this.media = media;
        this.command = command;
        this.fileNames = Collections.unmodifiableList(new ArrayList<>(fileNames));
        this.fileName = this.fileNames.get(0);
        this.destinationPath = destinationPath;
    }

    public Media getMedia() {
        return media;
    }

    public String getCommand() {
        return command;
    }

    public String getFileName() {
        return fileName;
    }

    public List<String> getFileNames() {
        return fileNames;
    }

    public String getDestinationPath() {
        return destinationPath;
    }

    @Override
    public String details() {
        return media.getQuality().toString();
    }

    @Override
    protected ProcessBuilder buildCommand() throws Exception {
        File folderFile = new File(getDestinationPath());
        if (!folderFile.exists()) Files.createDirectories(folderFile.toPath());

        ArrayList<String> command = new ArrayList<>();
        command.add(PlatformUtils.isWindowsHost() ? "cmd.exe" : "sh");
        command.add(PlatformUtils.isWindowsHost() ? "/c" : "-c");
        command.add(String.format("%s", getCommand()));

        ProcessBuilder processBuilder = new ProcessBuilder();
        processBuilder.command(command.toArray(new String[0]));

        return processBuilder;
    }
}
