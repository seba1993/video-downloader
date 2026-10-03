param(
    [ValidateSet("Plan", "Execute")]
    [string]$Mode = "Plan",
    [string]$SourceRoot = "D:\2026_10_01",
    [string]$DestinationRoot = "D:\2026_10_02",
    [string]$ReportPath = "$PSScriptRoot\..\repair_daily_boundaries_plan.csv",
    [string]$ResultPath = "$PSScriptRoot\..\repair_daily_boundaries_results.csv"
)

$ErrorActionPreference = "Stop"
$mediaExtensions = @(".mkv", ".mp3", ".mp4", ".webm", ".m4a", ".opus", ".ts", ".aac")
$backupRoot = Join-Path "D:\_videodownloader_boundary_backups" (Split-Path $SourceRoot -Leaf)
$configurationPath = "C:\Users\whisperx\Downloads\videodownloader\nuevabranch\remote-api.properties"
$cutoffLocal = [datetime]::ParseExact(
    "2026-10-02 00:00:00",
    "yyyy-MM-dd HH:mm:ss",
    [Globalization.CultureInfo]::InvariantCulture)

function Get-StartTimeFromName([System.IO.FileInfo]$File) {
    $matches = [regex]::Matches($File.BaseName, "(?<stamp>\d{4}_\d{2}_\d{2}_\d{2}_\d{2}_\d{2})")
    if ($matches.Count -eq 0) {
        return $null
    }

    try {
        return [datetime]::ParseExact(
            $matches[$matches.Count - 1].Groups["stamp"].Value,
            "yyyy_MM_dd_HH_mm_ss",
            [Globalization.CultureInfo]::InvariantCulture)
    } catch {
        return $null
    }
}

function Get-DurationSeconds([string]$Path) {
    $value = @(ffprobe -v error -show_entries format=duration -of default=nw=1:nk=1 -- $Path 2>$null) |
        Where-Object { $_ -match "^\d+(\.\d+)?$" } |
        Select-Object -Last 1
    $duration = 0.0
    if ($value -and [double]::TryParse(
            [string]$value,
            [Globalization.NumberStyles]::Float,
            [Globalization.CultureInfo]::InvariantCulture,
            [ref]$duration)) {
        return $duration
    }
    return $null
}

function Get-CutoffSystemTime([string]$ZoneId) {
    $javascript = "const z=process.argv[1],target=Date.UTC(2026,9,2,0,0,0);" +
        "const f=new Intl.DateTimeFormat('en-US',{timeZone:z,year:'numeric',month:'2-digit'," +
        "day:'2-digit',hour:'2-digit',minute:'2-digit',second:'2-digit',hourCycle:'h23'});" +
        "let g=target;for(let i=0;i<4;i++){const p=Object.fromEntries(" +
        "f.formatToParts(new Date(g)).filter(x=>x.type!=='literal').map(x=>[x.type,+x.value]));" +
        "const wall=Date.UTC(p.year,p.month-1,p.day,p.hour,p.minute,p.second);g-=wall-target;}" +
        "console.log(new Date(g).toISOString())"
    $iso = node -e $javascript $ZoneId
    return [DateTimeOffset]::Parse($iso).LocalDateTime
}

function Test-Media([string]$Path) {
    if (!(Test-Path -LiteralPath $Path) -or (Get-Item -LiteralPath $Path).Length -le 0) {
        return $false
    }
    $streams = @(ffprobe -v error -show_entries stream=codec_type -of csv=p=0 -- $Path 2>$null)
    return $streams.Count -gt 0
}

if (!(Test-Path -LiteralPath $SourceRoot)) {
    throw "Source root not found: $SourceRoot"
}
if (!(Test-Path -LiteralPath $configurationPath)) {
    throw "Remote API configuration not found: $configurationPath"
}

$properties = Get-Content -LiteralPath $configurationPath | ConvertFrom-StringData
$headers = @{ Authorization = "Bearer $($properties.token)" }
$configurations = Invoke-RestMethod "http://127.0.0.1:8787/api/streams" -Headers $headers
$cutoffsByZone = @{}
$plan = @()

