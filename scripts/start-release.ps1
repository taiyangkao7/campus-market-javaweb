param(
    [ValidateSet('mysql','preview')][string]$Profile='mysql',
    [ValidateRange(1024,65535)][int]$Port=8080
)
$ErrorActionPreference='Stop'
$releaseRoot=Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $releaseRoot
$manifestPath=Join-Path $releaseRoot 'RELEASE_MANIFEST.json'
if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) { throw '请在解压后的部署包中运行此脚本；源码工程使用 scripts/start.ps1。' }
$manifest=Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
$jar=Join-Path $releaseRoot 'app/campus-market.jar'
if ((Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash -ne $manifest.files.'app/campus-market.jar') {
    throw 'JAR 与部署清单不一致，请重新解压部署包。'
}
$localEnvPath=Join-Path $releaseRoot '.env.local'
if (Test-Path -LiteralPath $localEnvPath) {
    foreach ($line in Get-Content -LiteralPath $localEnvPath -Encoding UTF8) {
        if ($line -match '^\s*(#|$)') { continue }
        if ($line -notmatch '^([A-Z][A-Z0-9_]*)=(.*)$') { throw '本地配置应使用 KEY=value 格式。' }
        [Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')
    }
}
if ($Profile -eq 'mysql' -and [string]::IsNullOrWhiteSpace($env:DB_PASSWORD)) { throw '请先复制 .env.example 为 .env.local，填写本机 MySQL 配置。' }
if (-not $PSBoundParameters.ContainsKey('Port') -and $env:SERVER_PORT) {
    $Port=[int]$env:SERVER_PORT
    if ($Port -lt 1024 -or $Port -gt 65535) { throw 'SERVER_PORT 必须在 1024—65535。' }
}
$java=if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { (Get-Command java -ErrorAction Stop).Source }
$info=New-Object System.Diagnostics.ProcessStartInfo
$info.FileName=$java; $info.Arguments='-version'; $info.UseShellExecute=$false; $info.CreateNoWindow=$true; $info.RedirectStandardError=$true
$process=[Diagnostics.Process]::Start($info)
$version=$process.StandardError.ReadToEnd(); $process.WaitForExit()
if ($process.ExitCode -ne 0 -or $version -notmatch 'version "25(?:\.|"|-)') { throw '运行部署包需要 JDK 25；不需要 Maven。' }
$socketDirectory=Join-Path $releaseRoot '.run/sockets'
New-Item -ItemType Directory -Path $socketDirectory -Force | Out-Null
Write-Host "启动环境：$Profile；访问 http://127.0.0.1:$Port/"
if ($Profile -eq 'preview') { Write-Host '预览模式：停止应用后账号和数据会清空。' }
& $java "-Djdk.net.unixdomain.tmpdir=$socketDirectory" -jar $jar "--spring.profiles.active=$Profile" "--server.port=$Port" '--server.address=127.0.0.1'
exit $LASTEXITCODE
