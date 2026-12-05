[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$ApkPath,
    [Parameter(Mandatory = $true)][ValidatePattern('^[0-9a-fA-F]{64}$')][string]$ExpectedSha256,
    [Parameter(Mandatory = $true)][ValidatePattern('^[0-9a-fA-F]{40}$')][string]$ExpectedCommit,
    [string]$PackageName = "io.github.hgwdwi.tsubakireader.preview",
    [string]$Serial = "",
    [string]$OutputDirectory = "",
    [string]$ReportJsonPath = "",
    [switch]$InstallApk
)

$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "ComicSourceAcceptancePolicy.ps1")

if ($PackageName -cne "io.github.hgwdwi.tsubakireader.preview") {
    throw "This acceptance script is restricted to the Preview package."
}

$resolvedApk = (Resolve-Path -LiteralPath $ApkPath).Path
$artifactDirectory = Split-Path -Parent $resolvedApk
$apkName = Split-Path -Leaf $resolvedApk
$actualSha256 = (Get-FileHash -LiteralPath $resolvedApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($actualSha256 -cne $ExpectedSha256.ToLowerInvariant()) {
    throw "Preview APK SHA-256 mismatch."
}

$commitFile = Join-Path $artifactDirectory "COMMIT.txt"
$checksumsFile = Join-Path $artifactDirectory "SHA256SUMS.txt"
if (-not (Test-Path -LiteralPath $commitFile -PathType Leaf)) {
    throw "COMMIT.txt is missing. Extract the complete Preview artifact."
}
if (-not (Test-Path -LiteralPath $checksumsFile -PathType Leaf)) {
    throw "SHA256SUMS.txt is missing. Extract the complete Preview artifact."
}
if ((Get-Content -LiteralPath $commitFile -Raw).Trim() -cne $ExpectedCommit) {
    throw "Preview artifact commit does not match ExpectedCommit."
}
$checksumLine = Get-Content -LiteralPath $checksumsFile |
    Where-Object { $_ -match ('^([0-9a-fA-F]{64})\s+\*?' + [regex]::Escape($apkName) + '$') } |
    Select-Object -First 1
if (-not $checksumLine) { throw "APK entry is missing from SHA256SUMS.txt." }
$checksumHash = [regex]::Match($checksumLine, '^([0-9a-fA-F]{64})\s+').Groups[1].Value
if ($checksumHash.ToLowerInvariant() -cne $actualSha256) {
    throw "SHA256SUMS.txt does not verify the selected Preview APK."
}

function Resolve-Adb {
    $command = Get-Command adb -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    $sdkRoots = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "E:\Tools\Android\Sdk", "E:\Android\Sdk")
    foreach ($root in $sdkRoots) {
        if ([string]::IsNullOrWhiteSpace($root)) { continue }
        $candidate = Join-Path $root "platform-tools\adb.exe"
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    throw "adb.exe was not found. Add Android platform-tools to PATH or set ANDROID_HOME."
}

$script:Adb = Resolve-Adb
function Invoke-Adb {
    param(
        [Parameter(Mandatory = $true)][string[]]$Arguments,
        [switch]$AllowFailure
    )
    $allArguments = @("-s", $script:Serial) + $Arguments
    $output = & $script:Adb @allArguments 2>&1
    $exitCode = $LASTEXITCODE
    if ($exitCode -ne 0 -and -not $AllowFailure) {
        throw ("ADB command failed (" + $exitCode + "): " + ($allArguments -join " ") +
            [Environment]::NewLine + ($output -join [Environment]::NewLine))
    }
    return @($output)
}

$deviceList = & $script:Adb devices -l 2>&1
if ($LASTEXITCODE -ne 0) { throw "adb devices failed: $deviceList" }
$onlineDevices = @(
    $deviceList | ForEach-Object { "$_" } |
        Where-Object { $_ -match '^\S+\s+device(?:\s|$)' }
)
if ([string]::IsNullOrWhiteSpace($Serial)) {
    if ($onlineDevices.Count -ne 1) {
        throw "Expected exactly one online ADB device; specify -Serial when multiple devices are connected."
    }
    $Serial = ($onlineDevices[0] -split '\s+')[0]
} elseif (-not ($onlineDevices | Where-Object {
    $_ -match ('^' + [regex]::Escape($Serial) + '\s+device(?:\s|$)')
})) {
    throw "Requested device '$Serial' is not online or not authorized."
}
$script:Serial = $Serial

if ([string]::IsNullOrWhiteSpace($OutputDirectory)) {
    $OutputDirectory = Join-Path (Get-Location).Path ("RC63-comic-source-evidence-" + (Get-Date -Format "yyyyMMdd-HHmmss"))
}
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$OutputDirectory = (Resolve-Path -LiteralPath $OutputDirectory).Path

function Save-Capture {
    param([string]$Name, [string[]]$Arguments)
    $output = Invoke-Adb -Arguments $Arguments -AllowFailure
    $output | Out-File -LiteralPath (Join-Path $OutputDirectory $Name) -Encoding utf8
}

function Get-InstalledApkDigest {
    $packagePaths = @(Invoke-Adb -Arguments @("shell", "pm", "path", $PackageName))
    $apkPaths = @()
    foreach ($line in $packagePaths) {
        if ("$line" -match '^package:(/data/app/[A-Za-z0-9._~+=/-]+/base\.apk)$') {
            $apkPaths += $Matches[1]
        }
    }
    if ($apkPaths.Count -ne 1) {
        throw "Expected one installed universal Preview base APK; split or unknown layouts are blocked."
    }
    $temporaryApk = Join-Path ([System.IO.Path]::GetTempPath()) ("rc63-installed-" + [guid]::NewGuid().ToString("N") + ".apk")
    try {
        $null = Invoke-Adb -Arguments @("pull", $apkPaths[0], $temporaryApk)
        if (-not (Test-Path -LiteralPath $temporaryApk -PathType Leaf)) {
            throw "Could not retrieve installed Preview APK for provenance verification."
        }
        return (Get-FileHash -LiteralPath $temporaryApk -Algorithm SHA256).Hash.ToLowerInvariant()
    } finally {
        if (Test-Path -LiteralPath $temporaryApk) {
            Remove-Item -LiteralPath $temporaryApk -Force
        }
    }
}

if ($InstallApk) {
    $installOutput = Invoke-Adb -Arguments @("install", "-r", $resolvedApk)
    $installOutput | Out-Host
}

$installedBefore = Get-InstalledApkDigest
if ($installedBefore -cne $actualSha256) {
    throw "Installed Preview APK does not match the exact candidate artifact."
}

$identity = [ordered]@{
    capturedAtLocal = (Get-Date).ToString("o")
    serial = $Serial
    packageName = $PackageName
    apkSha256 = $actualSha256
    expectedCommit = $ExpectedCommit
    installedApkSha256Before = $installedBefore
    model = ((Invoke-Adb -Arguments @("shell", "getprop", "ro.product.model")) -join "").Trim()
    manufacturer = ((Invoke-Adb -Arguments @("shell", "getprop", "ro.product.manufacturer")) -join "").Trim()
    androidRelease = ((Invoke-Adb -Arguments @("shell", "getprop", "ro.build.version.release")) -join "").Trim()
    sdk = ((Invoke-Adb -Arguments @("shell", "getprop", "ro.build.version.sdk")) -join "").Trim()
    fingerprint = ((Invoke-Adb -Arguments @("shell", "getprop", "ro.build.fingerprint")) -join "").Trim()
}
$identity | ConvertTo-Json -Depth 4 | Out-File -LiteralPath (Join-Path $OutputDirectory "device-identity.json") -Encoding utf8
Save-Capture -Name "package-before.txt" -Arguments @("shell", "dumpsys", "package", $PackageName)
Save-Capture -Name "storage-before.txt" -Arguments @("shell", "df", "/data")

Write-Host "===== RC63 LIVE COMIC SOURCE ACCEPTANCE ====="
Write-Host "DEVICE=$Serial"
Write-Host "PACKAGE=$PackageName"
Write-Host "APK_SHA256=$actualSha256"
Write-Host "EXPECTED_COMMIT=$ExpectedCommit"
Write-Host "EVIDENCE=$OutputDirectory"

$launchOutput = Invoke-Adb -Arguments @("shell", "monkey", "-p", $PackageName, "1")
$launchOutput | Out-File -LiteralPath (Join-Path $OutputDirectory "app-launch.txt") -Encoding utf8
Start-Sleep -Seconds 20

Write-Host ""
Write-Host "On the phone, open the comic source search screen."
Write-Host "Select 1-5 enabled sources and run the in-app source health check."
Write-Host "Use a publicly readable work title. Do not use private account content."
Write-Host "Optional: save the in-app Copy health report JSON clipboard contents to a file and pass -ReportJsonPath."
$confirmation = Read-Host "When the health-check report is visible on the phone, type RESULTS-VISIBLE"
if ($confirmation -cne "RESULTS-VISIBLE") {
    throw "Stopped: no visible in-app health-check result was confirmed."
}

$query = Read-Host "Enter the public test work title used (it will be hashed, not saved)"
if ([string]::IsNullOrWhiteSpace($query) -or $query.Length -gt 256) {
    throw "Test query must contain 1-256 characters."
}
$queryHashProvider = [System.Security.Cryptography.SHA256]::Create()
try {
    $queryHash = ([BitConverter]::ToString(
        $queryHashProvider.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($query))
    )).Replace("-", "").ToLowerInvariant()
} finally {
    $queryHashProvider.Dispose()
}
$query = $null