foreach ($folder in Get-ChildItem -LiteralPath $SourceRoot -Directory) {
    if ($folder.Name.StartsWith("_")) {
        continue
    }

    $configuration = $configurations | Where-Object alias -eq $folder.Name | Select-Object -First 1
    if (!$configuration) {
        continue
    }

    $zone = [string]$configuration.timeZone
    if (!$cutoffsByZone.ContainsKey($zone)) {
        $cutoffsByZone[$zone] = Get-CutoffSystemTime $zone
    }

    $items = @(
        foreach ($file in Get-ChildItem -LiteralPath $folder.FullName -File) {
            if ($mediaExtensions -notcontains $file.Extension.ToLowerInvariant()) {
                continue
            }
            $start = Get-StartTimeFromName $file
            if ($start) {
                [pscustomobject]@{ File = $file; Start = $start }
            }
        }
    ) | Sort-Object Start

    if ($items.Count -eq 0) {
        continue
    }

    $destinationFolder = Join-Path $DestinationRoot $folder.Name
    $backupFolder = Join-Path $backupRoot $folder.Name

    foreach ($item in $items | Where-Object Start -ge $cutoffLocal) {
        $plan += [pscustomobject][ordered]@{
            Signal = $folder.Name
            Country = $configuration.country
            TimeZone = $zone
            Action = "MoveWhole"
            Source = $item.File.FullName
            Destination = Join-Path $destinationFolder $item.File.Name
            Backup = ""
            StartLocal = $item.Start.ToString("yyyy-MM-dd HH:mm:ss")
            EndLocal = ""
            OffsetSeconds = ""
            Detection = "filename start"
            SizeGB = [math]::Round($item.File.Length / 1GB, 3)
        }
    }

    $before = @($items | Where-Object Start -lt $cutoffLocal)
    if ($before.Count -eq 0) {
        continue
    }

    $candidate = $before[$before.Count - 1]
    $duration = Get-DurationSeconds $candidate.File.FullName
    $end = $null
    $detection = "ffprobe duration"
    if ($null -ne $duration) {
        $end = $candidate.Start.AddSeconds($duration)
    } else {
        $next = $items | Where-Object Start -gt $candidate.Start | Select-Object -First 1
        if ($next) {
            $end = $next.Start
            $detection = "next file start"
        } else {
            $systemCutoff = $cutoffsByZone[$zone]
            $end = $cutoffLocal.AddSeconds(($candidate.File.LastWriteTime - $systemCutoff).TotalSeconds)
            $detection = "last write estimate"
        }
    }

    if ($end -gt $cutoffLocal) {
        $offset = ($cutoffLocal - $candidate.Start).TotalSeconds
        $continuationName = "{0}_2026_10_02_00_00_00_continuation{1}" -f $folder.Name, $candidate.File.Extension
        $plan += [pscustomobject][ordered]@{
            Signal = $folder.Name
            Country = $configuration.country
            TimeZone = $zone
            Action = "Split"
            Source = $candidate.File.FullName
            Destination = Join-Path $destinationFolder $continuationName
            Backup = Join-Path $backupFolder $candidate.File.Name
            StartLocal = $candidate.Start.ToString("yyyy-MM-dd HH:mm:ss")
            EndLocal = $end.ToString("yyyy-MM-dd HH:mm:ss")
            OffsetSeconds = [math]::Round($offset, 3)
            Detection = $detection
            SizeGB = [math]::Round($candidate.File.Length / 1GB, 3)
        }
    }
}

$plan | Sort-Object Signal, StartLocal | Export-Csv -LiteralPath $ReportPath -NoTypeInformation -Encoding UTF8
$splitEntries = @($plan | Where-Object Action -eq "Split")
$splitSizeBytes = ($splitEntries | ForEach-Object {
    (Get-Item -LiteralPath $_.Source).Length
} | Measure-Object -Sum).Sum
$splitSize = $splitSizeBytes / 1GB
$drive = [System.IO.DriveInfo]::new([System.IO.Path]::GetPathRoot($SourceRoot))
Write-Output ("Plan: {0} actions ({1} splits, {2} whole moves)" -f
    $plan.Count,
    @($plan | Where-Object Action -eq "Split").Count,
    @($plan | Where-Object Action -eq "MoveWhole").Count)
