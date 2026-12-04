# RC48 portable comic backup archive validator.
# Kept separate from the ADB acceptance flow so the ZIP parser can be fixture-tested
# on Windows PowerShell 5.1 and PowerShell 7 without a connected Android device.

function Read-RC48ZipEntryBounded {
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
    $memory = [System.IO.MemoryStream]::new()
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

function Get-RC48ByteArraySha256 {
    param([Parameter(Mandatory = $true)][byte[]]$Bytes)

    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        return ([BitConverter]::ToString($sha.ComputeHash($Bytes))).Replace("-", "").ToLowerInvariant()
    } finally {
        $sha.Dispose()
    }
}

# Static WebP RIFF validation mirrors the Android container rules without decoding pixels.
function Test-RC52StaticWebp {
    param([byte[]]$Bytes)
    if ($Bytes.Length -lt 21) { return $false }
    $ascii = [System.Text.Encoding]::ASCII
    if ($ascii.GetString($Bytes, 0, 4) -cne "RIFF" -or
        $ascii.GetString($Bytes, 8, 4) -cne "WEBP") { return $false }
    $first = $ascii.GetString($Bytes, 12, 4)
    if ($first -cnotin @("VP8 ", "VP8L", "VP8X")) { return $false }
    if ($first -ceq "VP8X" -and ($Bytes[20] -band 2) -ne 0) { return $false }
    if ([long][BitConverter]::ToUInt32($Bytes, 4) + 8 -ne $Bytes.LongLength) { return $false }
    [long]$offset = 12
    $images = 0
    while ($offset + 8 -le $Bytes.LongLength) {
        $tag = $ascii.GetString($Bytes, [int]$offset, 4)
        [long]$length = [BitConverter]::ToUInt32($Bytes, [int]($offset + 4))
        [long]$end = $offset + 8 + $length
        [long]$paddedEnd = $end + ($length -band 1)
        if ($end -gt $Bytes.LongLength -or $paddedEnd -gt $Bytes.LongLength) { return $false }
        if ($tag -cin @("ANIM", "ANMF")) { return $false }
        if ($tag -ceq "VP8X") {
            if ($length -ne 10 -or ($Bytes[[int]($offset + 8)] -band 2) -ne 0) { return $false }
        }
        if ($tag -cin @("VP8 ", "VP8L")) {
            $images++
            if ($length -eq 0 -or $images -gt 1) { return $false }
        }
        $offset = $paddedEnd
    }
    return ($offset -eq $Bytes.LongLength -and $images -eq 1)
}

