param(
    [string]$MySqlBin = 'C:\Program Files\MySQL\MySQL Server 8.0\bin',
    [string]$TempRoot = ''
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path -LiteralPath (Join-Path $MySqlBin 'mysqld.exe') -PathType Leaf)) {
    throw '未找到mysqld.exe，请用-MySqlBin指定MySQL 8.0程序的bin目录。'
}
$previous = @{}
foreach ($name in @('DB_USERNAME','DB_PASSWORD','B_RESTART_MYSQL_BIN','B_RESTART_TEMP_ROOT')) {
    $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
try {
    if (-not $TempRoot) { $TempRoot = [IO.Path]::GetTempPath() }
    if (-not [IO.Path]::IsPathRooted($TempRoot) -or $TempRoot -match '[^\x20-\x7E]') {
        throw 'MySQL临时根目录需为ASCII绝对路径。请指定-TempRoot，例如D:\campus-market-test-temp。'
    }
    if (-not (Test-Path -LiteralPath $TempRoot -PathType Container)) { New-Item -ItemType Directory -Path $TempRoot -Force | Out-Null }
    $env:B_RESTART_TEMP_ROOT = (Resolve-Path -LiteralPath $TempRoot).ProviderPath
    $env:DB_USERNAME = 'root'
    $env:DB_PASSWORD = ''
    $env:B_RESTART_MYSQL_BIN = (Resolve-Path -LiteralPath $MySqlBin).ProviderPath
    Push-Location -LiteralPath $root
    try {
        $report = Join-Path $root 'target/trade-db-restart/result.json'
        if (Test-Path -LiteralPath $report) { Remove-Item -LiteralPath $report -Force }
        Write-Host '正在ASCII专用目录中新建临时MySQL实例，随机本机端口；本轮会重启该实例两次。'
        & (Join-Path $root 'mvnw.cmd') '-Dtest=TradeDatabaseRestartMySqlTest' '-Db.db.restart.mysql=true' 'test'
        if ($LASTEXITCODE -ne 0) { throw '数据库重启验收失败，请查看本轮日志。' }
        if (-not (Test-Path -LiteralPath $report)) { throw '没有生成本轮数据库重启报告。' }
        $result = Get-Content -LiteralPath $report -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($result.result -ne 'PASS' -or $result.stages.Count -ne 20 -or $result.applicationRestarts -ne 2 -or
            $result.databaseRestarts -ne 2 -or $result.databaseProcessIds.Count -ne 3 -or $result.fixtureCleanup -ne $true -or
            $result.databaseStopped -ne $true -or $result.dataDirectoryRemoved -ne $true -or $result.asciiRuntimePaths -ne $true -or
            $result.allTrackedProcessesStopped -ne $true -or $result.listenerClosed -ne $true -or
            $result.runtimeDirectoryRemoved -ne $true -or $result.serviceProcesses.Count -ne 3) {
            throw '本轮报告未达到20阶段、两次数据库重启和清理完成的要求。'
        }
        if (@($result.databaseProcessIds | Select-Object -Unique).Count -ne 3) { throw '三次实际服务PID不独立。' }
        for ($index = 0; $index -lt 3; $index++) {
            $service = $result.serviceProcesses[$index]
            if ($service.servicePid -ne $result.databaseProcessIds[$index] -or $service.launcherPid -le 0 -or
                -not $service.serviceStartTime -or $service.programVerified -ne $true -or
                $service.dataDirectoryVerified -ne $true -or $service.pidFileVerified -ne $true) {
                throw '实际服务进程归属证据不完整，请查看process-evidence.json。'
            }
        }
        Write-Host '20阶段通过；应用与独立数据库均重启两次，实际服务PID已核验，交易历史保留。'
        Write-Host '全部已跟踪进程和监听端口退出，临时目录清理完成。' 
        Write-Host '结果：target/trade-db-restart/result.json；进程证据：process-evidence.json'
    } finally { Pop-Location }
} finally {
    foreach ($name in $previous.Keys) { [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process') }
}
