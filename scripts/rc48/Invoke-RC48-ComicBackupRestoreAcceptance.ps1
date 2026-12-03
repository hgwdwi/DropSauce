[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$ApkPath,
    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[0-9a-fA-F]{64}$')]
    [string]$ExpectedSha256,
    [string]$ExpectedCommit = "",
    [string]$PackageName = "io.github.hgwdwi.tsubakireader.preview",
    [string]$Serial = "",
    [string]$BackupDevicePath = "/sdcard/Download/RC48-offline-comic-backup.zip",
    [string]$OutputDirectory = "",
    [switch]$InstallApk,
    [switch]$TestFreshInstall
)

$ErrorActionPreference = "Stop"

function Resolve-Adb {
    $command = Get-Command adb -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    $sdkRoots = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "E:\Tools\Android\Sdk", "E:\Android\Sdk")
    foreach ($root in $sdkRoots) {
        if ([string]::IsNullOrWhiteSpace($root)) { continue }
        $candidate = Join-Path $root "platform-tools\adb.exe"
        if (Test-Path $candidate) { return $candidate }
    }
    throw "adb.exe was not found. Add Android platform-tools to PATH or set ANDROID_HOME."
}

function Invoke-Adb {
    param([Parameter(Mandatory = $true)][string[]]$Arguments, [switch]$AllowFailure)
    $allArguments = @("-s", $script:Serial) + $Arguments
    $output = & $script:Adb @allArguments 2>&1
    $exitCode = $LASTEXITCODE
    if ($exitCode -ne 0 -and -not $AllowFailure) {
        throw ("adb command failed (" + $exitCode + "): " + ($allArguments -join " ") +
            [Environment]::NewLine + ($output -join [Environment]::NewLine))
    }
    return $output
}

function Save-AdbCapture {
    param([string]$Name, [string[]]$Arguments)
    $output = Invoke-Adb -Arguments $Arguments -AllowFailure
    $output | Out-File -FilePath (Join-Path $OutputDirectory $Name) -Encoding utf8
}

function Test-DeviceFile {
    param([string]$Path)
    $null = Invoke-Adb -Arguments @("shell", "test", "-f", $Path) -AllowFailure
    return ($LASTEXITCODE -eq 0)
}

function Read-ManualResult {
    param([string]$Prompt)
    $value = Read-Host $Prompt
    if ($value -notin @("PASS", "FAIL", "BLOCKED")) {
        throw "Enter PASS, FAIL or BLOCKED."
    }
    return $value
}

