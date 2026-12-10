# Retransmission Pilot

Independent Windows pilot: CNN2 video at 360p (~800 kbps video + 64 kbps AAC)
and AlIman audio at 64 kbps VBR Opus. This does not modify Downloader.jar,
configuration files, or existing recorder processes. It creates two additional
source connections; shared capture is not implemented yet.

## Runtime

Runtime files are outside Git in `../../../relay-pilot` relative to this folder.
MediaMTX v1.21.2 Windows amd64 was downloaded from its official GitHub release
and verified against the release SHA256 checksum. FFmpeg comes from the
existing portable downloader. Tailscale is installed in Program Files.

Private credentials, source URLs, binaries, process state and logs must not be
committed. The randomly generated viewer password is in
`relay-pilot/viewer-credentials.json`; share it separately from the links.

## Start

Run from the repository root:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\relay-pilot\Start-RelayPilot.ps1
```

Requires one active FFmpeg recorder for each selected alias. The script reads
their input URL and headers but never stops or alters them. Source URLs can
expire: stop and start this pilot to pick up the current recording URL.
Publishers stop after 900 seconds by default. The local server remains alive
until Stop-RelayPilot is run; there is no automatic publisher restart.

Local players: `http://127.0.0.1:18888/CNN2/` and `/AlIman/`.
HLS playlists: `/CNN2/index.m3u8` and `/AlIman/index.m3u8`.
Video and audio should be tested in the remote user's actual browser or VLC;
Opus HLS browser support varies.

## Enable Public HTTPS

Sign in to Tailscale, permit Funnel in the account's access-control policy,
and enable HTTPS certificates if required. Then:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\relay-pilot\Enable-Funnel.ps1
```

The script verifies anonymous HLS access returns 401 and authenticated access
returns 200 before exposing only port 18888. It refuses to replace existing
Serve/Funnel configuration. Remote viewers need no Tailscale installation.
Funnel is public routing, not a private VPN; MediaMTX credentials protect media.
RTSP publishing, the downloader API and control interfaces are not exposed.
Each path is limited to three reader sessions for this small pilot. This limit
is not a substitute for authentication or abuse protection in production.

## Stop

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools\relay-pilot\Stop-RelayPilot.ps1
```

Only recorded pilot PIDs with matching start times are stopped. Funnel is
disabled if its configuration still matches the one enabled by this pilot.
No generic `Stop-Process ffmpeg/java` command is used.

## Validation

Locally verified: anonymous playlists return 401; authenticated playlists
resolve and FFprobe detects H.264 640x360 + AAC on CNN2 and 48 kHz Opus on AlIman.
Original recorder PIDs remained active. Remote playback, sustained Funnel
throughput and long-run recording impact still require validation.

Official references:
- https://mediamtx.org/docs/references/configuration-file
- https://mediamtx.org/docs/features/authentication
- https://tailscale.com/docs/features/tailscale-funnel
