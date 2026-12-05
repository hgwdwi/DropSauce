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

function ConvertFrom-RC63HealthReportJson {
    param([Parameter(Mandatory = $true)][string]$Path)

    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "Health report JSON file was not found."
    }
    try {
        $document = Get-Content -LiteralPath $Path -Raw | ConvertFrom-Json -ErrorAction Stop
    } catch {
        throw "Health report JSON is invalid."
    }
    if ($null -eq $document -or [int]$document.schemaVersion -ne 1) {
        throw "Unsupported health report schema version."
    }
    if ($null -eq $document.sources) { throw "Health report sources are missing." }
    $sources = @($document.sources)
    if ($sources.Count -lt 1 -or $sources.Count -gt 5) {
        throw "Health report must contain between one and five sources."
    }
    if ([int]$document.sourceCount -ne $sources.Count) {
        throw "Health report sourceCount does not match the source list."
    }

    $expectedStages = @("search", "chapters", "pages", "image")
    $result = @()
    foreach ($source in $sources) {
        $sourceName = [string]$source.sourceName
        if ([string]::IsNullOrWhiteSpace($sourceName) -or $sourceName.Length -gt 128 -or
            $sourceName -match 'https?://') {
            throw "Health report contains an invalid source display name."
        }
        if ($null -eq $source.stages) { throw "Health report stages are missing." }
        $rawStages = @($source.stages)
        if ($rawStages.Count -lt 1 -or $rawStages.Count -gt 4) {
            throw "Each source must contain one to four observed stages."
        }

        $stageMap = @{}
        foreach ($stage in $rawStages) {
            $stageName = [string]$stage.name
            $status = ([string]$stage.status).ToUpperInvariant()
            if ($stageName -ceq "source") {
                if ($status -cne "FAIL") {
                    throw "A source-level stage is only valid for a disabled source."
                }
                if ($stageMap.ContainsKey("search")) {
                    throw "Health report contains conflicting source and search stages."
                }
                $sourceCount = 0
                if ($null -eq $stage.itemCount -or
                    -not [int]::TryParse([string]$stage.itemCount, [ref]$sourceCount) -or
                    $sourceCount -ne 0) {
                    throw "A failed source-level stage must have a zero item count."
                }
                $stageMap["search"] = [pscustomobject]@{
                    status = "FAIL"
                    itemCount = 0
                }
                continue
            }
            if ($stageName -cnotin $expectedStages) {
                throw "Health report contains an unknown stage."
            }
            if ($stageMap.ContainsKey($stageName)) {
                throw "Health report contains a duplicate stage."
            }
            if ($stageName -eq "image") {
                $allowedStatuses = @("PASS", "EMPTY", "FAIL", "RESOLVED_ONLY")
            } else {
                $allowedStatuses = @("PASS", "EMPTY", "FAIL")
            }
            if ($status -cnotin $allowedStatuses) {
                throw "Health report contains an invalid stage status."
            }
            $count = 0
            if ($null -eq $stage.itemCount -or
                -not [int]::TryParse([string]$stage.itemCount, [ref]$count) -or
                $count -lt 0 -or $count -gt 10000) {
                throw "Health report contains an invalid item count."
            }
            if ($status -eq "PASS" -and $stageName -ne "image" -and $count -lt 1) {
                throw "A passing search, chapter or page stage must contain at least one item."
            }
            if ($status -ne "PASS" -and $count -ne 0) {
                throw "A non-passing stage must have a zero item count."
            }
            $stageMap[$stageName] = [pscustomobject]@{
                status = $status
                itemCount = $count
            }
        }

        $orderedStages = [ordered]@{}
        $statuses = @()
        foreach ($stageName in $expectedStages) {
            if ($stageMap.ContainsKey($stageName)) {
                $value = $stageMap[$stageName]
            } else {
                $value = [pscustomobject]@{ status = "NOT_RUN"; itemCount = 0 }
            }
            $orderedStages[$stageName] = $value
            $statuses += $value.status
        }

        $computedOverall = Get-RC63HealthOverall -StageStatuses $statuses
        $reportedOverall = ([string]$source.overall).ToUpperInvariant()
        if ($reportedOverall -cnotin @("PASS", "PARTIAL", "FAIL") -or
            $reportedOverall -cne $computedOverall) {
            throw "Health report overall status does not match its stage outcomes."
        }
        $result += [pscustomobject]@{
            sourceName = $sourceName
            healthOverall = $computedOverall
            stages = $orderedStages
        }
    }
    return $result
}

function Test-RC63DeviceAcceptance {
    param([Parameter(Mandatory = $true)][AllowEmptyCollection()][object[]]$SourceReports)

    if ($SourceReports.Count -lt 1 -or $SourceReports.Count -gt 5) { return $false }
    foreach ($report in $SourceReports) {
        if ($report.healthOverall -notin @("PASS", "PARTIAL")) { return $false }
        if ($report.readerSmoke -ne "PASS") { return $false }
    }
    return $true
}