function Read-Choice {
    param([string]$Prompt, [string[]]$Allowed)
    while ($true) {
        $value = (Read-Host $Prompt).Trim().ToUpperInvariant()
        if ($Allowed -ccontains $value) { return $value }
        Write-Host ("Allowed values: " + ($Allowed -join ", "))
    }
}

function Read-Count {
    param([string]$Prompt)
    while ($true) {
        $raw = Read-Host $Prompt
        $parsed = 0
        if ([int]::TryParse($raw, [ref]$parsed) -and $parsed -ge 0 -and $parsed -le 10000) {
            return $parsed
        }
        Write-Host "Enter a whole number from 0 to 10000."
    }
}

$sourceReports = @()
if (-not [string]::IsNullOrWhiteSpace($ReportJsonPath)) {
    $importedReports = @(ConvertFrom-RC63HealthReportJson -Path $ReportJsonPath)
    foreach ($report in $importedReports) {
        $canOpenReader = $report.stages.search.status -eq "PASS" -and
            $report.stages.chapters.status -eq "PASS" -and
            $report.stages.pages.status -eq "PASS" -and
            $report.stages.image.status -in @("PASS", "RESOLVED_ONLY")
        if ($canOpenReader) {
            $readerSmoke = Read-Choice "Reader smoke for '$($report.sourceName)': opened chapter, rendered image, next/previous page [PASS/FAIL/BLOCKED]" @("PASS", "FAIL", "BLOCKED")
        } else {
            $readerSmoke = "BLOCKED"
            Write-Host "Reader smoke is BLOCKED for '$($report.sourceName)' because the imported report did not reach a usable page."
        }
        $sourceReports += [pscustomobject]@{
            sourceName = $report.sourceName
            healthOverall = $report.healthOverall
            stages = $report.stages
            readerSmoke = $readerSmoke
        }
    }
} else {
$sourceCount = Read-Count "How many source reports did you inspect (1-5)?"
if ($sourceCount -lt 1 -or $sourceCount -gt 5) { throw "The in-app health check supports 1-5 selected sources." }

$sourceReports = @()
for ($index = 1; $index -le $sourceCount; $index++) {
    Write-Host ""
    Write-Host "----- SOURCE $index OF $sourceCount -----"
    $sourceName = (Read-Host "Source display name (no URL)").Trim()
    if ([string]::IsNullOrWhiteSpace($sourceName) -or $sourceName.Length -gt 128 -or
        $sourceName -match 'https?://') {
        throw "Enter a short source display name, not a URL."
    }

    $searchStatus = Read-Choice "Search stage [PASS/EMPTY/FAIL/BLOCKED/NOT_RUN]" @("PASS","EMPTY","FAIL","BLOCKED","NOT_RUN")
    $searchCount = Read-Count "Search result count (0 if none)"
    Assert-RC63StageCount -Status $searchStatus -Count $searchCount

    $chapterStatus = Read-Choice "Chapter stage [PASS/EMPTY/FAIL/BLOCKED/NOT_RUN]" @("PASS","EMPTY","FAIL","BLOCKED","NOT_RUN")
    $chapterCount = Read-Count "Chapter count (0 if none)"
    Assert-RC63StageCount -Status $chapterStatus -Count $chapterCount

    $pageStatus = Read-Choice "Page-list stage [PASS/EMPTY/FAIL/BLOCKED/NOT_RUN]" @("PASS","EMPTY","FAIL","BLOCKED","NOT_RUN")
    $pageCount = Read-Count "Page count (0 if none)"
    Assert-RC63StageCount -Status $pageStatus -Count $pageCount

    $imageStatus = Read-Choice "Image stage [PASS/RESOLVED_ONLY/FAIL/BLOCKED/NOT_RUN]" @("PASS","RESOLVED_ONLY","FAIL","BLOCKED","NOT_RUN")
    $stageStatuses = @($searchStatus, $chapterStatus, $pageStatus, $imageStatus)
    $overall = Get-RC63HealthOverall -StageStatuses $stageStatuses

    if ($searchStatus -eq "PASS" -and $chapterStatus -eq "PASS" -and $pageStatus -eq "PASS" -and
        $imageStatus -in @("PASS","RESOLVED_ONLY")) {
        $readerSmoke = Read-Choice "Reader smoke: opened chapter, rendered image, next/previous page [PASS/FAIL/BLOCKED]" @("PASS","FAIL","BLOCKED")
    } else {
        $readerSmoke = "BLOCKED"
        Write-Host "Reader smoke is BLOCKED because the source health report did not reach a usable page."
    }

    $sourceReports += [pscustomobject]@{
        sourceName = $sourceName
        healthOverall = $overall
        stages = [ordered]@{
            search = [ordered]@{ status = $searchStatus; itemCount = $searchCount }
            chapters = [ordered]@{ status = $chapterStatus; itemCount = $chapterCount }
            pages = [ordered]@{ status = $pageStatus; itemCount = $pageCount }
            image = [ordered]@{ status = $imageStatus }
        }
        readerSmoke = $readerSmoke
    }
}

}

