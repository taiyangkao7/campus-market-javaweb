param([switch]$UseVerifiedBuild)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $projectRoot
if (-not $UseVerifiedBuild) {
    & (Join-Path $projectRoot 'mvnw.cmd') verify
    if ($LASTEXITCODE -ne 0) { throw '构建失败，未生成部署包。' }
}
. (Join-Path $PSScriptRoot 'build-evidence.ps1')
$build=Get-VerifiedBuild $projectRoot
$source=& (Join-Path $PSScriptRoot 'package-team.ps1') | ConvertFrom-Json
$staging=Join-Path $projectRoot ('.run/release-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $staging -Force | Out-Null
$files=[ordered]@{
    'app/campus-market.jar'=$build.jar
    'source/campus-market-starter.zip'=$source.archive
    'scripts/start-release.ps1'=(Join-Path $PSScriptRoot 'start-release.ps1')
    'scripts/share-site.ps1'=(Join-Path $PSScriptRoot 'share-site.ps1')
    'scripts/share-site-core.ps1'=(Join-Path $PSScriptRoot 'share-site-core.ps1')
    'scripts/tunnel-health.ps1'=(Join-Path $PSScriptRoot 'tunnel-health.ps1')
    'scripts/tunnel-supervisor.ps1'=(Join-Path $PSScriptRoot 'tunnel-supervisor.ps1')
    'scripts/install-cloudflared.ps1'=(Join-Path $PSScriptRoot 'install-cloudflared.ps1')
    'scripts/install-caddy.ps1'=(Join-Path $PSScriptRoot 'install-caddy.ps1')
    'scripts/shared-access.ps1'=(Join-Path $PSScriptRoot 'shared-access.ps1')
    'scripts/shared-mysql.ps1'=(Join-Path $PSScriptRoot 'shared-mysql.ps1')
    '.env.example'=(Join-Path $projectRoot '.env.example')
    'database/00-create-database.sql'=(Join-Path $projectRoot 'database/00-create-database.sql')
    'docs/DEPLOYMENT.md'=(Join-Path $projectRoot 'docs/DEPLOYMENT.md')
    'docs/FINAL_ACCEPTANCE.md'=(Join-Path $projectRoot 'docs/FINAL_ACCEPTANCE.md')
    'docs/A_TASK_STATUS.md'=(Join-Path $projectRoot 'docs/A_TASK_STATUS.md')
    'docs/USER_GUIDE.md'=(Join-Path $projectRoot 'docs/USER_GUIDE.md')
    'docs/SHARED_SITE.md'=(Join-Path $projectRoot 'docs/SHARED_SITE.md')
}
$hashes=[ordered]@{}
foreach ($relative in $files.Keys) {
    $destination=Join-Path $staging $relative
    New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
    Copy-Item -LiteralPath $files[$relative] -Destination $destination
    $hashes[$relative]=(Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash
}
$manifest=[ordered]@{contractVersion='A7-A8-v1';createdAt=[DateTimeOffset]::Now.ToString('o');javaMajor=25;build=$build;sourceSha256=$source.sha256;files=$hashes;scope='Current local source snapshot; remaining module integration and team acceptance pending';finalAcceptanceReady=$false}
# Do not record workstation paths in the distributed manifest.
$manifest.build.Remove('jar'); $manifest.build.Remove('sha256')
[IO.File]::WriteAllText((Join-Path $staging 'RELEASE_MANIFEST.json'),($manifest | ConvertTo-Json -Depth 6),[Text.UTF8Encoding]::new($false))
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive=Join-Path $projectRoot 'target/campus-market-release.zip'
# Use canonical ZIP entry names; .NET Framework's directory helper uses backslashes.
$stream=[IO.File]::Open($archive,[IO.FileMode]::Create)
try {
    $zip=[IO.Compression.ZipArchive]::new($stream,[IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($relative in @($hashes.Keys)+@('RELEASE_MANIFEST.json')) {
            [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,(Join-Path $staging $relative),$relative)
        }
    } finally { $zip.Dispose() }
} finally { $stream.Dispose() }
$report=[ordered]@{archive=$archive;sha256=(Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash;sourceSha256=$source.sha256;tests=$build.tests;totalTests=$build.totalTests;skipped=$build.skipped;contractVersion='A7-A8-v1';finalAcceptanceReady=$false}
$output=Join-Path $projectRoot 'output/a7-a8-verification'
New-Item -ItemType Directory -Path $output -Force | Out-Null
[IO.File]::WriteAllText((Join-Path $output 'release.json'),($report | ConvertTo-Json),[Text.UTF8Encoding]::new($false))
$report | ConvertTo-Json
