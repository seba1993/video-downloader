param([string]$PortableRoot = (Join-Path $PSScriptRoot '..\..\nuevabranch'))
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$portable = (Resolve-Path $PortableRoot).Path
$out = Join-Path $repo 'app\target\recording-reliability'
$classes = Join-Path $out 'classes'
$tests = Join-Path $out 'tests'
New-Item -ItemType Directory -Path $classes, $tests -Force | Out-Null
$java = Join-Path $portable 'runtime\bin\java.exe'
$javac = (Get-Command javac -ErrorAction Stop).Source
$jar = Join-Path (Split-Path $javac) 'jar.exe'
$baseJar = Join-Path $portable 'Downloader.jar'
$testLogConfig = [Uri]::new((Join-Path $repo 'app\src\test\resources\reliability-log4j.properties')).AbsoluteUri
$javaOptions = @("-Dlog4j.configuration=$testLogConfig")
$cp = "$baseJar;$(Join-Path $portable 'supports\*')"
$sources = @(
 'core/src/main/java/com/github/luischavez/videodownloader/support/HttpConnections.java',
 'core/src/main/java/com/github/luischavez/videodownloader/support/BaseSupport.java',
 'core/src/main/java/com/github/luischavez/videodownloader/support/SupportManager.java',
 'core/src/main/java/com/github/luischavez/videodownloader/schedule/BaseScheduleManager.java',
 'core/src/main/java/com/github/luischavez/videodownloader/task/BaseTaskManager.java',
 'core/src/main/java/com/github/luischavez/videodownloader/task/DefaultTaskManager.java',
 'ffmpeg-support/src/main/java/com/github/luischavez/videodownloader/support/FFMPEGSupport.java',
 'ffmpeg-support/src/main/java/com/github/luischavez/videodownloader/support/FFMPEGTask.java',
 'app/src/main/java/com/github/luischavez/videodownloader/app/task/StreamDiagnostics.java',
 'app/src/main/java/com/github/luischavez/videodownloader/app/task/ScheduleStreamTask.java',
 'app/src/main/java/com/github/luischavez/videodownloader/app/task/RunningPids.java',
 'app/src/main/java/com/github/luischavez/videodownloader/app/AppContext.java',
 'app/src/main/java/com/github/luischavez/videodownloader/app/mail/MailSender.java',
 'app/src/main/java/com/github/luischavez/videodownloader/app/gui/model/StreamTableModel.java',
 'app/src/main/java/com/github/luischavez/videodownloader/app/gui/ContentPanel.java',
 'app/src/main/java/com/github/luischavez/videodownloader/app/remote/RemoteApiServer.java',
 'generic-support/src/main/java/GenericSupport.java'
 'pluggable-support-manager/src/main/java/com/github/luischavez/videodownloader/manager/support/PluggableSupportManager.java'
) | ForEach-Object { Join-Path $repo $_ }
& $javac -encoding UTF-8 -cp $cp -d $classes $sources
if ($LASTEXITCODE -ne 0) { throw 'Production compilation failed' }
$testSources = @(
 'generic-support/src/test/java/LiveNewsNowSupportTest.java',
 'generic-support/src/test/java/NewsLivePlaylistTest.java',
 'core/src/test/java/com/github/luischavez/videodownloader/schedule/ScheduleIsolationTest.java',
 'core/src/test/java/com/github/luischavez/videodownloader/support/HttpTimeoutTest.java',
 'core/src/test/java/com/github/luischavez/videodownloader/task/TaskStartRaceTest.java',
 'app/src/test/java/com/github/luischavez/videodownloader/app/task/StreamDiagnosticsTest.java',
 'app/src/test/java/com/github/luischavez/videodownloader/app/task/StreamRecoveryTest.java',
 'app/src/test/java/com/github/luischavez/videodownloader/app/task/RunningPidsConcurrencyTest.java',
 'app/src/test/java/com/github/luischavez/videodownloader/app/task/ReliabilityJarSmokeTest.java',
 'app/src/test/java/com/github/luischavez/videodownloader/app/remote/RemoteDiagnosticsTest.java',
 'app/src/test/java/com/github/luischavez/videodownloader/app/task/StreamTimeTest.java',
 'app/src/test/java/com/github/luischavez/videodownloader/app/task/DailyPauseTest.java',
 'app/src/test/java/com/github/luischavez/videodownloader/app/task/DailyPauseScheduleTest.java',
 'app/src/test/java/com/github/luischavez/videodownloader/app/task/VideoHeightSelectionTest.java',
 'ffmpeg-support/src/test/java/com/github/luischavez/videodownloader/support/FFMPEGSupportAudioTest.java',
 'ffmpeg-support/src/test/java/com/github/luischavez/videodownloader/support/FFMPEGOutputModeTest.java',
 'ffmpeg-support/src/test/java/com/github/luischavez/videodownloader/support/FFMPEGDurationLimitTest.java'
) | ForEach-Object { Join-Path $repo $_ }
& $javac -encoding UTF-8 -cp "$classes;$cp" -d $tests $testSources
if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed' }
$testClasses = @(
 'LiveNewsNowSupportTest',
 'NewsLivePlaylistTest',
 'com.github.luischavez.videodownloader.schedule.ScheduleIsolationTest',
 'com.github.luischavez.videodownloader.support.HttpTimeoutTest',
 'com.github.luischavez.videodownloader.task.TaskStartRaceTest',
 'com.github.luischavez.videodownloader.app.task.StreamDiagnosticsTest',
 'com.github.luischavez.videodownloader.app.task.StreamRecoveryTest',
 'com.github.luischavez.videodownloader.app.task.RunningPidsConcurrencyTest',
 'com.github.luischavez.videodownloader.app.task.StreamTimeTest',
 'com.github.luischavez.videodownloader.app.task.DailyPauseTest',
 'com.github.luischavez.videodownloader.app.task.DailyPauseScheduleTest',
 'com.github.luischavez.videodownloader.app.task.VideoHeightSelectionTest',
 'com.github.luischavez.videodownloader.support.FFMPEGSupportAudioTest',
 'com.github.luischavez.videodownloader.support.FFMPEGOutputModeTest',
 'com.github.luischavez.videodownloader.support.FFMPEGDurationLimitTest'
)
foreach ($test in $testClasses) {
 & $java $javaOptions -cp "$tests;$classes;$cp" $test
 if ($LASTEXITCODE -ne 0) { throw "Failed: $test" }
}
$stagedDownloader = Join-Path $out 'Downloader.jar'
$stagedGeneric = Join-Path $out 'GenericSupport.jar'
Copy-Item -LiteralPath $baseJar -Destination $stagedDownloader -Force
& $jar uf $stagedDownloader -C $classes com -C (Join-Path $repo 'app\src\main\resources') remote/index.html
if ($LASTEXITCODE -ne 0) { throw 'Downloader JAR update failed' }
Copy-Item -LiteralPath (Join-Path $portable 'supports\GenericSupport.jar') -Destination $stagedGeneric -Force
$entries = @('GenericSupport.class', 'GenericSupport$1.class',
 'com/github/luischavez/videodownloader/support/BaseSupport.class',
 'com/github/luischavez/videodownloader/support/BaseSupport$ContentResponse.class',
 'com/github/luischavez/videodownloader/support/HttpConnections.class')