$deviceAcceptancePass = Test-RC63DeviceAcceptance -SourceReports $sourceReports
Save-Capture -Name "package-after.txt" -Arguments @("shell", "dumpsys", "package", $PackageName)
Save-Capture -Name "storage-after.txt" -Arguments @("shell", "df", "/data")
$installedAfter = Get-InstalledApkDigest
if ($installedAfter -cne $actualSha256) {
    throw "Installed Preview APK changed during the acceptance run."
}

$summary = [ordered]@{
    schemaVersion = 1
    completedAtLocal = (Get-Date).ToString("o")
    serial = $Serial
    packageName = $PackageName
    candidateCommit = $ExpectedCommit
    apkSha256 = $actualSha256
    installedApkSha256Before = $installedBefore
    installedApkSha256After = $installedAfter
    querySha256 = $queryHash
    sourceCount = $sourceReports.Count
    sourceReports = $sourceReports
    deviceSourceAcceptancePass = $deviceAcceptancePass
    releaseGatePass = $false
    note = "Manual-assisted live-source evidence only. It does not prove every catalogue entry, all chapters, offline backup/restore, or release readiness. No raw query, URL, screenshot, or logcat is stored."
}
$summary | ConvertTo-Json -Depth 8 |
    Out-File -LiteralPath (Join-Path $OutputDirectory "acceptance-summary.json") -Encoding utf8

Write-Host ""
Write-Host "===== RC63 ACCEPTANCE EVIDENCE COMPLETE ====="
Write-Host "SUMMARY=$(Join-Path $OutputDirectory 'acceptance-summary.json')"
if ($deviceAcceptancePass) {
    Write-Host "DEVICE_SOURCE_ACCEPTANCE=PASS"
} else {
    Write-Warning "DEVICE_SOURCE_ACCEPTANCE=NOT_PASS; inspect acceptance-summary.json."
}
Write-Host "RELEASE_GATE=NOT_PASSED"
