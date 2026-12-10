param(
    [switch]$Execute,
    [int]$MinimumAgeHours = 1,
    [string]$ReportPath = (Join-Path $PSScriptRoot '..\app\target\ytdlp-temp-cleanup.csv')
)
$ErrorActionPreference = 'Stop'
if ($MinimumAgeHours -lt 1) { throw 'Minimum age must be at least one hour' }
$root = (Get-Item -LiteralPath ([IO.Path]::GetTempPath())).FullName.TrimEnd('\')
if ((Get-Item -LiteralPath $root).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Temp root is a reparse point' }
function Assert-NoYtDlp {
    if (Get-Process -Name 'yt-dlp*','youtube-dl*','javaw' -ErrorAction SilentlyContinue) {
        throw 'Close downloader and all yt-dlp / youtube-dl processes before cleanup'
    }
}
if ($Execute) { Assert-NoYtDlp }
$cutoff = (Get-Date).AddHours(-$MinimumAgeHours)
$directories = @(Get-ChildItem -LiteralPath $root -Directory -Filter '_MEI*')
Write-Output ('Found {0} _MEI folders; execute={1}; minimum age={2} hours' -f $directories.Count,$Execute.IsPresent,$MinimumAgeHours)
$results = [System.Collections.Generic.List[object]]::new()
$deleted = 0
$skipped = 0
$failed = 0
foreach ($directory in $directories) {
    $state = 'Skipped'
    $reason = ''
    $target = [IO.Path]::GetFullPath($directory.FullName)
    try {
        if ([IO.Path]::GetDirectoryName($target) -ne $root -or $directory.Name -notmatch '^_MEI\d+$') { throw 'Unexpected path' }
        if ($directory.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Reparse point' }
        if ($directory.LastWriteTime -gt $cutoff) { $reason = 'Recent'; $skipped++; continue }
        $license = Join-Path $target 'THIRD_PARTY_LICENSES.txt'
        if (!(Test-Path -LiteralPath $license -PathType Leaf)) { $reason = 'No yt-dlp identification'; $skipped++; continue }
        $header = (Get-Content -LiteralPath $license -TotalCount 5) -join "`n"
        if ($header -notlike '*yt-dlp PyInstaller-bundled executables*') { $reason = 'Other application'; $skipped++; continue }
        if (@(Get-ChildItem -LiteralPath $target -Recurse -Force -Attributes ReparsePoint).Count -gt 0) { throw 'Nested reparse point' }
        if ($Execute) {
            Assert-NoYtDlp
            # Recheck the literal absolute path immediately before recursive deletion.
            $checked = (Get-Item -LiteralPath $target).FullName
            if ([IO.Path]::GetDirectoryName($checked) -ne $root -or $checked -ne $target) { throw 'Resolved path changed' }
            Remove-Item -LiteralPath $checked -Recurse -Force
            $state = 'Deleted'; $deleted++
        } else { $state = 'Candidate' }
    } catch {
        $state = 'Failed'; $reason = $_.Exception.Message; $failed++
    } finally {
        $results.Add([pscustomobject]@{Path=$target;State=$state;Reason=$reason})
        if ($results.Count % 25 -eq 0) {
            Write-Output ('Checked {0}/{1}; deleted={2}; skipped={3}; failed={4}' -f $results.Count,$directories.Count,$deleted,$skipped,$failed)
        }
    }
}
$parent = Split-Path -Parent ([IO.Path]::GetFullPath($ReportPath))
if (!(Test-Path -LiteralPath $parent)) { New-Item -ItemType Directory -Path $parent | Out-Null }
$results | Export-Csv -LiteralPath $ReportPath -NoTypeInformation -Encoding UTF8
$results | Group-Object State | Select-Object Name,Count | Format-Table -AutoSize
Write-Output ('Report: ' + [IO.Path]::GetFullPath($ReportPath))
