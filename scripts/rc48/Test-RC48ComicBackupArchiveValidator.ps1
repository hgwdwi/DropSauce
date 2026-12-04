[CmdletBinding()]
param()

$ErrorActionPreference = "Stop"
. (Join-Path $PSScriptRoot "ComicBackupArchiveValidator.ps1")

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Get-FixtureSha256 {
    param([Parameter(Mandatory = $true)][byte[]]$Bytes)
    return Get-RC48ByteArraySha256 -Bytes $Bytes
}

function Add-FixtureZipBytes {
    param(
        [Parameter(Mandatory = $true)][object]$Archive,
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][byte[]]$Bytes
    )
    $entry = $Archive.CreateEntry($Name)
    $stream = $entry.Open()
    try {
        $stream.Write($Bytes, 0, $Bytes.Length)
    } finally {
        $stream.Dispose()
    }
}

function Add-FixtureZipText {
    param(
        [Parameter(Mandatory = $true)][object]$Archive,
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][string]$Text
    )
    $encoding = [System.Text.UTF8Encoding]::new($false)
    $bytes = $encoding.GetBytes($Text)
    Add-FixtureZipBytes -Archive $Archive -Name $Name -Bytes $bytes
}

function New-RC48FixtureArchive {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [byte[]]$ManifestPayload = [byte[]]@(0xff, 0xd8, 0xff, 0xd9),
        [byte[]]$StoredPayload = $null,
        [ValidateSet("image/jpeg","image/png","image/webp")][string]$Mime = "image/jpeg",
        [switch]$NoDownloadedPage,
        [switch]$OmitPagePayload,
        [switch]$OmitChapterManifest,
        [switch]$AddUnreferencedPage,
        [switch]$DuplicateRootManifest,
        [int]$RootVersion = 1
    )

    if ($null -eq $StoredPayload) {
        $StoredPayload = $ManifestPayload
    }

    $chapterId = "comic-offline-v1-" + ("a" * 64)
    $pageKey = "comicv1-" + ("b" * 64)
    $pageUrlHash = Get-FixtureSha256 -Bytes ([System.Text.Encoding]::UTF8.GetBytes("https://fixture.invalid/comic/1"))
    $pageSha256 = Get-FixtureSha256 -Bytes $ManifestPayload
    $extension = switch ($Mime) {
        "image/jpeg" { "jpg" }
        "image/png" { "png" }
        "image/webp" { "webp" }
    }
    $pageFileName = "$pageKey-$pageSha256.$extension"

    $pageRows = @()
    $downloadedPages = 0
    $pageBytes = 0
    if (-not $NoDownloadedPage) {
        $pageRows = @(
            [ordered]@{
                index = 0
                key = $pageKey
                fileName = $pageFileName
                mime = $Mime
                bytes = $ManifestPayload.Length
                sha256 = $pageSha256
                urlHash = $pageUrlHash
            }
        )
        $downloadedPages = 1
        $pageBytes = $ManifestPayload.Length
    }

    $sourceScopeHash = Get-FixtureSha256 -Bytes ([System.Text.Encoding]::UTF8.GetBytes("fixture-scope"))
    $workKey = Get-FixtureSha256 -Bytes ([System.Text.Encoding]::UTF8.GetBytes("fixture-work"))
    $chapterManifest = [ordered]@{
        version = 2
        chapterKey = $chapterId
        pageCount = 1
        pages = $pageRows
        sourceId = "fixture-source"
        sourceScopeHash = $sourceScopeHash
        workKey = $workKey
        workTitle = "Fixture Comic"
        chapterTitle = "Chapter 1"
        chapterOrdinal = 0
        pageUrlHashes = @($pageUrlHash)
        lastPageIndex = 0
    }

    $rootDocument = [ordered]@{
        version = $RootVersion
        chapters = @(
            [ordered]@{
                id = $chapterId
                pageCount = 1
                downloadedPages = $downloadedPages
                totalBytes = $pageBytes
            }
        )
    }

    $archive = [System.IO.Compression.ZipFile]::Open(
        $Path,
        [System.IO.Compression.ZipArchiveMode]::Create
    )
    try {
        $rootJson = ConvertTo-Json -InputObject $rootDocument -Depth 10 -Compress
        Add-FixtureZipText -Archive $archive -Name "backup.json" -Text $rootJson
        if ($DuplicateRootManifest) {
            Add-FixtureZipText -Archive $archive -Name "backup.json" -Text $rootJson
        }

        if (-not $OmitChapterManifest) {
            $chapterJson = ConvertTo-Json -InputObject $chapterManifest -Depth 10 -Compress
            Add-FixtureZipText -Archive $archive -Name "chapters/$chapterId/manifest.json" -Text $chapterJson
        }

        if (-not $NoDownloadedPage -and -not $OmitPagePayload) {
            Add-FixtureZipBytes -Archive $archive -Name "chapters/$chapterId/$pageFileName" -Bytes $StoredPayload
        }

        if ($AddUnreferencedPage) {
            $extraKey = "comicv1-" + ("c" * 64)
            $extraHash = "d" * 64
            $extraName = "$extraKey-$extraHash.jpg"
            Add-FixtureZipBytes -Archive $archive -Name "chapters/$chapterId/$extraName" -Bytes ([byte[]]@(0xff, 0xd8, 0xff, 0xd9))
        }
    } finally {
        $archive.Dispose()
    }

    return [pscustomobject]@{
        ChapterId = $chapterId
        PageFileName = $pageFileName
        ExpectedPayloadBytes = $pageBytes
    }
}

