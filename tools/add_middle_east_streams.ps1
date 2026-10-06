param(
    [string]$ApiBase = "http://127.0.0.1:8787",
    [string]$ConfigurationPath = "C:\Users\whisperx\Downloads\videodownloader\nuevabranch\remote-api.properties",
    [string]$ReportPath = "$PSScriptRoot\..\middle_east_stream_probe_results.csv"
)

$ErrorActionPreference = "Stop"

if (!(Test-Path -LiteralPath $ConfigurationPath)) {
    throw "Remote API configuration not found: $ConfigurationPath"
}

$properties = Get-Content -LiteralPath $ConfigurationPath | ConvertFrom-StringData
$headers = @{ Authorization = "Bearer $($properties.token)" }
$jsonHeaders = @{
    Authorization = "Bearer $($properties.token)"
    "Content-Type" = "application/json"
}

$streams = @(
    @{ Alias = "AlJazeeraMubasher"; Country = "Qatar"; TimeZone = "Asia/Qatar"; Url = "https://www.youtube.com/@aljazeeramubasher/streams" },
    @{ Alias = "AsharqNews"; Country = "SaudiArabia"; TimeZone = "Asia/Riyadh"; Url = "https://www.youtube.com/@AsharqNews/streams" },
    @{ Alias = "AlGhadTV"; Country = "Egypt"; TimeZone = "Africa/Cairo"; Url = "https://www.youtube.com/alghadtv/live" },
    @{ Alias = "TRTArabi"; Country = "Turkey"; TimeZone = "Europe/Istanbul"; Url = "https://www.youtube.com/trtarabi/streams" },
    @{ Alias = "QatarTV"; Country = "Qatar"; TimeZone = "Asia/Qatar"; Url = "https://www.youtube.com/channel/UC2EJXBsWR_5BTCy6R4kIO3A/streams" },
    @{ Alias = "EmaratAlYoum"; Country = "UAE"; TimeZone = "Asia/Dubai"; Url = "https://www.youtube.com/user/alemaratalyoum/streams" },
    @{ Alias = "CNNTurk"; Country = "Turkey"; TimeZone = "Europe/Istanbul"; Url = "https://www.youtube.com/cnnturk/streams" },
    @{ Alias = "AHaber"; Country = "Turkey"; TimeZone = "Europe/Istanbul"; Url = "https://www.youtube.com/@ahaber/streams" },
    @{ Alias = "HalkTV"; Country = "Turkey"; TimeZone = "Europe/Istanbul"; Url = "https://www.youtube.com/@Halktvkanali/streams" },
    @{ Alias = "Rudaw"; Country = "Iraq"; TimeZone = "Asia/Baghdad"; Url = "https://www.youtube.com/c/RudawMediaNetwork/streams" },
    @{ Alias = "SyriaTV"; Country = "Syria"; TimeZone = "Asia/Damascus"; Url = "https://www.youtube.com/@SyriaTelevision/streams" },
    @{ Alias = "BBCPersian"; Country = "Iran"; TimeZone = "Asia/Tehran"; Url = "https://www.youtube.com/bbcpersian/streams" },
    @{ Alias = "VOAPersian"; Country = "Iran"; TimeZone = "Asia/Tehran"; Url = "https://www.youtube.com/user/PNNVideo/streams" },
    @{ Alias = "HaberGlobal"; Country = "Turkey"; TimeZone = "Europe/Istanbul"; Url = "https://www.youtube.com/haberglobal/streams" },
    @{ Alias = "SozcuTV"; Country = "Turkey"; TimeZone = "Europe/Istanbul"; Url = "https://www.youtube.com/@Sozcutelevizyonu/streams" },
    @{ Alias = "RoyaNews"; Country = "Jordan"; TimeZone = "Asia/Amman"; Url = "https://www.youtube.com/royanews/streams" },
    @{ Alias = "AlMamlakaTV"; Country = "Jordan"; TimeZone = "Asia/Amman"; Url = "https://www.youtube.com/@AlMamlakaTV/streams" },
    @{ Alias = "AlEkhbariahSyria"; Country = "Syria"; TimeZone = "Asia/Damascus"; Url = "https://www.youtube.com/@AlekhbariahSY/streams" },
    @{ Alias = "Manoto"; Country = "Iran"; TimeZone = "Asia/Tehran"; Url = "https://www.youtube.com/@manototv/streams" }
)

$existing = Invoke-RestMethod "$ApiBase/api/streams" -Headers $headers
$alHadath = $existing | Where-Object Alias -eq "AlHadath" | Select-Object -First 1
if ($alHadath) {
    Invoke-RestMethod "$ApiBase/api/streams/$($alHadath.uid)/settings?country=SaudiArabia&timeZone=Asia%2FRiyadh" `
        -Method Post -Headers $headers | Out-Null
}

$results = @()
foreach ($definition in $streams) {
    $configuration = $existing | Where-Object Alias -eq $definition.Alias | Select-Object -First 1
    $created = $false

    try {
        if (!$configuration) {
            $body = @{
                alias = $definition.Alias
                country = $definition.Country
                url = $definition.Url
                type = "Video"
                quality = 360
                timeZone = $definition.TimeZone
                dailySplit = $true
                dailySplitAt = "00:00"
                scheduleWhenAvailable = $true
                enabled = $false
                language = "English"
            } | ConvertTo-Json

            $configuration = Invoke-RestMethod "$ApiBase/api/streams" `
                -Method Post -Headers $jsonHeaders -Body $body
            $created = $true
            $existing += $configuration
        }

        $probe = Invoke-RestMethod "$ApiBase/api/streams/$($configuration.uid)/probe" `
            -Method Post -Headers $headers

        $results += [pscustomobject][ordered]@{
            Alias = $definition.Alias
            Country = $definition.Country
            TimeZone = $definition.TimeZone
            Url = $definition.Url
            Created = $created
            Supported = $probe.supported
            Available = $probe.available
            MediaCount = $probe.mediaCount
            Variants = (($probe.variants | ForEach-Object quality) -join "; ")
            Error = ""
        }
    } catch {
        $results += [pscustomobject][ordered]@{
            Alias = $definition.Alias
            Country = $definition.Country
            TimeZone = $definition.TimeZone
            Url = $definition.Url
            Created = $created
            Supported = $false
            Available = $false
            MediaCount = 0
            Variants = ""
            Error = $_.Exception.Message
        }
    }

    $results | Export-Csv -LiteralPath $ReportPath -NoTypeInformation -Encoding UTF8
}

$results | Group-Object Available | Select-Object Name, Count | Format-Table -AutoSize
Write-Output "Report: $ReportPath"
