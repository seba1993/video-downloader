param(
    [string]$PilotRoot = (Join-Path $PSScriptRoot '..\..\..\relay-pilot'),
    [int]$DurationSeconds = 900
)
$ErrorActionPreference = 'Stop'
$PilotRoot = (Resolve-Path -LiteralPath $PilotRoot).Path
$serverExe = Join-Path $PilotRoot 'bin\mediamtx.exe'
$ffmpeg = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..\..\nuevabranch\tools\ffmpeg.exe')).Path
$stateFile = Join-Path $PilotRoot 'state.json'
if (Test-Path -LiteralPath $stateFile) { throw 'Pilot state exists. Run Stop-RelayPilot.ps1 first.' }
foreach ($port in 18554,18888) {
    if (Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) { throw "Port $port is in use" }
}
$sources = @{}
foreach ($alias in 'CNN2','AlIman') {
    $recorders = @(Get-CimInstance Win32_Process -Filter "Name='ffmpeg.exe'" | Where-Object {
        $_.CommandLine -match ('\\' + [regex]::Escape($alias) + '\\')
    })
    if ($recorders.Count -ne 1) { throw "Expected one active recorder for $alias, found $($recorders.Count)" }
    $inputMatch = [regex]::Match($recorders[0].CommandLine, '(?:^|\s)-i\s+"([^"]+)"')
    $headersMatch = [regex]::Match($recorders[0].CommandLine, '(?:^|\s)-headers\s+"([^"]+)"')
    if (-not $inputMatch.Success) { throw "Cannot find input for $alias" }
    $headers = if ($headersMatch.Success) { $headersMatch.Groups[1].Value.Replace('\r\n', "`r`n") + "`r`n" } else { '' }
    $sources[$alias] = @{ Url=$inputMatch.Groups[1].Value; Headers=$headers; RecorderPid=$recorders[0].ProcessId }
}
$credentialFile = Join-Path $PilotRoot 'viewer-credentials.json'
if (Test-Path -LiteralPath $credentialFile) {
    $credentials = Get-Content -LiteralPath $credentialFile -Raw | ConvertFrom-Json
} else {
    $bytes = New-Object byte[] 24
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    $credentials = @{ User='viewer'; Password=([BitConverter]::ToString($bytes).Replace('-','').ToLowerInvariant()) }
    $credentials | ConvertTo-Json | Set-Content -LiteralPath $credentialFile -Encoding ASCII
}
$configFile = Join-Path $PilotRoot 'mediamtx.yml'
$template = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'mediamtx.template.yml') -Raw
$template.Replace('__VIEWER_PASSWORD__', $credentials.Password) | Set-Content -LiteralPath $configFile -Encoding ASCII
function Quote-Argument([string]$value) {
    if ($value.Contains('"')) { throw 'Unexpected quote in argument' }
    return '"' + $value + '"'
}
$started = @()
try {
    $server = Start-Process -FilePath $serverExe -ArgumentList (Quote-Argument $configFile) -WorkingDirectory $PilotRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $PilotRoot 'server.stdout.log') -RedirectStandardError (Join-Path $PilotRoot 'server.stderr.log')
    $started += @{ Pid=$server.Id; Kind='server'; Started=$server.StartTime.ToUniversalTime().ToString('o') }
    Start-Sleep -Seconds 2
    if ($server.HasExited) { throw 'MediaMTX failed; inspect server.stderr.log' }
    foreach ($alias in 'CNN2','AlIman') {
        $a = @('-nostdin','-hide_banner','-loglevel','warning','-re','-rw_timeout','15000000')
        if ($sources[$alias].Headers) { $a += @('-headers',$sources[$alias].Headers) }
        $a += @('-i',$sources[$alias].Url)
        if ($alias -eq 'CNN2') {
            $a += @('-map','0:v:0','-map','0:a:0','-vf','scale=-2:360','-c:v','libx264','-preset','veryfast','-pix_fmt','yuv420p','-b:v','800k','-maxrate','900k','-bufsize','1800k','-g','60','-c:a','aac','-b:a','64k')
        } else {
            $a += @('-map','0:a:0','-vn','-c:a','libopus','-b:a','64k','-vbr','on','-ar','48000','-ac','2')
        }
        $a += @('-t',[string]$DurationSeconds,'-f','rtsp','-rtsp_transport','tcp',"rtsp://127.0.0.1:18554/$alias")
        $arguments = ($a | ForEach-Object { Quote-Argument $_ }) -join ' '
        $p = Start-Process -FilePath $ffmpeg -ArgumentList $arguments -WorkingDirectory $PilotRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $PilotRoot "$alias.stdout.log") -RedirectStandardError (Join-Path $PilotRoot "$alias.stderr.log")
        $started += @{ Pid=$p.Id; Kind=$alias; Started=$p.StartTime.ToUniversalTime().ToString('o') }
    }
    @{ Processes=$started; RecorderPids=@($sources.Values | ForEach-Object { $_.RecorderPid }); DurationSeconds=$DurationSeconds } | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $stateFile -Encoding ASCII
    Write-Output "Pilot started for $DurationSeconds seconds. Local HLS: http://127.0.0.1:18888/CNN2/ and /AlIman/"
    Write-Output "Credentials: $credentialFile"
} catch {
    foreach ($entry in $started) {
        $p = Get-Process -Id $entry.Pid -ErrorAction SilentlyContinue
        if ($p -and $p.StartTime.ToUniversalTime().ToString('o') -eq $entry.Started) { Stop-Process -Id $p.Id }
    }
    throw
}
