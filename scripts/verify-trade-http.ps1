param([ValidateRange(1,65535)][int]$DbPort = 3306)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (-not $env:DB_USERNAME) { throw '请先设置独立测试库账号 DB_USERNAME、DB_PASSWORD，详见 docs/B_HTTP_ACCEPTANCE_20261101.md。' }
$previousPort = $env:B_HTTP_DB_PORT
try {
    $env:B_HTTP_DB_PORT = [string]$DbPort
    Push-Location -LiteralPath $root
    try {
        $report = Join-Path $root 'target/trade-http-acceptance/result.json'
        if (Test-Path -LiteralPath $report) { Remove-Item -LiteralPath $report -Force }
        Write-Host '独立库：127.0.0.1/campus_market_b_http_test；不读取.env.local，不向8081网站写测试数据。'
        & (Join-Path $root 'mvnw.cmd') '-Dtest=TradeHttpLifecycleMySqlTest' '-Db.http.mysql=true' 'test'
        if ($LASTEXITCODE -ne 0) { throw 'HTTP交易验收失败，请查看当前日志，不能沿用旧报告。' }
        if (-not (Test-Path -LiteralPath $report)) { throw '没有生成本轮HTTP验收报告。' }
        $result = Get-Content -LiteralPath $report -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($result.result -ne 'PASS' -or $result.stages.Count -ne 20 -or $result.applicationRestarts -ne 2 -or $result.fixtureCleanup -ne $true) {
            throw '验收报告未达到20阶段、两次应用重启的完整通过条件。'
        }
        Write-Host '20个HTTP验收阶段通过；应用重启两次，交易与评价历史保留。'
        Write-Host '结果：target/trade-http-acceptance/result.json'
        Write-Host '浏览器显示、手机相机和三台电脑仍由各成员实际操作确认。'
    } finally { Pop-Location }
} finally { $env:B_HTTP_DB_PORT = $previousPort }
