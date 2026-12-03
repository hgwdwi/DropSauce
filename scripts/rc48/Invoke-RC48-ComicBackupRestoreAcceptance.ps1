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
function Read-ZipEntryBounded {
    param(
        [Parameter(Mandatory = $true)]
        [object]$Entry,
        [Parameter(Mandatory = $true)]
        [long]$MaximumBytes
    )
    if ($Entry.Length -gt $MaximumBytes) {
        throw "ZIP entry exceeds its permitted uncompressed size: $($Entry.FullName)"
    }
    $inputStream = $Entry.Open()
    $memory = New-Object System.IO.MemoryStream
    try {
        $buffer = New-Object byte[] 65536
        [long]$total = 0
        while (($read = $inputStream.Read($buffer, 0, $buffer.Length)) -gt 0) {
            $total += $read
            if ($total -gt $MaximumBytes) {
                throw "ZIP entry exceeded its permitted size while streaming: $($Entry.FullName)"
            }
            $memory.Write($buffer, 0, $read)
        }
        if ($total -ne $Entry.Length) {
            throw "ZIP entry length does not match its central-directory metadata: $($Entry.FullName)"
        }
        return ,($memory.ToArray())
    } finally {
        $inputStream.Dispose()
        $memory.Dispose()
    }
}

function Get-ByteArraySha256 {
    param([Parameter(Mandatory = $true)][byte[]]$Bytes)
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        return ([BitConverter]::ToString($sha.ComputeHash($Bytes))).Replace("-", "").ToLowerInvariant()
    } finally {
        $sha.Dispose()
    }
}

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [System.IO.Compression.ZipFile]::OpenRead($hostBackup)
try {
    $entries = @($archive.Entries)
    if ($entries.Count -lt 2 -or $entries.Count -gt 100000) {
        throw "Backup ZIP entry count is outside the supported range."
    }

    $entryByName = @{}
    $entryNames = New-Object 'System.Collections.Generic.List[string]'
    [long]$declaredUncompressedBytes = 0
    [long]$maximumArchiveBytes = 1GB + (100L * 4MB) + 1MB
    foreach ($entry in $entries) {
        $name = [string]$entry.FullName
        if ([string]::IsNullOrWhiteSpace($name) -or $name.EndsWith("/")) {
            throw "Backup ZIP contains an empty or directory entry."
        }
        if ($entryByName.ContainsKey($name)) {
            throw "Backup ZIP contains duplicate entry names: $name"
        }
        if ($name -ne "backup.json" -and
            $name -notmatch '^chapters/(comic-offline-v1-[0-9a-f]{64})/(manifest\.json|comicv1-[0-9a-f]{64}-[0-9a-f]{64}\.(jpg|png))$') {
            throw "Backup ZIP contains an unexpected path: $name"
        }
        $entryByName[$name] = $entry
        $entryNames.Add($name)
        $declaredUncompressedBytes += [long]$entry.Length
        if ($declaredUncompressedBytes -gt $maximumArchiveBytes) {
            throw "Backup ZIP exceeds the maximum permitted uncompressed size."
        }
    }

    if (-not $entryByName.ContainsKey("backup.json")) {
        throw "Backup ZIP is missing backup.json."
    }
    $rootBytes = Read-ZipEntryBounded -Entry $entryByName["backup.json"] -MaximumBytes 1MB
    $rootText = [System.Text.Encoding]::UTF8.GetString($rootBytes)
    $rootDocument = $rootText | ConvertFrom-Json
    if ($rootDocument.version -ne 1) {
        throw "Backup root manifest has an unsupported version."
    }
    $rootChapters = @($rootDocument.chapters)
    if ($rootChapters.Count -lt 1 -or $rootChapters.Count -gt 100) {
        throw "Backup root manifest chapter count is outside the supported range."
    }

    $expectedEntryNames = New-Object 'System.Collections.Generic.HashSet[string]'
    $null = $expectedEntryNames.Add("backup.json")
    $seenChapterIds = @{}
    [long]$totalPayloadBytes = 0
    [long]$verifiedPageCount = 0

    foreach ($rootChapter in $rootChapters) {
        $chapterId = [string]$rootChapter.id
        if ($chapterId -cnotmatch '^comic-offline-v1-[0-9a-f]{64}$') {
            throw "Invalid chapter ID in backup root manifest."
        }
        if ($seenChapterIds.ContainsKey($chapterId)) {
            throw "Backup root manifest contains a duplicate chapter ID: $chapterId"
        }
        $seenChapterIds[$chapterId] = $true

        $chapterPageCount = [int]$rootChapter.pageCount
        $chapterDownloadedPages = [int]$rootChapter.downloadedPages
        $chapterTotalBytes = [long]$rootChapter.totalBytes
        if ($chapterPageCount -lt 1 -or $chapterPageCount -gt 10000 -or
            $chapterDownloadedPages -lt 0 -or $chapterDownloadedPages -gt $chapterPageCount -or
            $chapterTotalBytes -lt 0) {
            throw "Invalid chapter counters in backup root manifest: $chapterId"
        }

        $manifestPath = "chapters/$chapterId/manifest.json"
        if (-not $entryByName.ContainsKey($manifestPath)) {
            throw "Backup is missing chapter manifest for $chapterId."
        }
        $null = $expectedEntryNames.Add($manifestPath)
        $manifestBytes = Read-ZipEntryBounded -Entry $entryByName[$manifestPath] -MaximumBytes 4MB
        $manifestText = [System.Text.Encoding]::UTF8.GetString($manifestBytes)
        $chapterManifest = $manifestText | ConvertFrom-Json

        if ($chapterManifest.version -ne 2 -or
            [string]$chapterManifest.chapterKey -cne $chapterId) {
            throw "Chapter manifest version or chapter ID is invalid: $chapterId"
        }
        if ([int]$chapterManifest.pageCount -ne $chapterPageCount) {
            throw "Chapter page count does not match the root manifest: $chapterId"
        }
        if ([string]::IsNullOrWhiteSpace([string]$chapterManifest.sourceId) -or
            [string]$chapterManifest.sourceScopeHash -cnotmatch '^[0-9a-f]{64}$' -or
            [string]$chapterManifest.workKey -cnotmatch '^[0-9a-f]{64}$' -or
            [string]::IsNullOrWhiteSpace([string]$chapterManifest.workTitle) -or
            [string]::IsNullOrWhiteSpace([string]$chapterManifest.chapterTitle)) {
            throw "Chapter catalog metadata is incomplete or malformed: $chapterId"
        }
        if ([string]$chapterManifest.workTitle -and
            ([string]$chapterManifest.workTitle).Length -gt 300) {
            throw "Chapter work title exceeds the supported length: $chapterId"
        }
        if ([string]$chapterManifest.chapterTitle -and
            ([string]$chapterManifest.chapterTitle).Length -gt 300) {
            throw "Chapter title exceeds the supported length: $chapterId"
        }
        $lastPageIndex = [int]$chapterManifest.lastPageIndex
        if ($lastPageIndex -lt 0 -or $lastPageIndex -ge $chapterPageCount) {
            throw "Chapter reading position is outside the chapter page range: $chapterId"
        }

        $pageUrlHashes = @($chapterManifest.pageUrlHashes)
        if ($pageUrlHashes.Count -ne $chapterPageCount -or
            @($pageUrlHashes | Where-Object { [string]$_ -cnotmatch '^[0-9a-f]{64}$' }).Count -gt 0) {
            throw "Chapter page URL hash index is invalid: $chapterId"
        }

        $pages = @($chapterManifest.pages)
        if ($pages.Count -ne $chapterDownloadedPages -or $pages.Count -gt $chapterPageCount) {
            throw "Downloaded page count does not match the root manifest: $chapterId"
        }
        $seenPageIndexes = @{}
        [long]$chapterVerifiedBytes = 0

        foreach ($page in $pages) {
            $pageIndex = [int]$page.index
            $pageKey = [string]$page.key
            $pageFileName = [string]$page.fileName
            $pageMime = [string]$page.mime
            $pageBytes = [long]$page.bytes
            $pageSha256 = [string]$page.sha256
            $pageUrlHash = [string]$page.urlHash

            if ($pageIndex -lt 0 -or $pageIndex -ge $chapterPageCount -or
                $seenPageIndexes.ContainsKey([string]$pageIndex)) {
                throw "Chapter contains an invalid or duplicate page index: $chapterId"
            }
            $seenPageIndexes[[string]$pageIndex] = $true
            if ($pageKey -cnotmatch '^comicv1-[0-9a-f]{64}$' -or
                $pageUrlHash -cnotmatch '^[0-9a-f]{64}$' -or
                $pageSha256 -cnotmatch '^[0-9a-f]{64}$' -or
                $pageUrlHash -cne [string]$pageUrlHashes[$pageIndex]) {
                throw "Chapter page key or digest metadata is invalid: $chapterId page $pageIndex"
            }
            if ($pageBytes -lt 1 -or $pageBytes -gt 16MB) {
                throw "Chapter page payload size is outside the supported range: $chapterId page $pageIndex"
            }

            $extension = if ($pageMime -ceq "image/jpeg") { "jpg" }
                elseif ($pageMime -ceq "image/png") { "png" }
                else { throw "Unsupported page MIME type: $pageMime" }
            $expectedFileName = "$pageKey-$pageUrlHash.$extension"
            if ($pageFileName -cne $expectedFileName) {
                throw "Chapter page filename does not match its manifest metadata: $chapterId page $pageIndex"
            }

            $payloadPath = "chapters/$chapterId/$pageFileName"
            if (-not $entryByName.ContainsKey($payloadPath)) {
                throw "Backup is missing a referenced page payload: $payloadPath"
            }
            $null = $expectedEntryNames.Add($payloadPath)
            $payload = Read-ZipEntryBounded -Entry $entryByName[$payloadPath] -MaximumBytes 16MB
            if ($payload.LongLength -ne $pageBytes) {
                throw "Page payload byte count does not match its manifest: $payloadPath"
            }
            if ((Get-ByteArraySha256 -Bytes $payload) -cne $pageSha256) {
                throw "Page payload SHA-256 mismatch: $payloadPath"
            }

            $validImageSignature = $false
            if ($pageMime -ceq "image/jpeg") {
                $validImageSignature = ($payload.Length -ge 3 -and
                    [int]$payload[0] -eq 255 -and [int]$payload[1] -eq 216 -and [int]$payload[2] -eq 255)
            } else {
                $validImageSignature = ($payload.Length -ge 8 -and
                    [int]$payload[0] -eq 137 -and [int]$payload[1] -eq 80 -and
                    [int]$payload[2] -eq 78 -and [int]$payload[3] -eq 71 -and
                    [int]$payload[4] -eq 13 -and [int]$payload[5] -eq 10 -and
                    [int]$payload[6] -eq 26 -and [int]$payload[7] -eq 10)
            }
            if (-not $validImageSignature) {
                throw "Page payload image signature does not match its MIME type: $payloadPath"
            }

            $chapterVerifiedBytes += $pageBytes
            $totalPayloadBytes += $pageBytes
            $verifiedPageCount++
            if ($totalPayloadBytes -gt 1GB) {
                throw "Backup page payloads exceed the application offline storage limit."
            }
        }

        if ($chapterVerifiedBytes -ne $chapterTotalBytes) {
            throw "Chapter payload byte total does not match the root manifest: $chapterId"
        }
    }

    if ($entryNames.Count -ne $expectedEntryNames.Count) {
        throw "Backup ZIP contains missing or unreferenced entries."
    }
    foreach ($name in $entryNames) {
        if (-not $expectedEntryNames.Contains($name)) {
            throw "Backup ZIP contains an unreferenced entry: $name"
        }
    }
    if ($rootDocument.chapters.Count -ne $seenChapterIds.Count) {
        throw "Backup root manifest chapter index is inconsistent."
    }
    $entryCount = $entryNames.Count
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