function Test-RC48ComicBackupArchive {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)]
        [ValidateNotNullOrEmpty()]
        [string]$Path
    )

    $resolvedPath = (Resolve-Path -LiteralPath $Path -ErrorAction Stop).Path
    if (-not (Test-Path -LiteralPath $resolvedPath -PathType Leaf)) {
        throw "Backup archive path is not a file: $resolvedPath"
    }

    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem

    $archive = [System.IO.Compression.ZipFile]::OpenRead($resolvedPath)
    try {
        $entries = @($archive.Entries)
        if ($entries.Count -lt 2 -or $entries.Count -gt 100000) {
            throw "Backup ZIP entry count is outside the supported range."
        }

        $entryByName = @{}
        $entryNames = [System.Collections.Generic.List[string]]::new()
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
                $name -notmatch '^chapters/(comic-offline-v1-[0-9a-f]{64})/(manifest\.json|comicv1-[0-9a-f]{64}-[0-9a-f]{64}\.(jpg|png|webp))$') {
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

        $rootBytes = Read-RC48ZipEntryBounded -Entry $entryByName["backup.json"] -MaximumBytes 1MB
        $rootText = [System.Text.Encoding]::UTF8.GetString($rootBytes)
        $rootDocument = $rootText | ConvertFrom-Json
        if ($rootDocument.version -ne 1) {
            throw "Backup root manifest has an unsupported version."
        }

        $rootChapters = @($rootDocument.chapters)
        if ($rootChapters.Count -lt 1 -or $rootChapters.Count -gt 100) {
            throw "Backup root manifest chapter count is outside the supported range."
        }

        $expectedEntryNames = [System.Collections.Generic.HashSet[string]]::new()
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
            $manifestBytes = Read-RC48ZipEntryBounded -Entry $entryByName[$manifestPath] -MaximumBytes 4MB
            $manifestText = [System.Text.Encoding]::UTF8.GetString($manifestBytes)
            $chapterManifest = $manifestText | ConvertFrom-Json

            if ($chapterManifest.version -ne 2 -or
                [string]$chapterManifest.chapterKey -cne $chapterId) {
                throw "Chapter manifest version or chapter ID is invalid: $chapterId"
            }
            if ([int]$chapterManifest.pageCount -ne $chapterPageCount) {
                throw "Chapter page count does not match the root manifest: $chapterId"
            }

            $sourceId = [string]$chapterManifest.sourceId
            $sourceScopeHash = [string]$chapterManifest.sourceScopeHash
            $workKey = [string]$chapterManifest.workKey
            $workTitle = [string]$chapterManifest.workTitle
            $chapterTitle = [string]$chapterManifest.chapterTitle
            if ([string]::IsNullOrWhiteSpace($sourceId) -or $sourceId.Length -gt 128 -or
                $sourceScopeHash -cnotmatch '^[0-9a-f]{64}$' -or
                $workKey -cnotmatch '^[0-9a-f]{64}$' -or
                [string]::IsNullOrWhiteSpace($workTitle) -or
                [string]::IsNullOrWhiteSpace($chapterTitle)) {
                throw "Chapter catalog metadata is incomplete or malformed: $chapterId"
            }
            if ($workTitle.Length -gt 300 -or $chapterTitle.Length -gt 300) {
                throw "Chapter title exceeds the supported length: $chapterId"
            }
            if ([int]$chapterManifest.chapterOrdinal -lt 0 -or
                [int]$chapterManifest.lastPageIndex -lt 0) {
                throw "Chapter ordinal or reading position is invalid: $chapterId"
            }

            $pageUrlHashes = @($chapterManifest.pageUrlHashes)
            if ($pageUrlHashes.Count -ne $chapterPageCount -or
                @($pageUrlHashes | Where-Object { [string]$_ -cnotmatch '^[0-9a-f]{64}$' }).Count -gt 0) {
                throw "Chapter page URL hash index is invalid: $chapterId"
            }
            $distinctUrlHashes = [System.Collections.Generic.HashSet[string]]::new()
            foreach ($urlHash in $pageUrlHashes) {
                if (-not $distinctUrlHashes.Add([string]$urlHash)) {
                    throw "Chapter page URL hash index contains duplicates: $chapterId"
                }
            }

            $pages = @($chapterManifest.pages)
            if ($pages.Count -ne $chapterDownloadedPages -or $pages.Count -gt $chapterPageCount) {
                throw "Downloaded page count does not match the root manifest: $chapterId"
            }

            $seenPageIndexes = @{}
            [long]$chapterVerifiedBytes = $manifestBytes.LongLength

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
                    elseif ($pageMime -ceq "image/webp") { "webp" }
                    else { throw "Unsupported page MIME type: $pageMime" }

                # The Android store names payload files with the content SHA-256, not the URL hash.
                $expectedFileName = "$pageKey-$pageSha256.$extension"
                if ($pageFileName -cne $expectedFileName) {
                    throw "Chapter page filename does not match its content digest: $chapterId page $pageIndex"
                }

                $payloadPath = "chapters/$chapterId/$pageFileName"
                if (-not $entryByName.ContainsKey($payloadPath)) {
                    throw "Backup is missing a referenced page payload: $payloadPath"
                }
                $null = $expectedEntryNames.Add($payloadPath)
                $payload = Read-RC48ZipEntryBounded -Entry $entryByName[$payloadPath] -MaximumBytes 16MB
                if ($payload.LongLength -ne $pageBytes) {
                    throw "Page payload byte count does not match its manifest: $payloadPath"
                }
                if ((Get-RC48ByteArraySha256 -Bytes $payload) -cne $pageSha256) {
                    throw "Page payload SHA-256 mismatch: $payloadPath"
                }

                $validImageSignature = $false
                if ($pageMime -ceq "image/jpeg") {
                    $validImageSignature = ($payload.Length -ge 3 -and
                        [int]$payload[0] -eq 255 -and [int]$payload[1] -eq 216 -and [int]$payload[2] -eq 255)
                } elseif ($pageMime -ceq "image/webp") {
                    $validImageSignature = Test-RC52StaticWebp -Bytes $payload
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
                if ($chapterVerifiedBytes -gt 512MB) {
                    throw "Backup chapter exceeds the application offline chapter limit: $chapterId"
                }
                if ($totalPayloadBytes -gt 1GB) {
                    throw "Backup page payloads exceed the application offline storage limit."
                }
            }

            if (($chapterVerifiedBytes - $manifestBytes.LongLength) -ne $chapterTotalBytes) {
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
        if ($rootChapters.Count -ne $seenChapterIds.Count) {
            throw "Backup root manifest chapter index is inconsistent."
        }

        return [pscustomobject]@{
            Path = $resolvedPath
            Bytes = (Get-Item -LiteralPath $resolvedPath).Length
            EntryCount = $entryNames.Count
            ChapterCount = $rootChapters.Count
            PageCount = $verifiedPageCount
            PayloadBytes = $totalPayloadBytes
        }
    } finally {
        $archive.Dispose()
    }
}
