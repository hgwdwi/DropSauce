[CmdletBinding()]
param(
    [string]$PackageName = "io.github.hgwdwi.tsubakireader.preview",
    [string]$Serial = "",
    [string]$OutputDirectory = "",
    [switch]$TestReboot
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

$script:Adb = Resolve-Adb
$deviceList = & $script:Adb devices -l 2>&1
if ($LASTEXITCODE -ne 0) { throw "adb devices failed: $deviceList" }

$onlineDevices = @(
    $deviceList | ForEach-Object { "$_" } |
        Where-Object { $_ -match '^\S+\s+device(?:\s|$)' }
)

if ([string]::IsNullOrWhiteSpace($Serial)) {
    if ($onlineDevices.Count -ne 1) {
        throw "Expected exactly one online ADB device, found $($onlineDevices.Count). Re-run with -Serial <device-id>."
    }
    $Serial = ($onlineDevices[0] -split '\s+')[0]
} elseif (-not ($onlineDevices | Where-Object { $_ -match ('^' + [regex]::Escape($Serial) + '\s+device(?:\s|$)') })) {
    throw "Requested device '$Serial' is not online. Run adb devices -l and check USB debugging authorization."
}
$script:Serial = $Serial

if ([string]::IsNullOrWhiteSpace($OutputDirectory)) {
    $stamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $OutputDirectory = Join-Path (Get-Location).Path "RC43Q-device-evidence-$stamp"
}
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null

function Invoke-DeviceAdb {
    param([Parameter(Mandatory = $true)][string[]]$Arguments, [switch]$AllowFailure)
    $allArguments = @("-s", $script:Serial) + $Arguments
    $output = & $script:Adb @allArguments 2>&1
    $exitCode = $LASTEXITCODE
    if ($exitCode -ne 0 -and -not $AllowFailure) {
        throw "adb command failed ($exitCode): adb $($allArguments -join ' ') - $($output -join [Environment]::NewLine)"
    }
    return $output
}

function Save-DeviceCapture {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][string[]]$Arguments,
        [switch]$AllowFailure
    )
    $output = Invoke-DeviceAdb -Arguments $Arguments -AllowFailure:$AllowFailure
    $path = Join-Path $OutputDirectory $Name
    $output | Out-File -FilePath $path -Encoding utf8
    Write-Host ("CAPTURED " + $path)
}

function Save-DeviceIdentity {
    $identity = [ordered]@{
        capturedAtLocal = (Get-Date).ToString("o")
        serial = $script:Serial
        packageName = $PackageName
        model = ((Invoke-DeviceAdb @("shell", "getprop", "ro.product.model")) -join "").Trim()
        manufacturer = ((Invoke-DeviceAdb @("shell", "getprop", "ro.product.manufacturer")) -join "").Trim()
        androidRelease = ((Invoke-DeviceAdb @("shell", "getprop", "ro.build.version.release")) -join "").Trim()
        sdk = ((Invoke-DeviceAdb @("shell", "getprop", "ro.build.version.sdk")) -join "").Trim()
        fingerprint = ((Invoke-DeviceAdb @("shell", "getprop", "ro.build.fingerprint")) -join "").Trim()
    }
    $identity | ConvertTo-Json -Depth 4 | Out-File -FilePath (Join-Path $OutputDirectory "device-identity.json") -Encoding utf8
}

function Start-AppAndCapture {
    param([string]$Phase)
    Write-Host "Launching $PackageName ($Phase)..."
    Invoke-DeviceAdb @("monkey", "-p", $PackageName, "1") | Out-Null
    Start-Sleep -Seconds 25
    Save-DeviceCapture -Name "$Phase-pid.txt" -Arguments @("shell", "pidof", $PackageName) -AllowFailure
    Save-DeviceCapture -Name "$Phase-jobscheduler.txt" -Arguments @("shell", "dumpsys", "jobscheduler") -AllowFailure
    Save-DeviceCapture -Name "$Phase-activity-services.txt" -Arguments @("shell", "dumpsys", "activity", "services", $PackageName) -AllowFailure
    Save-DeviceCapture -Name "$Phase-notifications.txt" -Arguments @("shell", "dumpsys", "notification") -AllowFailure
    Save-DeviceCapture -Name "$Phase-logcat.txt" -Arguments @("logcat", "-d", "-v", "time", "-s", "ComicDownloadRecovery:*", "WM-WorkerWrapper:*", "WM-SystemJobScheduler:*", "WM-Processor:*", "WM-WorkManagerImpl:*") -AllowFailure
}

$packagePath = Invoke-DeviceAdb @("shell", "pm", "path", $PackageName) -AllowFailure
if (-not (($packagePath -join [Environment]::NewLine) -match '^package:')) {
    throw "Package '$PackageName' is not installed on device '$Serial'. Install the exact RC43 Preview APK first."
}

Write-Host "===== RC43-Q PHYSICAL DEVICE LIFECYCLE ACCEPTANCE ====="
Write-Host "ADB=$script:Adb"
Write-Host "SERIAL=$Serial"
Write-Host "PACKAGE=$PackageName"
Write-Host "OUTPUT=$OutputDirectory"