Write-Output ("Split source size: {0:N2} GB; free space: {1:N2} GB" -f
    $splitSize,
    ($drive.AvailableFreeSpace / 1GB))
Write-Output "Report: $ReportPath"

if ($Mode -eq "Plan") {
    exit 0
}

$requiredFreeBytes = $splitSizeBytes + 10GB
if ($drive.AvailableFreeSpace -lt $requiredFreeBytes) {
    throw ("Insufficient free space. Required: {0:N2} GB; available: {1:N2} GB" -f
        ($requiredFreeBytes / 1GB),
        ($drive.AvailableFreeSpace / 1GB))
}

$results = @()
foreach ($entry in $plan) {
    $status = "Pending"
    $message = ""
    try {
        if (!(Test-Path -LiteralPath $entry.Source)) {
            throw "Source not found"
        }
        if (Test-Path -LiteralPath $entry.Destination) {
            throw "Destination already exists"
        }
        if ($entry.Backup -and (Test-Path -LiteralPath $entry.Backup)) {
            throw "Backup already exists"
        }

        New-Item -ItemType Directory -Force -Path (Split-Path $entry.Destination -Parent) | Out-Null

        if ($entry.Action -eq "MoveWhole") {
            Move-Item -LiteralPath $entry.Source -Destination $entry.Destination
            $status = "Moved"
        } else {
            New-Item -ItemType Directory -Force -Path (Split-Path $entry.Backup -Parent) | Out-Null
            $sourceDirectory = Split-Path $entry.Source -Parent
            $sourceName = [System.IO.Path]::GetFileNameWithoutExtension($entry.Source)
            $extension = [System.IO.Path]::GetExtension($entry.Source)
            $beforeTemp = Join-Path $sourceDirectory (".{0}.before.tmp{1}" -f $sourceName, $extension)
            $afterTemp = Join-Path (Split-Path $entry.Destination -Parent) (".{0}.after.tmp{1}" -f $sourceName, $extension)

            if ((Test-Path -LiteralPath $beforeTemp) -or (Test-Path -LiteralPath $afterTemp)) {
                throw "Temporary output already exists"
            }

            & ffmpeg -nostdin -v error -i $entry.Source -t $entry.OffsetSeconds -map 0 -c copy -avoid_negative_ts make_zero $beforeTemp
            if ($LASTEXITCODE -ne 0 -or !(Test-Media $beforeTemp)) {
                throw "Invalid pre-midnight output"
            }

            & ffmpeg -nostdin -v error -ss $entry.OffsetSeconds -i $entry.Source -map 0 -c copy -avoid_negative_ts make_zero $afterTemp
            if ($LASTEXITCODE -ne 0 -or !(Test-Media $afterTemp)) {
                throw "Invalid continuation output"
            }

            Move-Item -LiteralPath $entry.Source -Destination $entry.Backup
            Move-Item -LiteralPath $beforeTemp -Destination $entry.Source
            Move-Item -LiteralPath $afterTemp -Destination $entry.Destination
            $status = "Split"
        }
    } catch {
        $status = "Error"
        $message = $_.Exception.Message
    }

    $results += [pscustomobject][ordered]@{
        Signal = $entry.Signal
        Action = $entry.Action
        Status = $status
        Message = $message
        Source = $entry.Source
        Destination = $entry.Destination
        Backup = $entry.Backup
    }
    $results | Export-Csv -LiteralPath $ResultPath -NoTypeInformation -Encoding UTF8
}

$results | Group-Object Status | Sort-Object Name | Select-Object Name, Count | Format-Table -AutoSize
Write-Output "Results: $ResultPath"
