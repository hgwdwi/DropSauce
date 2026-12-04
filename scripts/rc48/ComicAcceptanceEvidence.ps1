# Pure RC49 device-evidence policy. No ADB or filesystem mutations here.

function Get-RC49SingleApkPath {
    param([Parameter(Mandatory = $true)][object[]]$PackagePaths)
    $lines = @($PackagePaths | ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ -ne "" })
    if ($lines.Count -ne 1) {
        throw "Expected exactly one installed universal Preview base APK; split or unknown layouts are BLOCKED."
    }
    if ($lines[0] -cmatch '^package:(/data/app/[A-Za-z0-9._~+=/-]+/base\.apk)
        throw "Expected exactly one installed universal Preview base APK; split or unknown layouts are BLOCKED."
    }
    if ($path -match '(^|/)\.\.?(/|$)') { throw "Invalid installed APK path." }
    return $path
}

function Assert-RC49InstalledDigest {
    param(
        [Parameter(Mandatory = $true)][string]$Expected,
        [Parameter(Mandatory = $true)][string]$Actual
    )
    if ($Expected -notmatch '^[0-9a-fA-F]{64}$' -or $Actual -notmatch '^[0-9a-fA-F]{64}$' -or
        $Expected.ToLowerInvariant() -cne $Actual.ToLowerInvariant()) {
        throw "Installed APK SHA-256 does not match the candidate. Device provenance is BLOCKED."
    }
}

function Get-RC49AcceptanceGates {
    param(
        [Parameter(Mandatory = $true)][ValidateSet("PASS","FAIL","BLOCKED")][string]$Restore,
        [Parameter(Mandatory = $true)][ValidateSet("PASS","FAIL","BLOCKED")][string]$Offline,
        [Parameter(Mandatory = $true)][bool]$DataCleared,
        [Parameter(Mandatory = $true)][long]$VerifiedPages,
        [Parameter(Mandatory = $true)][bool]$InstalledVerified
    )
    $passed = ($Restore -eq "PASS" -and $Offline -eq "PASS" -and $VerifiedPages -gt 0 -and $InstalledVerified)
    return [pscustomobject]@{
        TestMode = $(if ($DataCleared) { "CLEARED_DATA" } else { "SAME_INSTALLATION" })
        SameInstallationPass = ($passed -and -not $DataCleared)
        ClearedDataRestorePass = ($passed -and $DataCleared)
        CrossDeviceRestorePass = $false
        ReleaseGatePass = $false
    }
}
) {
        $path = $Matches[1]
    } else {
        throw "Expected exactly one installed universal Preview base APK; split or unknown layouts are BLOCKED."
    }
    $path = $Matches[1]
    if ($path -match '(^|/)\.\.?(/|$)') { throw "Invalid installed APK path." }
    return $path
}

function Assert-RC49InstalledDigest {
    param(
        [Parameter(Mandatory = $true)][string]$Expected,
        [Parameter(Mandatory = $true)][string]$Actual
    )
    if ($Expected -notmatch '^[0-9a-fA-F]{64}$' -or $Actual -notmatch '^[0-9a-fA-F]{64}$' -or
        $Expected.ToLowerInvariant() -cne $Actual.ToLowerInvariant()) {
        throw "Installed APK SHA-256 does not match the candidate. Device provenance is BLOCKED."
    }
}

function Get-RC49AcceptanceGates {
    param(
        [Parameter(Mandatory = $true)][ValidateSet("PASS","FAIL","BLOCKED")][string]$Restore,
        [Parameter(Mandatory = $true)][ValidateSet("PASS","FAIL","BLOCKED")][string]$Offline,
        [Parameter(Mandatory = $true)][bool]$DataCleared,
        [Parameter(Mandatory = $true)][long]$VerifiedPages,
        [Parameter(Mandatory = $true)][bool]$InstalledVerified
    )
    $passed = ($Restore -eq "PASS" -and $Offline -eq "PASS" -and $VerifiedPages -gt 0 -and $InstalledVerified)
    return [pscustomobject]@{
        TestMode = $(if ($DataCleared) { "CLEARED_DATA" } else { "SAME_INSTALLATION" })
        SameInstallationPass = ($passed -and -not $DataCleared)
        ClearedDataRestorePass = ($passed -and $DataCleared)
        CrossDeviceRestorePass = $false
        ReleaseGatePass = $false
    }
}
