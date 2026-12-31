param([ValidateRange(1,65535)][int]$DbPort = 3306)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (-not $env:DB_USERNAME) { throw '请先设置独立测试库账号环境变量 DB_USERNAME、DB_PASSWORD，详见 docs/B_PERFORMANCE_20261101.md。' }
$previousPort = $env:B_PERF_DB_PORT
try {
    $env:B_PERF_DB_PORT = [string]$DbPort
    Push-Location -LiteralPath $root
    try {
        $report = Join-Path $root 'target/performance/trade-performance.json'
        if (Test-Path -LiteralPath $report) { Remove-Item -LiteralPath $report -Force }
        Write-Host '独立库：127.0.0.1/campus_market_b_performance_test；不会使用 .env.local 或 DB_NAME。'
        & (Join-Path $root 'mvnw.cmd') '-Dtest=TradePerformanceMySqlTest' '-Db.performance.mysql=true' 'test'
        if ($LASTEXITCODE -ne 0) { throw '性能测试未通过，请查看终端日志；不要把旧报告当成本轮结果。' }
        if (-not (Test-Path -LiteralPath $report)) { throw '没有生成本轮性能报告。' }
        Write-Host '本轮结果：target/performance/trade-performance.json'
        Write-Host '这是单机 HTTP 读取样本，浏览器渲染、写入吞吐和三机验收另行验证。'
    } finally { Pop-Location }
} finally { $env:B_PERF_DB_PORT = $previousPort }