Save-DeviceIdentity
Save-DeviceCapture -Name "package-dump.txt" -Arguments @("shell", "dumpsys", "package", $PackageName) -AllowFailure
Save-DeviceCapture -Name "deviceidle-before.txt" -Arguments @("shell", "dumpsys", "deviceidle") -AllowFailure
Save-DeviceCapture -Name "jobscheduler-before.txt" -Arguments @("shell", "dumpsys", "jobscheduler") -AllowFailure

Write-Host ""
Write-Host "On the phone, open the app and start a comic offline batch download."
Write-Host "Wait until its foreground notification is visible and the job is actively progressing."
$confirmation = Read-Host "When the download is active, type ACTIVE and press Enter"
if ($confirmation -cne "ACTIVE") { throw "Acceptance stopped: user did not confirm an active download." }

Invoke-DeviceAdb @("logcat", "-c") | Out-Null
Save-DeviceCapture -Name "before-force-stop-jobscheduler.txt" -Arguments @("shell", "dumpsys", "jobscheduler") -AllowFailure
Save-DeviceCapture -Name "before-force-stop-notifications.txt" -Arguments @("shell", "dumpsys", "notification") -AllowFailure

Write-Host "Force-stopping the app process (this does not clear app data)..."
Invoke-DeviceAdb @("shell", "am", "force-stop", $PackageName) | Out-Null
Start-Sleep -Seconds 3
Start-AppAndCapture -Phase "after-force-stop-relaunch"

Write-Host ""
Write-Host "Inspect the phone now:"
Write-Host "  1. The queued comic job should still be present."
Write-Host "  2. The job should resume or be re-enqueued when network/storage constraints are met."
Write-Host "  3. Progress must not move backwards or create a duplicate batch."
Write-Host "  4. The notification cancel action should stop the same job."
$forceStopResult = Read-Host "Force-stop recovery result (PASS / FAIL / BLOCKED)"
if ($forceStopResult -notin @("PASS", "FAIL", "BLOCKED")) { throw "Enter PASS, FAIL or BLOCKED." }

$rebootResult = "NOT_RUN"
if ($TestReboot) {
    Write-Host ""
    Write-Host "Start a second comic batch on the phone and wait until its foreground notification is visible."
    $confirmation = Read-Host "When the second download is active, type REBOOT and press Enter"
    if ($confirmation -cne "REBOOT") { throw "Reboot test stopped: user did not confirm an active download." }

    Invoke-DeviceAdb @("logcat", "-c") | Out-Null
    Save-DeviceCapture -Name "before-reboot-jobscheduler.txt" -Arguments @("shell", "dumpsys", "jobscheduler") -AllowFailure
    Write-Warning "The next command reboots the selected phone. Keep it connected to USB."
    $confirmation = Read-Host "Type REBOOT-DEVICE to reboot this phone"
    if ($confirmation -cne "REBOOT-DEVICE") { throw "Device reboot not confirmed." }

    Invoke-DeviceAdb @("reboot") | Out-Null
    Start-Sleep -Seconds 5
    & $script:Adb -s $Serial wait-for-device
    if ($LASTEXITCODE -ne 0) { throw "adb wait-for-device failed after reboot." }

    $booted = $false
    for ($i = 0; $i -lt 90; $i++) {
        $bootState = ((Invoke-DeviceAdb @("shell", "getprop", "sys.boot_completed") -AllowFailure) -join "").Trim()
        if ($bootState -eq "1") { $booted = $true; break }
        Start-Sleep -Seconds 2
    }
    if (-not $booted) { throw "Device did not report sys.boot_completed=1 within 180 seconds." }

    Write-Host "Unlock the phone manually. Then press Enter here."
    [void](Read-Host)
    Start-AppAndCapture -Phase "after-reboot-relaunch"
    Write-Host "Check that the second job resumes without duplicate work and that its notification is restored."
    $rebootResult = Read-Host "Reboot recovery result (PASS / FAIL / BLOCKED)"
    if ($rebootResult -notin @("PASS", "FAIL", "BLOCKED")) { throw "Enter PASS, FAIL or BLOCKED." }
}

$summary = [ordered]@{
    completedAtLocal = (Get-Date).ToString("o")
    serial = $Serial
    packageName = $PackageName
    forceStopRecovery = $forceStopResult
    rebootRecovery = $rebootResult
    evidenceDirectory = (Resolve-Path $OutputDirectory).Path
    note = "Evidence captures are diagnostic only. PASS requires manual confirmation in the app UI; this script does not inspect private WorkManager or job-store databases."
}
$summary | ConvertTo-Json -Depth 4 | Out-File -FilePath (Join-Path $OutputDirectory "acceptance-summary.json") -Encoding utf8

Write-Host ""
Write-Host "===== RC43-Q EVIDENCE COLLECTION COMPLETE ====="
Write-Host "SUMMARY=$(Join-Path $OutputDirectory 'acceptance-summary.json')"
Write-Host "Do not mark the release gate PASS unless the app UI and downloaded chapter integrity were also checked."
