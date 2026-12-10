# Bangladesh recording sources

The pilot contains 20 configurations: 12 YouTube channels, two broadcaster HLS
players and six radio websites. `signals.json` stores stable channel/page URLs,
not expiring signed manifests. It does not contain credentials.

Defaults for this installation:

- Country: `Bangladesh`; language: `Bengali`.
- Output: `Video` for the 14 TV sources (MKV with its original audio, no separate Opus).
- Preferred TV input: 360p, when the existing resolver offers it.
- Six audio-only radios remain `Audio Opus` (the shared 64 kbps encoder).
- Destination: `D:\Servidor\Signals\Bangladesh`.
- Time zone: `Asia/Dhaka`; daily split enabled at local `00:00`; no daily pause.
- All 20 enabled. This is configuration, not a guarantee that all channels are live.

## Plugin boundary

`BangladeshSupport.jar` handles only the exact eight broadcaster page URLs in
`BangladeshSupport.PATHS`. The 12 YouTube configurations use the existing
`YouTubeSupport.jar`, with no change to its cookie/client/refresh behavior.
Existing plugins and recordings for other countries are not modified.

The plugin reads published stream URLs from the radio/Boishakhi pages. Foorti's
published frontend uses `/api/stream`. Dhaka FM uses the direct endpoint observed
in its official page; Java 9 rejects that website's TLS SNI handshake, so resolving
the page is not required for that particular radio. Update that endpoint if its
official page changes it.

SA TV uses its publicly embedded MCaster player. Function/variable/span names are
randomized on each response, so the plugin reconstructs the player's string/array
concatenation without executing JavaScript. It fetches a fresh signed URL on each
resolution and uses the player Referer. HLS variants are exposed when advertised;
the scheduler's existing minimum-quality policy applies. The observed SA TV
source offered only 1080p: Opus output does not imply 144p input bandwidth.

Boishakhi's published CDN fails certificate validation under the bundled Java 9.
Its HLS URL is passed directly to FFmpeg, as other direct media sources are; no
Java TLS validation or trust-store settings are weakened. Its input resolution
is not controlled by the preferred quality configuration when the source lacks
video resolution metadata. The plugin now preserves its video capability so
Video mode produces MKV rather than falling back to MP3.

HTTP page/playlist reads have connect/read deadlines, a 2.5 MB response limit and
closed connections. HLS fragment extension options are enabled only for HLS
inputs, because MCaster publishes media segments with nonstandard extensions.

## Build and Test

From the repository:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\build-bangladesh-support.ps1
```

This builds `bangladesh-support\target\BangladeshSupport.jar` and runs the isolated
fixture tests. It does not install the JAR or start the downloader. Tests check
scope boundaries, URL decoding, randomized player fields, relative HLS variants,
Opus commands and daily duration limits.

`BangladeshLiveProbe` can resolve sources or, using `--record=OUTPUT_FOLDER`, record
eight-second Opus samples through actual generated FFmpeg commands. It never
invokes Downloader.main, starts managers or modifies the PID registry.

## Install / Import

Close the portable downloader before installing its new JAR or importing offline.
Copy the built JAR into both `supports\BangladeshSupport.jar` and
`..\nuevabranch\supports\BangladeshSupport.jar`; back up any existing copy first.
Do not rebuild Downloader.jar or replace other supports for this feature.

`tools\ImportBangladeshSignals.java` is an offline-only, append-only importer.
It validates/registers new configurations through `BaseConfigurationManager`,
preflights all 20 entries, backs up all existing BINs and verifies their bytes are
unchanged after adding new files. Existing alias/URL conflicts cause failure.
Its dry run is the default; `execute` explicitly enables writing.

```powershell
& 'C:\Program Files\Java\jdk-9.0.4\bin\javac.exe' -cp '..\nuevabranch\Downloader.jar' -d app\target tools\ImportBangladeshSignals.java
& '..\nuevabranch\runtime\bin\java.exe' -cp 'app\target;..\nuevabranch\Downloader.jar' ImportBangladeshSignals '..\nuevabranch\configurations' 'bangladesh-support\signals.json'
# Only while the downloader is closed, repeat the Java command with execute appended.
```

## Pilot Evidence and Limits

Discovery/results: `output\bangladesh-20261109\REPORT.md` and corresponding JSONs.
Fresh destination samples: `D:\Servidor\Signals\Bangladesh\_pruebas`.
The 20 sources succeeded during initial short tests, but a subsequent trial had
intermittent YouTube failures for NTV, Star News and Channel One. Their enabled
configurations are not proof of current recording: check API status and actual
output-file growth. The API exposes last errors and progress measurements.

yt-dlp warned that Firefox account cookies had expired/rotated even in successful
tests. It also warned the bundled version was older than 90 days. Neither cookies
nor yt-dlp were modified as part of the Bangladesh work; no anonymous fallback
was introduced. Refresh authentication/update tooling separately if needed.

The unavailable/unverified remaining entries from the original 47-source list
were not imported. Radio Bhumi's supplied domain redirected to a gambling site;
it must not be treated as an official station source.
