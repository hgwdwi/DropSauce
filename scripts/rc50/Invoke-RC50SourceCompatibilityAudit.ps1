[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$SourceJson,
    [string]$OutputDirectory = "",
    [ValidatePattern('^[0-9a-fA-F]{40}$')][string]$ExpectedCommit
)
$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
$source = (Resolve-Path -LiteralPath $SourceJson).Path
if (-not (Test-Path -LiteralPath $source -PathType Leaf)) { throw "Input must be a JSON file." }
$bytes = (Get-Item -LiteralPath $source).Length
if ($bytes -le 0 -or $bytes -gt 4MB) { throw "Source file exceeds audit size limits." }
$sha = (Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash.ToLowerInvariant()
if ([string]::IsNullOrWhiteSpace($OutputDirectory)) {
    $OutputDirectory = Join-Path $env:USERPROFILE ("Downloads\DropSauce-RC50-Audit-" + [guid]::NewGuid().ToString("N"))
}
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$out = Join-Path (Resolve-Path -LiteralPath $OutputDirectory).Path "RC50-production-preflight.json"
if (Test-Path -LiteralPath $out) { throw "Output already exists; choose a new directory." }

$oldInput = [Environment]::GetEnvironmentVariable("DROPSAUCE_SOURCE_AUDIT_INPUT", "Process")
$oldOutput = [Environment]::GetEnvironmentVariable("DROPSAUCE_SOURCE_AUDIT_OUTPUT", "Process")
Push-Location $repoRoot
try {
    $commit = ((& git rev-parse HEAD) -join "").Trim()
    if ($LASTEXITCODE -ne 0 -or $commit -notmatch '^[0-9a-f]{40}$') { throw "Cannot resolve repository commit." }
    if ($ExpectedCommit -and $commit -ne $ExpectedCommit) { throw "Unexpected repository commit." }
    $dirty = @(& git status --porcelain --untracked-files=no)
    if ($LASTEXITCODE -ne 0 -or $dirty.Count -ne 0) { throw "Tracked checkout must be clean." }
    $env:DROPSAUCE_SOURCE_AUDIT_INPUT = $source
    $env:DROPSAUCE_SOURCE_AUDIT_OUTPUT = $out

    # No website access, rule execution, or source-registry mutation is performed by this test.
    # Gradle itself may download build dependencies when its local cache is incomplete.
    & ".\gradlew.bat" ":app:testGithubDebugUnitTest" "--tests" "org.koitharu.kotatsu.legado.LocalSourceCompatibilityAuditTest" "--no-daemon" "--rerun-tasks" "--console=plain"
    if ($LASTEXITCODE -ne 0) { throw "Production preflight audit failed." }
    if (-not (Test-Path -LiteralPath $out -PathType Leaf)) { throw "Audit report was not created." }
    $r = Get-Content -LiteralPath $out -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($r.schemaVersion -ne 2 -or $r.auditKind -cne "PRODUCTION_PREFLIGHT_STATIC_ONLY" -or
        $r.productionParserExecuted -ne $true -or $r.inputSha256 -cne $sha -or
        $r.inputBytes -ne $bytes -or $r.networkRequests -ne 0 -or $r.liveReadingVerified -ne $false -or
        ($r.staticCompatible + $r.blocked) -ne $r.total) {
        throw "Audit report provenance or counts did not match."
    }
    $after = (Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($after -cne $sha) { throw "Input changed during audit." }
    [ordered]@{
        commit = $commit
        inputSha256 = $sha
        auditReportSha256 = (Get-FileHash -LiteralPath $out -Algorithm SHA256).Hash.ToLowerInvariant()
        total = $r.total
        staticCompatible = $r.staticCompatible
        blocked = $r.blocked
        enabledStaticCompatible = $r.enabledStaticCompatible
        liveReadingVerified = $false
    } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $OutputDirectory "RC50-audit-provenance.json") -Encoding UTF8
    Write-Host "PRODUCTION_PREFLIGHT=PASS"
    Write-Host "TOTAL=$($r.total)"
    Write-Host "STATIC_COMPATIBLE=$($r.staticCompatible)"
    Write-Host "BLOCKED=$($r.blocked)"
    Write-Host "ENABLED_STATIC_COMPATIBLE=$($r.enabledStaticCompatible)"
    Write-Host "LIVE_READING_VERIFIED=FALSE"
    Write-Host "REPORT=$out"
} finally {
    [Environment]::SetEnvironmentVariable("DROPSAUCE_SOURCE_AUDIT_INPUT", $oldInput, "Process")
    [Environment]::SetEnvironmentVariable("DROPSAUCE_SOURCE_AUDIT_OUTPUT", $oldOutput, "Process")
    Pop-Location
}
