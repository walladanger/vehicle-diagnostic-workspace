[CmdletBinding()]
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [ValidateScript({ Test-Path -LiteralPath $_ -PathType Leaf })]
    [string]$ApkPath,

    [string]$OutputRoot = (Join-Path $PSScriptRoot "analysis"),
    [string]$ToolsRoot = (Join-Path $PSScriptRoot ".tools"),
    [string]$NativeLibraryRoot,
    [switch]$SkipDownloads
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

function Write-Step {
    param([string]$Message)
    Write-Host "`n==> $Message" -ForegroundColor Cyan
}

function Get-LatestGithubAsset {
    param(
        [Parameter(Mandatory = $true)][string]$Repository,
        [Parameter(Mandatory = $true)][scriptblock]$Selector
    )

    $headers = @{
        "Accept"     = "application/vnd.github+json"
        "User-Agent" = "authorized-apk-analysis-pipeline"
    }
    $release = Invoke-RestMethod `
        -Uri "https://api.github.com/repos/$Repository/releases/latest" `
        -Headers $headers
    $asset = @($release.assets) | Where-Object $Selector | Select-Object -First 1
    if (-not $asset) {
        throw "No matching asset was found in the latest $Repository release."
    }
    return $asset
}

function Expand-ZipFresh {
    param([string]$Archive, [string]$Destination)

    if (Test-Path -LiteralPath $Destination) {
        Remove-Item -LiteralPath $Destination -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $Destination | Out-Null
    Expand-Archive -LiteralPath $Archive -DestinationPath $Destination -Force
}

function Ensure-Jadx {
    $jadxHome = Join-Path $ToolsRoot "jadx"
    $jadxBat = Get-ChildItem -LiteralPath $jadxHome -Filter "jadx.bat" -Recurse `
        -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($jadxBat) {
        return [pscustomobject]@{ Mode = "Batch"; Path = $jadxBat.FullName; Root = $jadxHome }
    }
    $jadxJar = Get-ChildItem -LiteralPath $jadxHome -Filter "jadx-gui-*-all.jar" -Recurse `
        -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($jadxJar) {
        return [pscustomobject]@{ Mode = "Jar"; Path = $jadxJar.FullName; Root = $jadxHome }
    }
    if ($SkipDownloads) {
        throw "Jadx is missing from '$jadxHome' and -SkipDownloads was supplied."
    }

    Write-Step "Downloading Jadx with its bundled Windows JRE"
    New-Item -ItemType Directory -Force -Path $ToolsRoot | Out-Null
    $asset = Get-LatestGithubAsset -Repository "skylot/jadx" -Selector {
        $_.name -match "^jadx-gui-.+-with-jre-win\.zip$"
    }
    $archive = Join-Path $ToolsRoot $asset.name
    Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $archive
    Expand-ZipFresh -Archive $archive -Destination $jadxHome
    Remove-Item -LiteralPath $archive -Force

    $jadxBat = Get-ChildItem -LiteralPath $jadxHome -Filter "jadx.bat" -Recurse `
        -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($jadxBat) {
        return [pscustomobject]@{ Mode = "Batch"; Path = $jadxBat.FullName; Root = $jadxHome }
    }
    $jadxJar = Get-ChildItem -LiteralPath $jadxHome -Filter "jadx-gui-*-all.jar" -Recurse `
        -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($jadxJar) {
        return [pscustomobject]@{ Mode = "Jar"; Path = $jadxJar.FullName; Root = $jadxHome }
    }
    throw "The Jadx archive did not contain a CLI launcher or all-in-one JAR."
}

function Ensure-Apktool {
    $apktoolHome = Join-Path $ToolsRoot "apktool"
    $apktoolJar = Get-ChildItem -LiteralPath $apktoolHome -Filter "apktool*.jar" `
        -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($apktoolJar) {
        return $apktoolJar.FullName
    }
    if ($SkipDownloads) {
        throw "Apktool is missing from '$apktoolHome' and -SkipDownloads was supplied."
    }

    Write-Step "Downloading Apktool"
    New-Item -ItemType Directory -Force -Path $apktoolHome | Out-Null
    $asset = Get-LatestGithubAsset -Repository "iBotPeaches/Apktool" -Selector {
        $_.name -match "^apktool_.+\.jar$"
    }
    $destination = Join-Path $apktoolHome $asset.name
    Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $destination
    return $destination
}

function Get-BundledJava {
    param([string]$JadxRoot)

    $java = Get-ChildItem -LiteralPath $JadxRoot -Filter "java.exe" -Recurse `
        -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -match "[\\/]bin[\\/]java\.exe$" } |
        Select-Object -First 1
    if ($java) {
        return $java.FullName
    }

    $systemJava = Get-Command java -ErrorAction SilentlyContinue
    if ($systemJava) {
        return $systemJava.Source
    }
    throw "No Java runtime was found."
}

