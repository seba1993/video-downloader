package com.github.luischavez.videodownloader.app.configuration;

import com.github.luischavez.videodownloader.app.configuration.validation.ScheduleValidation;
import com.github.luischavez.videodownloader.configuration.BaseConfiguration;
import com.github.luischavez.videodownloader.configuration.validation.*;
import com.github.luischavez.videodownloader.schedule.Schedule;

import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

public class StreamConfiguration extends BaseConfiguration {

    static final long serialVersionUID = 1L;

    private boolean enabled;

    @Validable(value = NotEmptyValidation.class, name = "Alias")
    @Validable(value = UniqueValidation.class, name = "Alias")
    private String alias;

    @Validable(value = UrlValidation.class, name = "URL")
    @Validable(value = UniqueValidation.class, name = "URL")
    private String url;

    @Validable(value = NotEmptyValidation.class, name = "Type")
    @Validable(value = StringInValidation.class, name = "Type", params = {
            "Video", "Audio", "Audio MP3", "Audio Opus", "Video + Audio Opus"
    })
    private String type;

    @Validable(value = NotEmptyValidation.class, name = "Country")
    private String country;

    private int preferredQuality;

    private String timeZoneId;

    private boolean dailySplit;

    private LocalTime dailySplitAt;

    private boolean dailyPause;
    private LocalTime dailyPauseAt;
    private LocalTime dailyResumeAt;

    @Validable(value = NotEmptyValidation.class, name = "File Name")
    private String baseFileName;

    @Validable(value = NotEmptyValidation.class, name = "Destination")
    private String destinationPath;

    private boolean scheduleWhenAvailable;

    @Validable(value = ScheduleValidation.class, name = "Schedules")
    private List<Schedule> schedules;

    private boolean concatenate;

    @Validable(value = NotEmptyValidation.class, name = "Concatenate At", params = {"concatenate", "true"})
    private LocalTime concatenateAt;

    @Validable(value = NotEmptyValidation.class, name = "Concatenation Destination", params = {"concatenate", "true"})
    private String concatenationPath;

    @Validable(value = NotEmptyValidation.class, name = "Language")
    private String language;

    private boolean sub;

    //@Validable(value = NotEmptyValidation.class, name = "Translations", params = {"sub", "true"})
    private List<String> translations;

    public StreamConfiguration(long uid) {
        super(uid);
        schedules = new ArrayList<>();
        translations = new ArrayList<>();
    }

    public StreamConfiguration() {
        super();
        schedules = new ArrayList<>();
        translations = new ArrayList<>();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getAlias() {
        return alias;
    }

    public void setAlias(String alias) {
        this.alias = alias;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getCountry() {
        return country;
    }

    public void setCountry(String country) {
        this.country = country;
    }

    public int getPreferredQuality() {
        return preferredQuality;
    }

    public void setPreferredQuality(int preferredQuality) {
        this.preferredQuality = preferredQuality;
    }

    public String getTimeZoneId() {
        return timeZoneId == null || timeZoneId.trim().isEmpty()
                ? ZoneId.systemDefault().getId()
                : timeZoneId;
    }

    public void setTimeZoneId(String timeZoneId) {
        this.timeZoneId = timeZoneId;
    }

    public boolean isDailySplit() {
        return dailySplit;
    }

    public void setDailySplit(boolean dailySplit) {
        this.dailySplit = dailySplit;
    }

    public LocalTime getDailySplitAt() {
        return dailySplitAt == null ? LocalTime.MIDNIGHT : dailySplitAt;
    }

    public void setDailySplitAt(LocalTime dailySplitAt) {
        this.dailySplitAt = dailySplitAt;
    }

    public boolean isDailyPause() {
        return dailyPause;
    }

    public void setDailyPause(boolean dailyPause) {
        this.dailyPause = dailyPause;
    }

    public LocalTime getDailyPauseAt() {
        return dailyPauseAt == null ? LocalTime.MIDNIGHT : dailyPauseAt;
    }

    public void setDailyPauseAt(LocalTime dailyPauseAt) {
        this.dailyPauseAt = dailyPauseAt;
    }

    public LocalTime getDailyResumeAt() {
        return dailyResumeAt == null ? LocalTime.of(5, 0) : dailyResumeAt;
    }

    public void setDailyResumeAt(LocalTime dailyResumeAt) {
        this.dailyResumeAt = dailyResumeAt;
    }

    public void validateDailyPause() {
        if (isDailyPause() && getDailyPauseAt().equals(getDailyResumeAt())) {
            throw new IllegalArgumentException("Daily pause and resume times must be different");
        }
    }

    public String getBaseFileName() {
        return baseFileName;
    }

    public void setBaseFileName(String baseFileName) {
        this.baseFileName = baseFileName;
    }

    public String getDestinationPath() {
        return destinationPath;
    }

    public void setDestinationPath(String destinationPath) {
        this.destinationPath = destinationPath;
    }

    public boolean isScheduleWhenAvailable() {
        return scheduleWhenAvailable;
    }

    public void setScheduleWhenAvailable(boolean scheduleWhenAvailable) {
        this.scheduleWhenAvailable = scheduleWhenAvailable;
    }

    public List<Schedule> getSchedules() {
        return schedules;
    }

    public void setSchedules(List<Schedule> schedules) {
        this.schedules = schedules;
    }

    public boolean isConcatenate() {
        return concatenate;
    }

    public void setConcatenate(boolean concatenate) {
        this.concatenate = concatenate;
    }

    public LocalTime getConcatenateAt() {
        return concatenateAt;
    }

    public void setConcatenateAt(LocalTime concatenateAt) {
        this.concatenateAt = concatenateAt;
    }

    public String getConcatenationPath() {
        return concatenationPath;
    }

    public void setConcatenationPath(String concatenationPath) {
        this.concatenationPath = concatenationPath;
    }

    public boolean isSub() {
        return sub;
    }

    public void setSub(boolean sub) {
        this.sub = sub;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public List<String> getTranslations() {
        return translations;
    }

    public void setTranslations(List<String> translations) {
        this.translations = translations;
    }

    public void copy(StreamConfiguration streamConfiguration) {
        setEnabled(streamConfiguration.isEnabled());
        setCountry(streamConfiguration.getCountry());
        setAlias(streamConfiguration.getAlias());
        setUrl(streamConfiguration.getUrl());
        setType(streamConfiguration.getType());
        setPreferredQuality(streamConfiguration.getPreferredQuality());
        setTimeZoneId(streamConfiguration.getTimeZoneId());
        setDailySplit(streamConfiguration.isDailySplit());
        setDailySplitAt(streamConfiguration.getDailySplitAt());
        setDailyPause(streamConfiguration.isDailyPause());
        setDailyPauseAt(streamConfiguration.getDailyPauseAt());
        setDailyResumeAt(streamConfiguration.getDailyResumeAt());
        setBaseFileName(streamConfiguration.getBaseFileName());
        setDestinationPath(streamConfiguration.getDestinationPath());
        setScheduleWhenAvailable(streamConfiguration.isScheduleWhenAvailable());
        setSchedules(streamConfiguration.getSchedules());
        setConcatenate(streamConfiguration.isConcatenate());
        setConcatenateAt(streamConfiguration.getConcatenateAt());
        setConcatenationPath(streamConfiguration.getConcatenationPath());
        setSub(streamConfiguration.isSub());
        setLanguage(streamConfiguration.getLanguage());
        setTranslations(streamConfiguration.getTranslations());
    }
}