foreach ($entry in $entries) {
 & $jar uf $stagedGeneric -C $classes $entry
 if ($LASTEXITCODE -ne 0) { throw "Generic JAR update failed: $entry" }
}
$smokeRoot = Join-Path $out 'plugin-smoke'
$smokeSupports = Join-Path $smokeRoot 'supports'
New-Item -ItemType Directory -Path $smokeSupports -Force | Out-Null
Get-ChildItem -LiteralPath (Join-Path $portable 'supports') -Filter '*.jar' | ForEach-Object {
 Copy-Item -LiteralPath $_.FullName -Destination (Join-Path $smokeSupports $_.Name) -Force
}
Copy-Item -LiteralPath $stagedGeneric -Destination (Join-Path $smokeSupports 'GenericSupport.jar') -Force
& $java $javaOptions -cp "$tests;$stagedDownloader" com.github.luischavez.videodownloader.app.task.ReliabilityJarSmokeTest $smokeRoot
if ($LASTEXITCODE -ne 0) { throw 'Packaged plugin smoke test failed' }
& $java $javaOptions -cp "$tests;$stagedDownloader" com.github.luischavez.videodownloader.app.remote.RemoteDiagnosticsTest
if ($LASTEXITCODE -ne 0) { throw 'Packaged API smoke test failed' }
Write-Output "PASSED $($testClasses.Count + 2) test programs. Prepared only; portable files not replaced."
Get-FileHash -Algorithm SHA256 -LiteralPath $stagedDownloader, $stagedGeneric | Format-List Path,Hash
