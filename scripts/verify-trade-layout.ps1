param(
    [ValidateRange(1,65535)][int]$DbPort = 3306,
    [string]$PlaywrightModule = '',
    [ValidateSet('msedge','chrome','chromium')][string]$BrowserChannel = 'msedge',
    [string]$BrowserExecutable = ''
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (-not $env:DB_USERNAME) { throw '请先设置独立测试库账号DB_USERNAME、DB_PASSWORD，详见docs/B_TRADE_LAYOUT_20261101.md。' }
if (-not $PlaywrightModule) { $PlaywrightModule = Join-Path $root '.run/trade-ui/node_modules/playwright/index.mjs' }
if (-not (Test-Path -LiteralPath $PlaywrightModule -PathType Leaf)) { throw '未找到Playwright模块，请按本轮说明安装测试依赖，或指定-PlaywrightModule。' }
if ($BrowserExecutable -and -not (Test-Path -LiteralPath $BrowserExecutable -PathType Leaf)) { throw '指定的浏览器可执行文件不存在。' }
$node = (Get-Command node -ErrorAction Stop).Source
$previous = @{}
foreach ($name in @('B_HTTP_DB_PORT','B_UI_NODE','B_UI_PLAYWRIGHT_MODULE','B_UI_BROWSER_CHANNEL','B_UI_BROWSER_EXECUTABLE')) {
    $previous[$name] = [Environment]::GetEnvironmentVariable($name,'Process')
}
try {
    $env:B_HTTP_DB_PORT = [string]$DbPort
    $env:B_UI_NODE = $node
    $env:B_UI_PLAYWRIGHT_MODULE = (Resolve-Path -LiteralPath $PlaywrightModule).ProviderPath
    $env:B_UI_BROWSER_CHANNEL = $BrowserChannel
    $env:B_UI_BROWSER_EXECUTABLE = $BrowserExecutable
    Push-Location -LiteralPath $root
    try {
        $reports = Join-Path $root 'target/trade-layout'
        if (Test-Path -LiteralPath $reports) { Remove-Item -LiteralPath $reports -Recurse -Force }
        & (Join-Path $root 'mvnw.cmd') '-Dtest=TradeLayoutMySqlTest' '-Db.layout.mysql=true' 'test'
        if ($LASTEXITCODE -ne 0) { throw '浏览器布局检查未通过，查看本轮target/trade-layout报告。' }
        $checks = 0
        foreach ($phase in @('waiting','completed','reviewed','hidden','closed')) {
            $report = Get-Content -LiteralPath (Join-Path $reports ($phase+'.json')) -Raw -Encoding UTF8 | ConvertFrom-Json
            if ($report.result -ne 'PASS' -or $report.issues.Count -ne 0) { throw "浏览器阶段未通过：$phase" }
            $checks += $report.checks.Count
        }
        if ($checks -ne 65) { throw '浏览器检查记录不完整，不能记为通过。' }
        Write-Host '4种宽度，60组页面布局和5项交互检查通过。'
        Write-Host '这属于浏览器窄屏模拟，真实手机拍照和三机联调仍需成员操作。'
    } finally {
        if ($reports -and (Test-Path -LiteralPath $reports)) {
            $records = @(Get-ChildItem -LiteralPath $reports -File | Where-Object { $_.Extension -in @('.json','.log') })
            if ($records.Count -gt 0) {
                $history = Join-Path $root ('output/trade-layout-history/' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N'))
                try {
                    New-Item -ItemType Directory -Path $history -Force | Out-Null
                    foreach ($record in $records) { Copy-Item -LiteralPath $record.FullName -Destination $history -ErrorAction Stop }
                    Write-Host ("本轮文字记录已保留：" + $history)
                } catch { Write-Warning '历史记录未能另存，原始结果仍在target/trade-layout，请手动保留。' }
            }
        }
        Pop-Location
    }
} finally {
    foreach ($name in $previous.Keys) { [Environment]::SetEnvironmentVariable($name,$previous[$name],'Process') }
}
