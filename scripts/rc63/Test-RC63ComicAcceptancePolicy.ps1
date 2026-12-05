$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "ComicSourceAcceptancePolicy.ps1")

function Assert-Equal {
    param([string]$Name, [object]$Expected, [object]$Actual)
    if ($Expected -cne $Actual) {
        throw "$Name expected '$Expected' but got '$Actual'."
    }
    Write-Host "PASS $Name"
}

$cases = @(
    @{ Name = "all stages pass"; Stages = @("PASS","PASS","PASS","PASS"); Expected = "PASS" },
    @{ Name = "shared downloader is partial"; Stages = @("PASS","PASS","PASS","RESOLVED_ONLY"); Expected = "PARTIAL" },
    @{ Name = "later empty stage is partial"; Stages = @("PASS","EMPTY","NOT_RUN","NOT_RUN"); Expected = "PARTIAL" },
    @{ Name = "empty search is failure"; Stages = @("EMPTY","NOT_RUN","NOT_RUN","NOT_RUN"); Expected = "FAIL" },
    @{ Name = "image failure is failure"; Stages = @("PASS","PASS","PASS","FAIL"); Expected = "FAIL" },
    @{ Name = "unobserved stage is blocked"; Stages = @("PASS","PASS","NOT_RUN","NOT_RUN"); Expected = "BLOCKED" },
    @{ Name = "operator block is retained"; Stages = @("BLOCKED","NOT_RUN","NOT_RUN","NOT_RUN"); Expected = "BLOCKED" }
)
foreach ($case in $cases) {
    Assert-Equal -Name $case.Name -Expected $case.Expected -Actual (Get-RC63HealthOverall -StageStatuses $case.Stages)
}

Assert-RC63StageCount -Status "PASS" -Count 1
Assert-RC63StageCount -Status "EMPTY" -Count 0
Assert-RC63StageCount -Status "NOT_RUN" -Count 0
if (-not (Test-RC63DeviceAcceptance -SourceReports @(
    [pscustomobject]@{ healthOverall = "PASS"; readerSmoke = "PASS" },
    [pscustomobject]@{ healthOverall = "PARTIAL"; readerSmoke = "PASS" }
) -WebtoonSmoke "PASS")) { throw "Verified source health, reader smoke, and Webtoon continuity should pass device acceptance." }
if (Test-RC63DeviceAcceptance -SourceReports @(
    [pscustomobject]@{ healthOverall = "PASS"; readerSmoke = "BLOCKED" }
) -WebtoonSmoke "PASS") { throw "A blocked reader smoke test must not pass device acceptance." }
if (Test-RC63DeviceAcceptance -SourceReports @(
    [pscustomobject]@{ healthOverall = "FAIL"; readerSmoke = "PASS" }
) -WebtoonSmoke "PASS") { throw "A failed source health report must not pass device acceptance." }
if (Test-RC63DeviceAcceptance -SourceReports @(
    [pscustomobject]@{ healthOverall = "PASS"; readerSmoke = "PASS" }
) -WebtoonSmoke "BLOCKED") { throw "Blocked Webtoon continuity must not pass device acceptance." }
if (Test-RC63DeviceAcceptance -SourceReports @(
    [pscustomobject]@{ healthOverall = "PASS"; readerSmoke = "PASS" }
) -WebtoonSmoke "FAIL") { throw "Failed Webtoon continuity must not pass device acceptance." }
if (Test-RC63DeviceAcceptance -SourceReports @() -WebtoonSmoke "PASS") {
    throw "An empty source report set must not pass device acceptance."
}
Write-Host "RC63_POLICY_TESTS=PASS"
