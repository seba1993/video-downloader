# Radio La Red

`LaRedSupport` handles `https://www.lared.am/` and the equivalent bare host.
The official site's `td-player` publishes station `LA_RED_AM910`; the support
validates its StreamTheWorld AAC playlist and records through the provider's
redirect endpoint, without pinning a temporary CDN server.

Outputs: `Audio MP3` (128 kbps) and `Audio Opus` (64 kbps VBR). Legacy `Audio`
maps to MP3. Video modes are rejected because this source is audio-only.
The shared FFmpeg implementation retains duration limits and daily rotation.
RadioCut configurations are not modified by installing this plugin.

Build with `mvn -f lared-support/pom.xml package` after installing the internal
FFmpeg/core dependencies. Copy the resulting module JAR as `LaRedSupport.jar`
to `supports/` and the portable's `supports/`. The support class and loader
must both be present. A new plugin can be discovered by the existing manager;
restart if it has not appeared yet. Run `LaRedSupportTest` for offline checks,
or `LaRedSupportTest --live` for provider resolution.
