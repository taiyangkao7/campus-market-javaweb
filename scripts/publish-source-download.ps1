param([switch]$SourceOnly)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'build-evidence.ps1')
$build=Get-VerifiedBuild $projectRoot
$publicationMode='site-matched'
$statusText='与当前共享网站一致的源码'
$introText='刘镇强、卢深宝可以从这里获取当前共享网站对应的源码，继续开发各自模块。'
if ($SourceOnly) {
    $publicationMode='source-only'
    $statusText='最新本地整合源码'
    $introText='本包来自已完成构建验证的本地工程。此次仅更新源码下载包，尚未同步部署网站；请按包内说明比较并合并改动。'
} else {
    $appState=Get-Content (Join-Path $projectRoot '.run/team-site/state.json') -Raw -Encoding UTF8 | ConvertFrom-Json
    $process=Get-Process -Id $appState.pid -ErrorAction Stop
    $details=Get-CimInstance Win32_Process -Filter "ProcessId = $($appState.pid)"
    if ($details.Name -ne 'java.exe' -or [string]::IsNullOrEmpty($details.CommandLine) -or -not $details.CommandLine.Contains($appState.jar) -or
        [string]$process.StartTime.ToUniversalTime().Ticks -ne [string]$appState.startTicks -or
        $appState.jarSha256 -ne $build.sha256 -or (Get-FileHash $appState.jar -Algorithm SHA256).Hash -ne $build.sha256) {
        throw '正在运行的网站与已验证构建不一致，请使用 start-team-site.ps1 -Publish；仅更新源码包请显式使用 -SourceOnly。'
    }
}
$downloads=Join-Path $projectRoot '.run/shared-site/downloads'
New-Item -ItemType Directory -Path $downloads -Force | Out-Null
# Concurrent publication fails without disturbing the current downloadable version.
$lock=[IO.File]::Open((Join-Path $projectRoot '.run/shared-site/source-publish.lock'),[IO.FileMode]::OpenOrCreate,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None)
try {
    $source=& (Join-Path $PSScriptRoot 'package-team.ps1') | ConvertFrom-Json
    $sha=$source.sha256.ToLowerInvariant()
    $versionRoot=Join-Path $downloads $sha
    New-Item -ItemType Directory -Path $versionRoot -Force | Out-Null
    $destination=Join-Path $versionRoot 'campus-market-starter.zip'
    Copy-Item -LiteralPath $source.archive -Destination $destination
    if ((Get-FileHash $destination -Algorithm SHA256).Hash.ToLowerInvariant() -ne $sha) { throw '源码复制校验失败，下载页未更新。' }
    $published=[DateTimeOffset]::UtcNow.ToOffset([TimeSpan]::FromHours(8))
    $metadata=[ordered]@{
        version=($published.ToString('yyyyMMdd-HHmmss')+'-'+$sha.Substring(0,12))
        publishedAt=$published.ToString('o');contractVersion='A7-A8-v1'
        publicationMode=$publicationMode;runningSiteVerified=(-not [bool]$SourceOnly)
        sha256=$sha;bytes=(Get-Item $destination).Length;sourceFiles=$source.sourceFiles
        tests=$build.tests;totalTests=$build.totalTests;skipped=$build.skipped;skippedSuites=$build.skippedSuites;jarSha256=$build.sha256.ToLowerInvariant()
        download=('/team-downloads/'+$sha+'/campus-market-starter.zip')
    }
    $html=[IO.File]::ReadAllText((Join-Path $PSScriptRoot 'source-download-page.html'))
    $values=@{STATUS=$statusText;INTRO=$introText;VERSION=$metadata.version;PUBLISHED=$published.ToString('yyyy-MM-dd HH:mm:ss');TESTS=[string]$build.tests;SKIPPED=[string]$build.skipped;SIZE=([double]$metadata.bytes/1MB).ToString('0.00',[Globalization.CultureInfo]::InvariantCulture);DOWNLOAD=$metadata.download;SHA256=$sha}
    foreach ($key in $values.Keys) { $html=$html.Replace('@@'+$key+'@@',[Net.WebUtility]::HtmlEncode($values[$key])) }
    # Publish only complete files. Immutable ZIP URLs keep in-progress downloads valid.
    foreach ($item in @(@{Name='latest.json';Text=($metadata | ConvertTo-Json)},@{Name='index.html';Text=$html})) {
        $temporary=Join-Path $downloads ([guid]::NewGuid().ToString('N')+'.tmp')
        [IO.File]::WriteAllText($temporary,$item.Text,[Text.UTF8Encoding]::new($false))
        $final=Join-Path $downloads $item.Name
        if (Test-Path $final) { [IO.File]::Replace($temporary,$final,[NullString]::Value) } else { [IO.File]::Move($temporary,$final) }
    }
    [ordered]@{result='PUBLISHED';publicationMode=$publicationMode;runningSiteVerified=$metadata.runningSiteVerified;version=$metadata.version;sha256=$sha;tests=$build.tests;skipped=$build.skipped;page='/team-downloads/'} | ConvertTo-Json
} finally { $lock.Dispose() }
