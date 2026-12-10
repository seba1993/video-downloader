package com.github.luischavez.videodownloader.app.task;

import java.util.Arrays;
import com.github.luischavez.videodownloader.support.Audio;
import com.github.luischavez.videodownloader.support.Media;
import com.github.luischavez.videodownloader.support.Quality;
import com.github.luischavez.videodownloader.support.Video;

public class VideoHeightSelectionTest {
    public static void main(String[] args) {
        Media low = video(144);
        Media below = video(240);
        Media exact = video(360);
        Media next = video(480);
        Media high = video(720);
        Media unknown = video(0);
        Media audio = new Audio("audio", "audio", new Audio.AudioQuality(Quality.Type.HIGH), "", true);

        expect(exact, high, low, next, exact);
        expect(next, high, low, next);
        expect(below, below, low, unknown);
        expect(unknown, audio, unknown);
        expect(audio, audio);
        expect(exact, audio, exact, video(360));
        System.out.println("Video height selection passed");
    }

    private static Media video(int height) {
        return new Video("video", "video", new Video.VideoQuality(Quality.Type.HIGH, 0, height, 0), "", true);
    }

    private static void expect(Media expected, Media... variants) {
        Media actual = ScheduleStreamTask.selectVideoHeight(Arrays.asList(variants), 360);
        if (actual != expected) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
