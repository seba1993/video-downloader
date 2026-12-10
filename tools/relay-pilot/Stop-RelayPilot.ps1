param([string]$PilotRoot = (Join-Path $PSScriptRoot '..\..\..\relay-pilot'))
$ErrorActionPreference = 'Stop'
$PilotRoot = (Resolve-Path -LiteralPath $PilotRoot).Path
$stateFile = Join-Path $PilotRoot 'state.json'
$funnelStateFile = Join-Path $PilotRoot 'funnel-state.json'
if (Test-Path -LiteralPath $funnelStateFile) {
    $ts = 'C:\Program Files\Tailscale\tailscale.exe'
    $active = (& $ts funnel status --json) -join "`n"
    $saved = (Get-Content -LiteralPath $funnelStateFile -Raw).Trim()
    if ($active.Trim() -eq $saved) {
        & $ts funnel --https=443 off
        if ($LASTEXITCODE -ne 0) { throw 'Could not disable Funnel.' }
        Remove-Item -LiteralPath $funnelStateFile
    } else {
        Write-Warning 'Funnel configuration changed; it was not modified. Review tailscale funnel status.'
    }
}
if (-not (Test-Path -LiteralPath $stateFile)) { Write-Output 'No pilot state.'; exit }
$state = Get-Content -LiteralPath $stateFile -Raw | ConvertFrom-Json
foreach ($entry in $state.Processes) {
    $p = Get-Process -Id $entry.Pid -ErrorAction SilentlyContinue
    if ($p -and $p.StartTime.ToUniversalTime().ToString('o') -eq $entry.Started) {
        Stop-Process -Id $p.Id
    }
}
Remove-Item -LiteralPath $stateFile
Write-Output 'Pilot stopped. Downloader recorder processes were not touched.'
