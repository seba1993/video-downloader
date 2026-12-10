# Recording Reliability

## Scheduling

The scheduler submits source resolution to eight bounded daemon workers. Health
checks and scheduled stops use a separate two-worker lane. Only one operation
per stream UID can be queued or running, including across schedule replacement.
Queued work rechecks its schedule identity and time window before running.
Full queues leave work eligible for the next existing scheduler cycle; they do
not run it on the manager thread. This does not change the scheduler interval.

Task startup is excluded from the task manager's cleanup sweep. PID storage is
synchronized, and GUI log updates are delivered on Swing's event thread.
The plugin loader registers all JAR resources before defining support classes,
so inherited supports do not depend on filesystem/hash-map loading order.

## HTTP

BaseSupport's Apache client and GenericSupport's URL connections use a 10-second
connection timeout and a 15-second read timeout. Responses, request streams and
connections are closed on success and failure. Each timeout bounds an individual
connection/read, not an entire multi-request resolution. No fixed delay is added
to successful requests. SMTP notifications also have bounded connection/read/write
timeouts so that a mail failure cannot occupy a worker indefinitely.

The optional JVM properties `downloader.http.connectTimeoutMillis` and
`downloader.http.readTimeoutMillis` accept positive values up to 120000. They
affect Java extraction requests, not FFmpeg, yt-dlp or independently implemented
third-party plugins. Invalid values fall back to the defaults.

## Capture Progress

Each scheduled FFmpeg capture tracks the byte size of every output separately.
New processes start as `starting`, not verified `recording`. Observed output
growth changes the progress state to `recording`. A growing MKV does not hide a
stalled Opus in dual-output mode.

After 180 seconds without growth in any output, the capture is marked `stalled`;
its process is stopped through TaskManager, without deleting output files. Only
that stream is resolved again on a later scheduler cycle. The restart receives
a fresh grace period. This window allows buffered Opus writes; it is not a
guarantee of audio validity, continuity, A/V synchronization or full coverage.
File-size changes are not ffprobe validation. Non-FFmpeg tasks, including the
special RadioCut task, remain `unmonitored` by this particular detector.

## Diagnostics

`GET /api/streams` and `GET /api/streams/{uid}` additionally return:

- `progressState`, `resolving`, `attemptCount`;
- `lastAttemptAt`, `lastAttemptFinishedAt`;
- `lastError`, `lastErrorAt` (last historical error, retained after recovery);
- `lastProgressAt`, `noProgressMillis`, `outputBytes`;
- `stallTimeoutSeconds`, `stallRestartCount`.

Timestamps are UTC ISO-8601. These diagnostics are in memory for this schedule
instance: a restart or rebuilding settings resets them. They are not a durable
recording ledger. Diagnostics redact URLs and common credential fields; never
paste credentials or signed media links into public logs.

The API now distinguishes `starting`, `resolving`, `error` and `stalled` from
`waiting`/`recording`. A consumer must not interpret the absence of `recording`
as proof that a file is closed; use process exit and the existing delivery
contract. The mobile panel shows attempt/progress timestamps and the last error.
Swing shows the new states and exposes attempt/error details on row hover.

## Build And Verify

Run from PowerShell with JDK 9's javac on PATH:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/build-recording-reliability.ps1
```

The script compiles changed classes against the existing portable, runs synthetic
tests, and patches copies of Downloader.jar and GenericSupport.jar under
`app/target/recording-reliability`. It never calls Downloader.main (which kills
registered capture PIDs), starts real recordings, or replaces the running app.
Packaged smoke tests load the real plugins and test an isolated authenticated
API with synthetic managers. No real stream or account is used in these tests.

Install both JARs together only with the Downloader closed and keep backups of
both originals. Do not change `.bin` configurations to install this correction.
No configuration serialization fields or output modes were changed.
