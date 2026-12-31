param()
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$targetRoot = Join-Path $projectRoot 'target'
New-Item -ItemType Directory -Path $targetRoot -Force | Out-Null
$files = @()
foreach ($directory in @('src','docs','scripts','database','.mvn')) {
    $files += Get-ChildItem -LiteralPath (Join-Path $projectRoot $directory) -Recurse -File -Force
}
foreach ($name in @('pom.xml','mvnw','mvnw.cmd','README.md','.env.example','.editorconfig','.gitattributes','.gitignore')) {
    $files += Get-Item -LiteralPath (Join-Path $projectRoot $name) -Force
}
$hashes = [ordered]@{}
foreach ($file in ($files | Sort-Object FullName)) {
    $relative = $file.FullName.Substring($projectRoot.Length + 1).Replace('\','/')
    $hashes[$relative] = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash
}
$manifest = [ordered]@{ contractVersion = 'A7-A8-v1'; baselineContractVersion = 'A1-A3-v1'; createdAt = [DateTimeOffset]::Now.ToString('o'); files = $hashes }
$archivePath = Join-Path $targetRoot 'campus-market-starter.zip'
$temporaryArchive = Join-Path $targetRoot ('source-'+[guid]::NewGuid().ToString('N')+'.tmp')
$stream = [System.IO.File]::Open($temporaryArchive, [System.IO.FileMode]::CreateNew)
try {
    $archive = [System.IO.Compression.ZipArchive]::new($stream, [System.IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($relative in $hashes.Keys) {
            [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, (Join-Path $projectRoot $relative), $relative)
        }
        $entry = $archive.CreateEntry('TEAM_BASELINE.json')
        $writer = [System.IO.StreamWriter]::new($entry.Open(), [System.Text.UTF8Encoding]::new($false))
        try { $writer.Write(($manifest | ConvertTo-Json -Depth 4)) } finally { $writer.Dispose() }
    } finally { $archive.Dispose() }
} finally { $stream.Dispose() }
if (Test-Path -LiteralPath $archivePath) { [IO.File]::Replace($temporaryArchive,$archivePath,[NullString]::Value) }
else { [IO.File]::Move($temporaryArchive,$archivePath) }
[ordered]@{ archive = $archivePath; sourceFiles = $hashes.Count; sha256 = (Get-FileHash -LiteralPath $archivePath -Algorithm SHA256).Hash } | ConvertTo-Json