function Assert-RC48Rejected {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$ExpectedMessage
    )

    $caught = $false
    $actualMessage = ""
    try {
        $null = Test-RC48ComicBackupArchive -Path $Path
    } catch {
        $caught = $true
        $actualMessage = $_.Exception.Message
    }

    if (-not $caught) {
        throw "$Name failed: validator unexpectedly accepted the archive."
    }
    if ($actualMessage -notlike "*$ExpectedMessage*") {
        throw "$Name failed: expected '$ExpectedMessage', received '$actualMessage'."
    }
    Write-Host "$Name=PASS"
}

$tempRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("rc48-zip-fixtures-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $tempRoot -Force | Out-Null

try {
    $validPath = Join-Path $tempRoot "valid.zip"
    $validFixture = New-RC48FixtureArchive -Path $validPath
    $validResult = Test-RC48ComicBackupArchive -Path $validPath
    if ($validResult.EntryCount -ne 3 -or $validResult.ChapterCount -ne 1 -or
        $validResult.PageCount -ne 1 -or $validResult.PayloadBytes -ne 4) {
        throw "VALID_ARCHIVE failed: returned counters do not match the fixture."
    }
    Write-Host "VALID_ANDROID_FORMAT_ARCHIVE=PASS"

    $incompletePath = Join-Path $tempRoot "incomplete-chapter.zip"
    $null = New-RC48FixtureArchive -Path $incompletePath -NoDownloadedPage
    $incompleteResult = Test-RC48ComicBackupArchive -Path $incompletePath
    if ($incompleteResult.EntryCount -ne 2 -or $incompleteResult.PageCount -ne 0 -or
        $incompleteResult.PayloadBytes -ne 0) {
        throw "INCOMPLETE_CHAPTER failed: valid zero-downloaded-page chapter was not preserved."
    }
    Write-Host "INCOMPLETE_CHAPTER_WITH_ZERO_PAGES=PASS"

    $tamperedPath = Join-Path $tempRoot "tampered-page.zip"
    $tamperedBytes = [byte[]]@(0xff, 0xd8, 0xff, 0x00)
    $null = New-RC48FixtureArchive -Path $tamperedPath -StoredPayload $tamperedBytes
    Assert-RC48Rejected -Name "TAMPERED_PAGE_SHA256" -Path $tamperedPath -ExpectedMessage "Page payload SHA-256 mismatch"

    $missingPagePath = Join-Path $tempRoot "missing-page.zip"
    $null = New-RC48FixtureArchive -Path $missingPagePath -OmitPagePayload
    Assert-RC48Rejected -Name "MISSING_PAGE_PAYLOAD" -Path $missingPagePath -ExpectedMessage "missing a referenced page payload"

    $missingManifestPath = Join-Path $tempRoot "missing-chapter-manifest.zip"
    $null = New-RC48FixtureArchive -Path $missingManifestPath -OmitChapterManifest
    Assert-RC48Rejected -Name "MISSING_CHAPTER_MANIFEST" -Path $missingManifestPath -ExpectedMessage "missing chapter manifest"

    $duplicatePath = Join-Path $tempRoot "duplicate-root.zip"
    $null = New-RC48FixtureArchive -Path $duplicatePath -DuplicateRootManifest
    Assert-RC48Rejected -Name "DUPLICATE_ZIP_ENTRY" -Path $duplicatePath -ExpectedMessage "duplicate entry names"

    $extraPath = Join-Path $tempRoot "unreferenced-page.zip"
    $null = New-RC48FixtureArchive -Path $extraPath -AddUnreferencedPage
    Assert-RC48Rejected -Name "UNREFERENCED_PAGE_ENTRY" -Path $extraPath -ExpectedMessage "unreferenced entries"

    $signaturePath = Join-Path $tempRoot "invalid-image-signature.zip"
    $invalidImageBytes = [byte[]]@(0x01, 0x02, 0x03, 0x04)
    $null = New-RC48FixtureArchive -Path $signaturePath -ManifestPayload $invalidImageBytes
    Assert-RC48Rejected -Name "INVALID_IMAGE_SIGNATURE" -Path $signaturePath -ExpectedMessage "image signature does not match"

    $oversizedPath = Join-Path $tempRoot "oversized-page.zip"
    $oversizedBytes = New-Object byte[] (16MB + 1)
    $oversizedBytes[0] = 255
    $oversizedBytes[1] = 216
    $oversizedBytes[2] = 255
    $null = New-RC48FixtureArchive -Path $oversizedPath -ManifestPayload $oversizedBytes
    Assert-RC48Rejected -Name "OVERSIZED_PAGE_METADATA" -Path $oversizedPath -ExpectedMessage "page payload size is outside the supported range"

    $versionPath = Join-Path $tempRoot "unsupported-version.zip"
    $null = New-RC48FixtureArchive -Path $versionPath -RootVersion 99
    Assert-RC48Rejected -Name "UNSUPPORTED_BACKUP_VERSION" -Path $versionPath -ExpectedMessage "unsupported version"

    # Small structurally valid RIFF container, not a raster decode fixture.
    $webp = [byte[]]@(82,73,70,70,14,0,0,0,87,69,66,80,86,80,56,76,1,0,0,0,47,0)
    $webpPath = Join-Path $tempRoot "static-webp.zip"
    $null = New-RC48FixtureArchive -Path $webpPath -Mime "image/webp" -ManifestPayload $webp
    $result = Test-RC48ComicBackupArchive -Path $webpPath
    if ($result.PageCount -ne 1 -or $result.PayloadBytes -ne 22) { throw "Static WebP fixture failed" }
    Write-Host "STATIC_WEBP_ARCHIVE=PASS"

    $animated = [byte[]]($webp + @(65,78,73,77,0,0,0,0))
    $animated[4] = 22
    $animatedPath = Join-Path $tempRoot "animated-webp.zip"
    $null = New-RC48FixtureArchive -Path $animatedPath -Mime "image/webp" -ManifestPayload $animated
    Assert-RC48Rejected -Name "WEBP_ANIMATION_CHUNK" -Path $animatedPath -ExpectedMessage "image signature does not match"

    $truncated = [byte[]]($webp[0..20])
    $truncatedPath = Join-Path $tempRoot "truncated-webp.zip"
    $null = New-RC48FixtureArchive -Path $truncatedPath -Mime "image/webp" -ManifestPayload $truncated
    Assert-RC48Rejected -Name "WEBP_TRUNCATION" -Path $truncatedPath -ExpectedMessage "image signature does not match"

    $mismatchPath = Join-Path $tempRoot "webp-mime-mismatch.zip"
    $null = New-RC48FixtureArchive -Path $mismatchPath -Mime "image/webp"
    Assert-RC48Rejected -Name "WEBP_MIME_MISMATCH" -Path $mismatchPath -ExpectedMessage "image signature does not match"

    Write-Host "RC48_ZIP_FIXTURE_TESTS=PASS"
    Write-Host "FIXTURE_CASES=14"
} finally {
    if (Test-Path -LiteralPath $tempRoot) {
        Remove-Item -LiteralPath $tempRoot -Recurse -Force
    }
}
