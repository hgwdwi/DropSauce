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
))) { throw "A verified partial-health source with a successful reader smoke test should be accepted." }
if (Test-RC63DeviceAcceptance -SourceReports @(
    [pscustomobject]@{ healthOverall = "PASS"; readerSmoke = "BLOCKED" }
)) { throw "A blocked reader smoke test must not pass device acceptance." }
if (Test-RC63DeviceAcceptance -SourceReports @(
    [pscustomobject]@{ healthOverall = "FAIL"; readerSmoke = "PASS" }
)) { throw "A failed source health report must not pass device acceptance." }
if (Test-RC63DeviceAcceptance -SourceReports @()) {
    throw "An empty source report set must not pass device acceptance."
}

function Test-RC63ImportFails {
    param([string]$Path)
    try {
        $null = ConvertFrom-RC63HealthReportJson -Path $Path
        return $false
    } catch {
        return $true
    }
}

$fixtureDirectory = Join-Path ([System.IO.Path]::GetTempPath()) ("rc63-health-report-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $fixtureDirectory -Force | Out-Null
try {
    $fixturePath = Join-Path $fixtureDirectory "health-report.json"
    $fixture = [ordered]@{
        schemaVersion = 1
        sourceCount = 1
        sources = @(
            [ordered]@{
                sourceName = "Fixture source"
                overall = "PARTIAL"
                stages = @(
                    @{ name = "search"; status = "PASS"; itemCount = 2 },
                    @{ name = "chapters"; status = "PASS"; itemCount = 3 },
                    @{ name = "pages"; status = "PASS"; itemCount = 4 },
                    @{ name = "image"; status = "RESOLVED_ONLY"; itemCount = 0 }
                )
            }
        )
    }
    $fixture | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $fixturePath -Encoding UTF8
    $imported = @(ConvertFrom-RC63HealthReportJson -Path $fixturePath)
    Assert-Equal -Name "JSON import source count" -Expected 1 -Actual $imported.Count
    Assert-Equal -Name "JSON import overall" -Expected "PARTIAL" -Actual $imported[0].healthOverall
    Assert-Equal -Name "JSON import image status" -Expected "RESOLVED_ONLY" -Actual $imported[0].stages.image.status

    $fixture.sources[0].overall = "FAIL"
    $fixture.sources[0].stages = @(
        @{ name = "source"; status = "FAIL"; itemCount = 0 }
    )
    $fixture | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $fixturePath -Encoding UTF8
    $imported = @(ConvertFrom-RC63HealthReportJson -Path $fixturePath)
    Assert-Equal -Name "JSON import disabled source status" -Expected "FAIL" -Actual $imported[0].stages.search.status
    Assert-Equal -Name "JSON import disabled source overall" -Expected "FAIL" -Actual $imported[0].healthOverall

    $fixture.sources[0].overall = "FAIL"
    $fixture.sources[0].stages = @(
        @{ name = "search"; status = "PASS"; itemCount = 2 },
        @{ name = "chapters"; status = "FAIL"; itemCount = 0 }
    )
    $fixture | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $fixturePath -Encoding UTF8
    $imported = @(ConvertFrom-RC63HealthReportJson -Path $fixturePath)
    Assert-Equal -Name "JSON import unrun stage default" -Expected "NOT_RUN" -Actual $imported[0].stages.pages.status

    $fixture.sources[0].overall = "PASS"
    $fixture | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $fixturePath -Encoding UTF8
    if (-not (Test-RC63ImportFails -Path $fixturePath)) {
        throw "Mismatched overall status must be rejected."
    }

    $fixture.sources[0].overall = "FAIL"
    $fixture.sources[0].stages += @{ name = "search"; status = "PASS"; itemCount = 1 }
    $fixture | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $fixturePath -Encoding UTF8
    if (-not (Test-RC63ImportFails -Path $fixturePath)) {
        throw "Duplicate stages must be rejected."
    }
} finally {
    Remove-Item -LiteralPath $fixtureDirectory -Recurse -Force -ErrorAction SilentlyContinue
}

Write-Host "RC63_POLICY_TESTS=PASS"