function Export-PatternHits {
    param(
        [string[]]$Roots,
        [string]$Pattern,
        [string]$Destination,
        [int]$Limit = 10000
    )

    $extensions = @(".java", ".kt", ".xml", ".smali", ".json", ".txt", ".properties")
    $hits = [System.Collections.Generic.List[object]]::new()
    foreach ($root in $Roots) {
        if (-not (Test-Path -LiteralPath $root)) {
            continue
        }
        $files = Get-ChildItem -LiteralPath $root -Recurse -File |
            Where-Object { $extensions -contains $_.Extension.ToLowerInvariant() }
        foreach ($file in $files) {
            $matches = Select-String -LiteralPath $file.FullName -Pattern $Pattern `
                -AllMatches -CaseSensitive:$false -ErrorAction SilentlyContinue
            foreach ($match in $matches) {
                $hits.Add([pscustomobject]@{
                    File = $file.FullName
                    Line = $match.LineNumber
                    Text = $match.Line.Trim()
                })
                if ($hits.Count -ge $Limit) {
                    break
                }
            }
            if ($hits.Count -ge $Limit) {
                break
            }
        }
        if ($hits.Count -ge $Limit) {
            break
        }
    }

    $hits | Export-Csv -LiteralPath $Destination -NoTypeInformation -Encoding UTF8
}

function Export-NativeLibraryAnalysis {
    param(
        [Parameter(Mandatory = $true)][string]$LibraryRoot,
        [Parameter(Mandatory = $true)][string]$Destination
    )

    $resolvedRoot = (Resolve-Path -LiteralPath $LibraryRoot).Path
    $stringsRoot = Join-Path $Destination "strings"
    New-Item -ItemType Directory -Force -Path $stringsRoot | Out-Null
    $servicePattern = [regex]::new(
        'maintenance|service|reset|parking|brake|\bEPB\b|\bDPF\b|regenerat|actuat|calibrat|adaptation|bleed|injector|throttle|steering|\bSAS\b|\bABS\b|\bSRS\b|airbag|transmission|oil|battery|\bBMS\b|diagnostic|routine|\bUDS\b|\bOBD\b|\bCAN\b',
        [Text.RegularExpressions.RegexOptions]::IgnoreCase
    )
    $inventory = [Collections.Generic.List[object]]::new()
    $focusedHits = [Collections.Generic.List[object]]::new()

    foreach ($library in Get-ChildItem -LiteralPath $resolvedRoot -Filter "*.so" -File) {
        Write-Host "    Native strings: $($library.Name)"
        $bytes = [IO.File]::ReadAllBytes($library.FullName)
        $hash = Get-FileHash -LiteralPath $library.FullName -Algorithm SHA256
        $isElf = $bytes.Length -ge 20 -and $bytes[0] -eq 0x7f -and
            $bytes[1] -eq 0x45 -and $bytes[2] -eq 0x4c -and $bytes[3] -eq 0x46
        $elfClass = if ($isElf -and $bytes[4] -eq 2) { "ELF64" } elseif ($isElf) { "ELF32" } else { "Unknown" }
        $machine = if ($isElf) { [BitConverter]::ToUInt16($bytes, 18) } else { 0 }
        $architecture = switch ($machine) {
            3 { "x86" }
            40 { "ARM" }
            62 { "x86-64" }
            183 { "AArch64" }
            default { "machine-$machine" }
        }

        $stringFile = Join-Path $stringsRoot "$($library.BaseName).txt"
        $writer = [IO.StreamWriter]::new($stringFile, $false, [Text.UTF8Encoding]::new($false))
        $stringCount = 0
        try {
            $binaryText = [Text.Encoding]::Latin1.GetString($bytes)
            foreach ($match in [regex]::Matches($binaryText, '[\x20-\x7e]{4,}')) {
                $text = $match.Value
                $writer.WriteLine($text)
                $stringCount++
                if ($servicePattern.IsMatch($text)) {
                    $focusedHits.Add([pscustomobject]@{
                        Library = $library.Name
                        Text = $text
                    })
                }
            }
            $binaryText = $null
        } finally {
            $writer.Dispose()
        }

        $inventory.Add([pscustomobject]@{
            Name = $library.Name
            SizeBytes = $library.Length
            SHA256 = $hash.Hash
            Format = $elfClass
            Architecture = $architecture
            PrintableStrings = $stringCount
            SourcePath = $library.FullName
        })
    }

    $inventory | Export-Csv -LiteralPath (Join-Path $Destination "inventory.csv") `
        -NoTypeInformation -Encoding UTF8
    $focusedHits | Export-Csv -LiteralPath (Join-Path $Destination "service-string-hits.csv") `
        -NoTypeInformation -Encoding UTF8
}

$resolvedApk = (Resolve-Path -LiteralPath $ApkPath).Path
$apkBaseName = [IO.Path]::GetFileNameWithoutExtension($resolvedApk)
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$runRoot = Join-Path $OutputRoot "$apkBaseName-$timestamp"
$rawRoot = Join-Path $runRoot "raw-apk"
$apktoolRoot = Join-Path $runRoot "apktool"
$jadxRoot = Join-Path $runRoot "jadx"
$reportsRoot = Join-Path $runRoot "reports"

Write-Step "Preparing analysis folder"
foreach ($directory in @($runRoot, $rawRoot, $reportsRoot)) {
    New-Item -ItemType Directory -Force -Path $directory | Out-Null
}

$jadx = Ensure-Jadx
$apktoolJar = Ensure-Apktool
$javaExe = Get-BundledJava -JadxRoot $jadx.Root

Write-Step "Recording APK identity and extracting the raw archive"
$hash = Get-FileHash -LiteralPath $resolvedApk -Algorithm SHA256
$apkInfo = [ordered]@{
    source_path = $resolvedApk
    file_name = [IO.Path]::GetFileName($resolvedApk)
    size_bytes = (Get-Item -LiteralPath $resolvedApk).Length
    sha256 = $hash.Hash
    analyzed_at = (Get-Date).ToString("o")
}
$apkInfo | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $reportsRoot "apk-info.json")
Add-Type -AssemblyName System.IO.Compression.FileSystem
[IO.Compression.ZipFile]::ExtractToDirectory($resolvedApk, $rawRoot)

Write-Step "Decoding resources, manifest, and smali with Apktool"
& $javaExe -jar $apktoolJar d -f -o $apktoolRoot $resolvedApk
if ($LASTEXITCODE -ne 0) {
    throw "Apktool failed with exit code $LASTEXITCODE."
}

Write-Step "Decompiling Java-like source and resources with Jadx"
if ($jadx.Mode -eq "Batch") {
    & $jadx.Path --output-dir $jadxRoot --show-bad-code $resolvedApk
} else {
    & $javaExe -cp $jadx.Path jadx.cli.JadxCLI `
        --output-dir $jadxRoot --show-bad-code $resolvedApk
}
if ($LASTEXITCODE -ne 0) {
    Write-Warning "Jadx reported exit code $LASTEXITCODE. Partial output may still be useful."
}

Write-Step "Building UI and integration inventories"
$layoutRoots = @(
    (Join-Path $apktoolRoot "res\layout"),
    (Join-Path $apktoolRoot "res\layout-land"),
    (Join-Path $apktoolRoot "res\navigation"),
    (Join-Path $apktoolRoot "res\menu"),
    (Join-Path $apktoolRoot "res\xml")
)
$uiFiles = foreach ($root in $layoutRoots) {
    if (Test-Path -LiteralPath $root) {
        Get-ChildItem -LiteralPath $root -Recurse -File | Select-Object @{
            Name = "Category"; Expression = { Split-Path $_.DirectoryName -Leaf }
        }, @{
            Name = "RelativePath"; Expression = {
                $_.FullName.Substring($apktoolRoot.Length).TrimStart("\")
            }
        }, Length
    }
}
$uiFiles | Export-Csv -LiteralPath (Join-Path $reportsRoot "ui-files.csv") `
    -NoTypeInformation -Encoding UTF8

$defaultStrings = Join-Path $apktoolRoot "res\values\strings.xml"
if (Test-Path -LiteralPath $defaultStrings) {
    [xml]$stringResources = Get-Content -LiteralPath $defaultStrings -Raw
    $stringResources.resources.string |
        Where-Object { $_.name -match "^service_[a-z0-9]{2,4}$" } |
        ForEach-Object {
            [pscustomobject]@{
                Code = $_.name.Substring("service_".Length).ToUpperInvariant()
                Label = $_.'#text'
                ResourceName = $_.name
            }
        } |
        Export-Csv -LiteralPath (Join-Path $reportsRoot "service-catalog.csv") `
            -NoTypeInformation -Encoding UTF8
}

$scanRoots = @($jadxRoot, $apktoolRoot)
$networkPattern = 'https?://|wss?://|@(?:GET|POST|PUT|PATCH|DELETE|Headers|Body|Query|Path)\b|Retrofit|OkHttp|WebSocket|Socket|Bluetooth|UsbManager|NsdManager|MQTT|gRPC'
$servicePattern = 'maintenance|service.?reset|parking.?brake|\bEPB\b|electronic.?brake|\bDPF\b|regeneration|actuat|calibrat|adaptation|bleed|injector|throttle|steering.?angle|\bSAS\b|\bABS\b|\bSRS\b|airbag|transmission|oil.?reset|battery.?reset|\bBMS\b|diagnostic|routine.?control|UDS|OBD|CAN.?bus|ISO.?14229|0x(?:10|11|14|19|22|27|2E|31|3E|85)\b'
$uiBindingPattern = 'setContentView|inflate\(|findViewById|ViewBinding|DataBinding|NavController|FragmentTransaction|setOnClickListener|android:onClick|@Composable|setContent\s*\{'
$securityPattern = 'api.?key|client.?secret|access.?token|bearer\s+|password|private.?key|BEGIN (?:RSA |EC )?PRIVATE KEY'

Export-PatternHits -Roots $scanRoots -Pattern $networkPattern `
    -Destination (Join-Path $reportsRoot "network-and-backend-hits.csv")
Export-PatternHits -Roots $scanRoots -Pattern $servicePattern `
    -Destination (Join-Path $reportsRoot "service-action-hits.csv")
Export-PatternHits -Roots $scanRoots -Pattern $uiBindingPattern `
    -Destination (Join-Path $reportsRoot "ui-binding-hits.csv")
Export-PatternHits -Roots $scanRoots -Pattern $securityPattern `
    -Destination (Join-Path $reportsRoot "possible-secrets-review-do-not-reuse.csv")

$nativeFiles = Get-ChildItem -LiteralPath $rawRoot -Recurse -File |
    Where-Object { $_.Extension -eq ".so" } |
    Select-Object @{
        Name = "RelativePath"; Expression = {
            $_.FullName.Substring($rawRoot.Length).TrimStart("\")
        }
    }, Length
$nativeFiles | Export-Csv -LiteralPath (Join-Path $reportsRoot "native-libraries.csv") `
    -NoTypeInformation -Encoding UTF8

$dexFiles = Get-ChildItem -LiteralPath $rawRoot -Filter "classes*.dex" -File |
    Select-Object Name, Length
$dexFiles | Export-Csv -LiteralPath (Join-Path $reportsRoot "dex-files.csv") `
    -NoTypeInformation -Encoding UTF8

if (-not [string]::IsNullOrWhiteSpace($NativeLibraryRoot)) {
    Write-Step "Analyzing standalone native manufacturer libraries"
    Export-NativeLibraryAnalysis -LibraryRoot $NativeLibraryRoot `
        -Destination (Join-Path $runRoot "external-native-libraries")
}

$summary = @"
APK analysis completed
======================
APK: $resolvedApk
SHA-256: $($hash.Hash)

Primary output:
- Recovered resources and smali: $apktoolRoot
- Java-like decompiled source: $jadxRoot
- Focused inventories: $reportsRoot
$(if ($NativeLibraryRoot) { "- External native analysis: $(Join-Path $runRoot 'external-native-libraries')" })

Start with:
1. reports\ui-files.csv
2. reports\ui-binding-hits.csv
3. reports\network-and-backend-hits.csv
4. reports\service-action-hits.csv
5. apktool\AndroidManifest.xml

Safety note:
Service-action hits are static-analysis candidates, not validated vehicle commands.
Do not run actuator, brake, reset, coding, or calibration routines against a real
vehicle until protocol, preconditions, timeout behavior, and recovery are verified
on a simulator or bench setup.
"@
$summary | Set-Content -LiteralPath (Join-Path $runRoot "START-HERE.txt")

Write-Host "`nAnalysis complete: $runRoot" -ForegroundColor Green
Write-Host "Open START-HERE.txt, then the reports folder."
