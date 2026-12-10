param([string]$PilotRoot = (Join-Path $PSScriptRoot '..\..\..\relay-pilot'))
$ErrorActionPreference = 'Stop'
$PilotRoot = (Resolve-Path -LiteralPath $PilotRoot).Path
$ts = 'C:\Program Files\Tailscale\tailscale.exe'
$status = (& $ts status --json | ConvertFrom-Json)
if ($status.BackendState -ne 'Running') { throw 'Sign in to Tailscale first.' }
$existing = (& $ts funnel status --json) -join "`n"
if ($existing.Trim() -ne '{}' -and $existing.Trim() -ne 'null') { throw 'Existing Serve/Funnel configuration found. Review it before making changes.' }
$c = Get-Content -LiteralPath (Join-Path $PilotRoot 'viewer-credentials.json') -Raw | ConvertFrom-Json
$basic = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes(($c.User + ':' + $c.Password)))
foreach ($alias in 'CNN2','AlIman') {
    $url = "http://127.0.0.1:18888/$alias/index.m3u8"
    $anon = & curl.exe -s -L --max-time 12 -o NUL -w '%{http_code}' $url
    if ($anon -ne '401') { throw "Anonymous access was not denied for $alias" }
    $auth = & curl.exe -s -L --max-time 12 -o NUL -w '%{http_code}' -H ('Authorization: Basic ' + $basic) $url
    if ($auth -ne '200') { throw "Authenticated stream unavailable for $alias" }
}
& $ts funnel --bg --https=443 http://127.0.0.1:18888
$result = (& $ts funnel status --json) -join "`n"
if (-not $result.Contains('18888') -or -not $result.Contains('AllowFunnel')) {
    throw 'Funnel was not enabled. Check account policy and HTTPS certificates.'
}
$result | Set-Content -LiteralPath (Join-Path $PilotRoot 'funnel-state.json') -Encoding ASCII
$dns = $status.Self.DNSName.TrimEnd('.')
Write-Output "Video: https://$dns/CNN2/"
Write-Output "Audio: https://$dns/AlIman/"
Write-Output 'Share credentials separately. Do not share the downloader API token.'
