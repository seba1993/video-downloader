# Downloader Remote API

The remote API is embedded in `Downloader.jar` and uses the same managers as the
Swing interface. It never edits serialized configuration files directly.

## Configuration

Create `remote-api.properties` next to `Downloader.jar`:

```properties
enabled=true
bind=0.0.0.0
port=8787
token=replace-with-a-long-random-token
```

- `enabled`: starts the server when `true`.
- `bind`: use `127.0.0.1` for local access or `0.0.0.0` for LAN/VPN access.
- `port`: HTTP port, `8787` by default.
- `token`: required credential with at least 16 characters.

Restart the downloader after changing this file. The dashboard is available at
`http://COMPUTER_IP:8787/`.

Do not expose this port directly to the Internet. Use a local network, Tailscale,
or another VPN. The API uses HTTP and its token is not encrypted in transit.

## Authentication

Every `/api` request requires one of these headers:

```text
Authorization: Bearer TOKEN
X-API-Token: TOKEN
```

The dashboard asks for the token and keeps it in browser session storage.

## Monitoring Endpoints

```text
GET /api/health
GET /api/streams
GET /api/streams/{uid}
GET /api/tasks
GET /api/logs?limit=100
GET /api/system
```

`limit` is restricted to a maximum of 500 log lines.

Recording reliability diagnostics are documented in `RECORDING_RELIABILITY.md`.
Stream queries include `lastAttemptAt`, `lastAttemptFinishedAt`, `lastError`,
`lastErrorAt`, `lastProgressAt`, `outputBytes`, `progressState`, `attemptCount`
and `stallRestartCount`. Diagnostic timestamps are UTC; errors are historical
and retained after recovery. These values reset with the schedule/app instance.
Additional status values are `starting`, `resolving`, `error` and `stalled`.
Neither a status transition nor an API outage proves that an output file closed.

Stream responses include `timeZone`, `dailySplit` and `dailySplitAt`. These
values describe the zone used for file/folder dates and the optional daily
recording rotation configured in the Swing interface.

Example:

```powershell
$headers = @{ Authorization = "Bearer TOKEN" }
Invoke-RestMethod http://127.0.0.1:8787/api/health -Headers $headers
Invoke-RestMethod http://127.0.0.1:8787/api/streams -Headers $headers
```

## Control Endpoints

```text
POST /api/streams
POST /api/streams/{uid}/enable
POST /api/streams/{uid}/disable
POST /api/streams/{uid}/restart
POST /api/streams/{uid}/refresh
POST /api/streams/{uid}/probe
POST /api/streams/{uid}/settings?country=USA&type=Audio%20Opus&timeZone=America%2FNew_York&quality=360&dailySplit=true&dailySplitAt=00%3A00
```

`POST /api/streams` creates a validated stream configuration through
`ConfigurationManager`. New streams default to disabled video at 360p, use the
existing destination root, record whenever available, and split daily at local
midnight. Alias and URL uniqueness are enforced by the same validation used by
the Swing interface.

Example:

```powershell
$body = @{
  alias = "ExampleNews"
  country = "ExampleCountry"
  url = "https://www.youtube.com/@ExampleNews/streams"
  timeZone = "Etc/UTC"
} | ConvertTo-Json

Invoke-RestMethod http://127.0.0.1:8787/api/streams `
  -Method Post -Headers $headers -ContentType "application/json" -Body $body
```

- `enable` and `disable` persist the setting through `ConfigurationManager`.
- `restart` stops and removes the current task, then rebuilds its schedule. An
  enabled stream starts again when its schedule is valid, normally within the
  scheduler interval.
- `refresh` rebuilds the schedule without stopping the current recording.
- `probe` resolves media variants without enabling the stream or starting a
  recording.
- `settings` persists a country, output type, IANA time zone, preferred video
  quality, daily split state, daily split time, or any combination of those
  settings. Output types are `Video`, `Audio MP3`, `Audio Opus`, and
  `Video + Audio Opus`.

Example:

```powershell
Invoke-RestMethod http://127.0.0.1:8787/api/streams/123456/disable `
  -Method Post -Headers $headers
```

The API deliberately does not expose shutdown, deletion, or arbitrary command
execution.

## Daily Pause

`dailyPause` defaults to `false` for existing and new configurations. When enabled,
`dailyPauseAt` (default `00:00`) stops recording and `dailyResumeAt` (default `05:00`)
resumes it in the stream's `timeZone`. These fields are accepted by stream creation
and the `settings` endpoint and returned by stream queries. The API reports
`paused` while an enabled stream is inside its pause window and not recording.

```text
POST /api/streams/{uid}/settings?dailyPause=true&dailyPauseAt=00%3A00&dailyResumeAt=05%3A00&timeZone=America%2FNew_York
```

Pause takes priority over daily splitting. Set `dailyPause=false` to restore the
existing daily split/continuous policy. No downloads or source resolution occur
during a pause. Resume triggers a fresh resolution attempt, not a guarantee that
an offline source will become available. Existing weekly schedules still apply.
Windows crossing midnight are supported; equal stop/resume times are rejected.
DST gaps shift the configured time forward by the gap; repeated times use the
first occurrence. Invalid settings are rejected without changing the configuration.

## Windows Firewall

LAN access may require an inbound Windows Firewall rule for TCP port `8787`.
Create it only for private networks and keep the API behind the token and a
trusted LAN or VPN.

Run this command once in PowerShell as Administrator:

```powershell
New-NetFirewallRule -DisplayName "Video Downloader Remote API" `
  -Direction Inbound -Protocol TCP -LocalPort 8787 `
  -Action Allow -Profile Private
```
