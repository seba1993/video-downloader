param([int]$SampleSeconds = 30)
$ErrorActionPreference = 'Stop'
if ($SampleSeconds -lt 10 -or $SampleSeconds -gt 300) { throw 'SampleSeconds must be between 10 and 300' }
$portable = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..\nuevabranch'))
$raw = [IO.File]::ReadAllText((Join-Path $portable 'remote-api.properties'))
$match = [regex]::Match($raw, '(?m)^token\s*=\s*([^\r\n\x00]+)')
if (!$match.Success) { throw 'API token not found' }
$headers = @{ Authorization = 'Bearer ' + $match.Groups[1].Value.Trim() }
$base = 'http://127.0.0.1:8787/api'
function Read-Outputs($Streams) {
    $result = @{}
    foreach ($stream in $Streams) {
        foreach ($path in @($stream.outputFiles) + @($stream.outputFile)) {
            if ([string]::IsNullOrWhiteSpace($path) -or $result.ContainsKey($path)) { continue }
            $item = Get-Item -LiteralPath $path -ErrorAction SilentlyContinue
            if ($item) {
                $result[$path] = [pscustomobject]@{ bytes = $item.Length; lastWriteUtc = $item.LastWriteTimeUtc.ToString('o') }
            }
        }
    }
    return $result
}
$started = [DateTimeOffset]::Now
$before = Invoke-RestMethod "$base/streams" -Headers $headers -TimeoutSec 20
$sizesBefore = Read-Outputs $before
Start-Sleep -Seconds $SampleSeconds
$after = Invoke-RestMethod "$base/streams" -Headers $headers -TimeoutSec 20
$sizesAfter = Read-Outputs $after
$ended = [DateTimeOffset]::Now
$rows = foreach ($stream in $after) {
    $old = $before | Where-Object uid -eq $stream.uid | Select-Object -First 1
    $grew = $false
    $observed = $false
    $newFile = $false
    $files = foreach ($path in @($stream.outputFiles | Select-Object -Unique)) {
        $first = $sizesBefore[$path]
        $last = $sizesAfter[$path]
        $delta = $null
        if ($null -ne $first -and $null -ne $last) {
            $observed = $true
            $delta = $last.bytes - $first.bytes
            if ($delta -gt 0) { $grew = $true }
        } elseif ($null -ne $last) { $newFile = $true }
        [pscustomobject]@{ path = $path; extension = [IO.Path]::GetExtension($path); before = $first; after = $last; growthBytes = $delta }
    }
    $measurement = if ($grew) { 'growing' } elseif ($newFile) { 'new_file_not_yet_verified' } elseif ($observed) { 'no_growth_in_sample' } else { 'no_observable_file' }
    [pscustomobject]@{
        uid = $stream.uid; alias = $stream.alias; country = $stream.country; url = $stream.url
        enabled = $stream.enabled; type = $stream.type; preferredQuality = $stream.quality
        activeInputDetails = $stream.details; statusBefore = $old.status; statusAfter = $stream.status
        pidBefore = $old.pid; pidAfter = $stream.pid; measurement = $measurement
        lastError = $stream.lastError; files = @($files)
    }
}
$folder = Join-Path $portable ('recording-snapshots\' + $ended.ToString('yyyyMMdd-HHmmss'))
New-Item -ItemType Directory -Path $folder -Force | Out-Null
$snapshot = [ordered]@{
    sampleStart = $started.ToString('o'); sampleEnd = $ended.ToString('o'); sampleSeconds = $SampleSeconds
    note = 'preferredQuality is configuration; activeInputDetails describes the current task. Opus has no video resolution. No-growth during a short sample does not prove failure.'
    streams = @($rows); apiBefore = @($before); apiAfter = @($after)
}
$snapshot | ConvertTo-Json -Depth 20 | Set-Content -LiteralPath (Join-Path $folder 'snapshot.json') -Encoding UTF8
$enabled = @($rows | Where-Object enabled)
$lines = @(
    '# Recording baseline'
    ''
    ('Sample: ' + $started.ToString('o') + ' to ' + $ended.ToString('o'))
    ('Enabled: ' + $enabled.Count)
    ('Growing files confirmed: ' + @($enabled | Where-Object measurement -eq 'growing').Count)
    ''
    'Preferred quality is the requested configuration, not proof of the active input resolution.'
    'Opus output is audio only. A short sample without growth is inconclusive.'
    ''
    '| Signal | Country | Mode | Preferred | Active input | API status | File observation |'
    '|---|---|---|---|---|---|---|'
)
foreach ($s in ($enabled | Sort-Object country, alias)) {
    $values = @($s.alias, $s.country, $s.type, $s.preferredQuality, $s.activeInputDetails, $s.statusAfter, $s.measurement) | ForEach-Object { ([string]$_).Replace('|', '\|').Replace("`r", ' ').Replace("`n", ' ') }
    $lines += '| ' + ($values -join ' | ') + ' |'
}
$lines | Set-Content -LiteralPath (Join-Path $folder 'SUMMARY.md') -Encoding UTF8
$enabled | Group-Object measurement | Select-Object Name, Count | Format-Table -AutoSize
'SNAPSHOT=' + $folder
