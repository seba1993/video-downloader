# YouTube Support

The portable uses bundled yt-dlp and Node with Firefox cookies, EJS, and the
`mweb` client. The resolution deadline is 30 seconds, not a retry cooldown.

## Process And Temporary Files

`YtDlpProcessRunner` gives each invocation a unique directory under
`youtube/.yt-dlp-temp/run-*` and sets `TEMP`, `TMP`, and `TMPDIR` for that child
only. It does not change Windows' global environment or Java's temp directory.

On timeout, workers are stopped first; the PyInstaller launcher gets up to
eight seconds to finish its own cleanup before bounded termination fallbacks.
These are maximum cleanup windows, not fixed sleeps on successful resolutions.
After the parent and tracked children exit, the runner removes only that
invocation's directory. Root and nested directory checks prevent traversal
outside the owned tree. Cleanup warnings are logged separately from yt-dlp's
JSON to avoid turning a successful resolution into a parsing failure.

An OS crash or forced Java termination can still leave a private `run-*`
directory; the runner does not globally remove unknown or active directories.
Never delete `youtube/.yt-dlp-temp` while the downloader is running.

## Tests

Manual main-based tests, consistent with this repository:

- `YtDlpProcessRunnerTest`: launcher/worker lifecycle, timeout, startup failure,
  diagnostic preservation, concurrent isolation, and unrelated-file preservation.
- `YtDlpProcessRunnerActualTest YOUTUBE_DIRECTORY`: bundled exe's normal exit
  and a controlled timeout through a local nonresponding proxy, with cookies.
  Run with the downloader closed, and before any historical-temp cleanup.

Compile these tests against the module classes and run with Java 9 or later.
When manually updating `YouTubeSupport.jar`, include `YtDlpProcessRunner` and
all its generated nested classes, plus the updated `YouTubeSupportLoader`.

## Old Windows Temp Folders

With the downloader and other yt-dlp/youtube-dl invocations closed:

```powershell
# Preview only (the default):
powershell -NoProfile -ExecutionPolicy Bypass -File tools/cleanup_ytdlp_temp.ps1
# Delete positively identified folders older than one hour:
powershell -NoProfile -ExecutionPolicy Bypass -File tools/cleanup_ytdlp_temp.ps1 -Execute
```

The script operates only on direct `_MEI` numeric children of the current
Windows temp root. It verifies yt-dlp's bundled license identification, rejects
reparse points, checks for running processes before deletion, and writes a CSV
report under `app/target/`. It does not clean other applications' temp folders.
