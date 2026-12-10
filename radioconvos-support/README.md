# Radio Con Vos

`RadioConVosSupport` handles `https://radioconvos.com.ar/streaming/`.
It extracts the station's `server*.stweb.tv/rcvos/live/*.m3u8` URL from the
official page and validates the audio-only HLS playlist. Supported output
modes are `Audio MP3`, legacy `Audio`, and `Audio Opus`.

Build with `mvn -f radioconvos-support/pom.xml package` after installing the
internal dependencies; deploy as `RadioConVosSupport.jar` in both `supports/`
folders. `RadioAudioSupportTest` covers this plugin and the direct Mitre audio
player; `--live` also checks both current sources. The test requires the
Radiomitre support classes on its classpath.

Installing the plugin does not replace existing YouTube configurations.
