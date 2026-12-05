Set-StrictMode -Version Latest

function Get-RC63HealthOverall {
    param([Parameter(Mandatory = $true)][string[]]$StageStatuses)

    if ($StageStatuses.Count -ne 4) {
        throw "Exactly four ordered stages are required: search, chapters, pages, image."
    }
    $allowed = @("PASS", "EMPTY", "FAIL", "RESOLVED_ONLY", "BLOCKED", "NOT_RUN")
    foreach ($status in $StageStatuses) {
        if ($status -cnotin $allowed) { throw "Invalid stage status: $status" }
    }

    if ($StageStatuses -contains "FAIL") { return "FAIL" }
    if ($StageStatuses -contains "BLOCKED") { return "BLOCKED" }
    if ($StageStatuses[0] -eq "EMPTY") { return "FAIL" }
    if ($StageStatuses -contains "EMPTY" -or $StageStatuses -contains "RESOLVED_ONLY") {
        return "PARTIAL"
    }
    if ($StageStatuses -contains "NOT_RUN") { return "BLOCKED" }
    return "PASS"
}

function Assert-RC63StageCount {
    param(
        [Parameter(Mandatory = $true)][string]$Status,
        [Parameter(Mandatory = $true)][int]$Count
    )
    if ($Count -lt 0 -or $Count -gt 10000) { throw "Stage count is outside the accepted range." }
    if ($Status -eq "PASS" -and $Count -lt 1) {
        throw "A passing search, chapter or page stage must report at least one item."
    }
    if (($Status -eq "EMPTY" -or $Status -eq "NOT_RUN" -or $Status -eq "BLOCKED") -and $Count -ne 0) {
        throw "An empty, blocked or unrun stage must have a zero item count."
    }
}

function Test-RC63DeviceAcceptance {
    param(
        [Parameter(Mandatory = $true)][AllowEmptyCollection()][object[]]$SourceReports,
        [Parameter(Mandatory = $true)][ValidateSet("PASS", "FAIL", "BLOCKED")][string]$WebtoonSmoke
    )

    if ($WebtoonSmoke -ne "PASS") { return $false }
    if ($SourceReports.Count -lt 1 -or $SourceReports.Count -gt 5) { return $false }
    foreach ($report in $SourceReports) {
        if ($report.healthOverall -notin @("PASS", "PARTIAL")) { return $false }
        if ($report.readerSmoke -ne "PASS") { return $false }
    }
    return $true
}