$resolvedApk = (Resolve-Path -LiteralPath $ApkPath).Path
$actualSha256 = (Get-FileHash -LiteralPath $resolvedApk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($actualSha256 -ne $ExpectedSha256.ToLowerInvariant()) {
    throw "APK SHA-256 mismatch. Expected $ExpectedSha256, actual $actualSha256."
}
if (-not [string]::IsNullOrWhiteSpace($ExpectedCommit)) {
    if ($ExpectedCommit -notmatch '^[0-9a-fA-F]{40}$') { throw "ExpectedCommit must be a full 40-character Git SHA." }
    $commitFile = Join-Path (Split-Path -Parent $resolvedApk) "COMMIT.txt"
    if (-not (Test-Path -LiteralPath $commitFile)) { throw "ExpectedCommit was supplied but COMMIT.txt is missing." }
    if ((Get-Content -LiteralPath $commitFile -Raw).Trim() -ne $ExpectedCommit) {
        throw "APK artifact commit does not match ExpectedCommit."
    }
}
if ($BackupDevicePath -notmatch '^/sdcard/Download/[A-Za-z0-9._-]+\.zip$' -or $BackupDevicePath.Contains("..")) {
    throw "BackupDevicePath must be a simple ZIP filename directly under /sdcard/Download."
}

$script:Adb = Resolve-Adb
$deviceList = & $script:Adb devices -l 2>&1
if ($LASTEXITCODE -ne 0) { throw "adb devices failed: $deviceList" }
$onlineDevices = @($deviceList | ForEach-Object { "$_" } | Where-Object { $_ -match '^\S+\s+device(?:\s|$)' })
if ([string]::IsNullOrWhiteSpace($Serial)) {
    if ($onlineDevices.Count -ne 1) { throw "Expected exactly one online ADB device; specify -Serial if multiple are connected." }
    $Serial = ($onlineDevices[0] -split '\s+')[0]
} elseif (-not ($onlineDevices | Where-Object { $_ -match ('^' + [regex]::Escape($Serial) + '\s+device(?:\s|$)') })) {
    throw "Requested device '$Serial' is not online or not authorized."
}
$script:Serial = $Serial

if ([string]::IsNullOrWhiteSpace($OutputDirectory)) {
    $OutputDirectory = Join-Path (Get-Location).Path ("RC48-device-evidence-" + (Get-Date -Format "yyyyMMdd-HHmmss"))
}
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$OutputDirectory = (Resolve-Path -LiteralPath $OutputDirectory).Path

Write-Host "===== RC48 COMIC BACKUP / RESTORE ACCEPTANCE ====="
Write-Host "DEVICE=$Serial"
Write-Host "PACKAGE=$PackageName"
Write-Host "APK=$resolvedApk"
Write-Host "APK_SHA256=$actualSha256"
Write-Host "EXPECTED_COMMIT=$ExpectedCommit"
Write-Host "EVIDENCE=$OutputDirectory"

if ($InstallApk) {
    Invoke-Adb -Arguments @("install", "-r", $resolvedApk) | Out-Host
}
$packagePath = Invoke-Adb -Arguments @("shell", "pm", "path", $PackageName) -AllowFailure
if (-not (($packagePath -join [Environment]::NewLine) -match '^package:')) {
    throw "Package '$PackageName' is not installed. Re-run with -InstallApk."
}

$identity = [ordered]@{
    capturedAtLocal = (Get-Date).ToString("o")
    serial = $Serial
    packageName = $PackageName
    apkPath = $resolvedApk
    apkSha256 = $actualSha256
    expectedCommit = $ExpectedCommit
    model = ((Invoke-Adb @("shell", "getprop", "ro.product.model")) -join "").Trim()
    manufacturer = ((Invoke-Adb @("shell", "getprop", "ro.product.manufacturer")) -join "").Trim()
    androidRelease = ((Invoke-Adb @("shell", "getprop", "ro.build.version.release")) -join "").Trim()
    sdk = ((Invoke-Adb @("shell", "getprop", "ro.build.version.sdk")) -join "").Trim()
    fingerprint = ((Invoke-Adb @("shell", "getprop", "ro.build.fingerprint")) -join "").Trim()
}
$identity | ConvertTo-Json -Depth 4 | Out-File (Join-Path $OutputDirectory "device-identity.json") -Encoding utf8
Save-AdbCapture -Name "package-before.txt" -Arguments @("shell", "dumpsys", "package", $PackageName)
Save-AdbCapture -Name "storage-before.txt" -Arguments @("shell", "df", "/data")

Invoke-Adb -Arguments @("monkey", "-p", $PackageName, "1") | Out-Null
Start-Sleep -Seconds 20
Write-Host ""
Write-Host "Open the app and confirm that at least one offline comic chapter is downloaded."
Write-Host "Set a non-first-page reading position, then use the app Backup action."
Write-Host "In the Android file picker, save exactly to Download/$(Split-Path -Leaf $BackupDevicePath)."
$confirmation = Read-Host "When the backup ZIP has been saved, type BACKUP-SAVED"
if ($confirmation -cne "BACKUP-SAVED") { throw "Stopped: backup creation was not confirmed." }
if (-not (Test-DeviceFile -Path $BackupDevicePath)) {
    throw "Backup ZIP was not found at $BackupDevicePath."
}

$hostBackup = Join-Path $OutputDirectory "RC48-offline-comic-backup.zip"
Invoke-Adb -Arguments @("pull", $BackupDevicePath, $hostBackup) | Out-Host
if (-not (Test-Path -LiteralPath $hostBackup) -or (Get-Item -LiteralPath $hostBackup).Length -le 0) {
    throw "Could not pull a non-empty backup ZIP from the device."
}

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [System.IO.Compression.ZipFile]::OpenRead($hostBackup)
try {
    $entryNames = @($archive.Entries | ForEach-Object { $_.FullName })
    if (@($entryNames | Select-Object -Unique).Count -ne $entryNames.Count) { throw "Backup ZIP contains duplicate entry names." }
    if ($entryNames -notcontains "backup.json") { throw "Backup ZIP is missing backup.json." }
    foreach ($name in $entryNames) {
        if ($name -ne "backup.json" -and
            $name -notmatch '^chapters/comic-offline-v1-[0-9a-f]{64}/(manifest\.json|comicv1-[0-9a-f]{64}-[0-9a-f]{64}\.(jpg|png))$') {
            throw "Backup ZIP contains an unexpected path: $name"
        }
    }
    $rootEntry = $archive.GetEntry("backup.json")
    $reader = New-Object System.IO.StreamReader($rootEntry.Open())
    try { $rootDocument = $reader.ReadToEnd() | ConvertFrom-Json }
    finally { $reader.Dispose() }
    if ($rootDocument.version -ne 1 -or @($rootDocument.chapters).Count -lt 1) {
        throw "Backup root manifest has an unsupported version or no chapters."
    }
    foreach ($chapter in @($rootDocument.chapters)) {
        if ($chapter.id -notmatch '^comic-offline-v1-[0-9a-f]{64}$') { throw "Invalid chapter ID in backup root manifest." }
        if ($entryNames -notcontains ("chapters/" + $chapter.id + "/manifest.json")) {
            throw "Backup is missing chapter manifest for $($chapter.id)."
        }
    }
} finally {
    $archive.Dispose()
}

$backupInfo = [ordered]@{
    path = $hostBackup
    bytes = (Get-Item -LiteralPath $hostBackup).Length
    sha256 = (Get-FileHash -LiteralPath $hostBackup -Algorithm SHA256).Hash.ToLowerInvariant()
    entryCount = $entryNames.Count
    chapterCount = @($rootDocument.chapters).Count
}
$backupInfo | ConvertTo-Json -Depth 4 | Out-File (Join-Path $OutputDirectory "backup-archive-validation.json") -Encoding utf8
Invoke-Adb -Arguments @("push", $hostBackup, $BackupDevicePath) | Out-Host

if ($TestFreshInstall) {
    Write-Warning "The next operation clears ALL app-private data for $PackageName, including source configuration and offline cache."
    Write-Warning "A verified host copy of the backup ZIP already exists."
    $confirmation = Read-Host "Type CLEAR-APP-DATA to erase this app's private data"
    if ($confirmation -cne "CLEAR-APP-DATA") { throw "Fresh-install test cancelled; app data was not cleared." }
    $clearOutput = Invoke-Adb -Arguments @("shell", "pm", "clear", $PackageName)
    if (($clearOutput -join " ") -notmatch "Success") { throw "Android did not confirm app data clear: $clearOutput" }
}

Invoke-Adb -Arguments @("monkey", "-p", $PackageName, "1") | Out-Null
Start-Sleep -Seconds 20
Write-Host ""
Write-Host "In the app, choose Restore and select Download/$(Split-Path -Leaf $BackupDevicePath)."
$confirmation = Read-Host "When restore finishes and imported/skipped counts are visible, type RESTORE-FINISHED"
if ($confirmation -cne "RESTORE-FINISHED") { throw "Restore completion was not confirmed." }
Write-Host "Verify chapter order, saved reading position and page display. Then enable airplane mode and open the restored chapter."
$restoreResult = Read-ManualResult -Prompt "Restore and metadata result (PASS / FAIL / BLOCKED)"
$offlineResult = Read-ManualResult -Prompt "Offline page and resume-position result (PASS / FAIL / BLOCKED)"

Save-AdbCapture -Name "package-after.txt" -Arguments @("shell", "dumpsys", "package", $PackageName)
Save-AdbCapture -Name "storage-after.txt" -Arguments @("shell", "df", "/data")
Save-AdbCapture -Name "logcat-after.txt" -Arguments @("logcat", "-d", "-v", "time", "-s", "ComicOfflineBackup:*", "ComicOfflineRestore:*", "ComicOfflineChapterStore:*")

$summary = [ordered]@{
    completedAtLocal = (Get-Date).ToString("o")
    serial = $Serial
    packageName = $PackageName
    apkSha256 = $actualSha256
    expectedCommit = $ExpectedCommit
    freshInstallDataCleared = [bool]$TestFreshInstall
    backupArchive = $backupInfo
    restoreAndMetadata = $restoreResult
    offlinePageAndResume = $offlineResult
    evidenceDirectory = $OutputDirectory
    releaseGatePass = ($restoreResult -eq "PASS" -and $offlineResult -eq "PASS")
    note = "Manual results are operator-entered. Review diagnostic captures before sharing; script exit alone does not prove acceptance."
}
$summary | ConvertTo-Json -Depth 6 | Out-File (Join-Path $OutputDirectory "acceptance-summary.json") -Encoding utf8

Write-Host ""
Write-Host "===== RC48 DEVICE ACCEPTANCE CAPTURE COMPLETE ====="
Write-Host "SUMMARY=$(Join-Path $OutputDirectory 'acceptance-summary.json')"
if (-not $summary.releaseGatePass) { Write-Warning "RC48 physical-device backup/restore gate is not PASS." }
