$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "ComicAcceptanceEvidence.ps1")

function Assert-Equal($Expected, $Actual, [string]$Label) {
    if ($Expected -cne $Actual) { throw "$Label failed: expected $Expected, got $Actual" }
}
function Assert-Rejected([scriptblock]$Action, [string]$Label) {
    $rejected = $false
    try { $null = & $Action } catch { $rejected = $true }
    if (-not $rejected) { throw "$Label must be rejected" }
}
$base = "/data/app/~~abcd==/io.github.hgwdwi.tsubakireader.preview-efgh==/base.apk"
Assert-Equal $base (Get-RC49SingleApkPath -PackagePaths @("package:$base")) "single APK"
Assert-Rejected { Get-RC49SingleApkPath -PackagePaths @("package:$base", "package:/data/app/x/split_config.arm64.apk") } "split APK"
Assert-Rejected { Get-RC49SingleApkPath -PackagePaths @("package:/data/app/../base.apk") } "path traversal"
Assert-Rejected { Get-RC49SingleApkPath -PackagePaths @("package:/sdcard/base.apk") } "unexpected path"
Assert-Rejected { Get-RC49SingleApkPath -PackagePaths @("not installed") } "missing package"
$good = "a" * 64
$bad = "b" * 64
Assert-RC49InstalledDigest -Expected $good -Actual $good.ToUpperInvariant()
Assert-Rejected { Assert-RC49InstalledDigest -Expected $good -Actual $bad } "old installed APK"
Assert-Rejected { Assert-RC49InstalledDigest -Expected $good -Actual "a" } "invalid digest"
$same = Get-RC49AcceptanceGates -Restore PASS -Offline PASS -DataCleared $false -VerifiedPages 2 -InstalledVerified $true
Assert-Equal $true $same.SameInstallationPass "same installation"
Assert-Equal $false $same.ClearedDataRestorePass "not cleared"
Assert-Equal $false $same.CrossDeviceRestorePass "not cross device"
Assert-Equal $false $same.ReleaseGatePass "not full release"
$fresh = Get-RC49AcceptanceGates -Restore PASS -Offline PASS -DataCleared $true -VerifiedPages 2 -InstalledVerified $true
Assert-Equal $false $fresh.SameInstallationPass "not same-install test"
Assert-Equal $true $fresh.ClearedDataRestorePass "cleared-data restore"
Assert-Equal $false $fresh.CrossDeviceRestorePass "not cross device"
Assert-Equal $false $fresh.ReleaseGatePass "not full release"
foreach ($case in @(
    @{ Restore = "FAIL"; Offline = "PASS"; Pages = 2; Verified = $true },
    @{ Restore = "PASS"; Offline = "BLOCKED"; Pages = 2; Verified = $true },
    @{ Restore = "PASS"; Offline = "PASS"; Pages = 0; Verified = $true },
    @{ Restore = "PASS"; Offline = "PASS"; Pages = 2; Verified = $false }
)) {
    foreach ($cleared in @($false, $true)) {
        $gate = Get-RC49AcceptanceGates -Restore $case.Restore -Offline $case.Offline -DataCleared $cleared -VerifiedPages $case.Pages -InstalledVerified $case.Verified
        Assert-Equal $false $gate.SameInstallationPass "failed same gate"
        Assert-Equal $false $gate.ClearedDataRestorePass "failed cleared gate"
        Assert-Equal $false $gate.ReleaseGatePass "failed release gate"
    }
}
Write-Host "RC49_EVIDENCE_REGRESSION=PASS"
