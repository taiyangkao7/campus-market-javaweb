param(
    [ValidateSet('mysql', 'preview')][string]$Profile = 'mysql',
    [ValidateRange(1024, 65535)][int]$Port = 8080
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $projectRoot

$localEnvPath = Join-Path $projectRoot '.env.local'
if (Test-Path -LiteralPath $localEnvPath) {
    foreach ($line in Get-Content -LiteralPath $localEnvPath -Encoding UTF8) {
        if ($line -match '^\s*(#|$)') { continue }
        if ($line -notmatch '^([A-Z][A-Z0-9_]*)=(.*)$') { throw '本地配置应使用 KEY=value 格式。' }
        # 仅解析文本，禁止执行配置中的命令或变量替换。
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
}
if ($Profile -eq 'mysql' -and [string]::IsNullOrWhiteSpace($env:DB_PASSWORD)) {
    throw '请先在 .env.local 或当前环境设置 DB_PASSWORD；仅预览页面可使用 -Profile preview。'
}
if (-not $PSBoundParameters.ContainsKey('Port') -and $env:SERVER_PORT) {
    $Port = [int]$env:SERVER_PORT
}
$socketDirectory = Join-Path $projectRoot '.run\sockets'
New-Item -ItemType Directory -Path $socketDirectory -Force | Out-Null
# 显式选择本地通信目录，避免 Windows 打包应用环境中的 TEMP 路径兼容问题。
$jvmArguments = '-Dspring-boot.run.jvmArguments=-Djdk.net.unixdomain.tmpdir="' + $socketDirectory + '"'
& (Join-Path $projectRoot 'mvnw.cmd') 'spring-boot:run' "-Dspring-boot.run.profiles=$Profile" "-Dspring-boot.run.arguments=--server.port=$Port" $jvmArguments
exit $LASTEXITCODE
