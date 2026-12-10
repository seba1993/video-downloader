public class YouTubeSupportLoader {

    public Class<?>[] load() {
        return new Class<?>[] {
                YouTubeDLTask.class,
                YtDlpProcessRunner.class
        };
    }
}
