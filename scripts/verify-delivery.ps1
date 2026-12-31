#requires -Version 7.0
param(
    [string]$MySqlBin='C:\Program Files\MySQL\MySQL Server 8.0\bin',
    [ValidateRange(1024,65535)][int]$DatabasePort=33307,
    [ValidateRange(1024,65535)][int]$ApplicationPort=18081,
    [string]$UpgradeFromJar='',
    [switch]$UseVerifiedBuild
)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $projectRoot
$output=Join-Path $projectRoot 'output/a7-a8-verification'
New-Item -ItemType Directory -Path $output -Force | Out-Null
$report=[ordered]@{checkedAt=[DateTimeOffset]::Now.ToString('o');result='FAIL';finalAcceptanceReady=$false;pending=@('Both members verify current baseline','B/C real module integration J2-J7','Three-person contract approval and J8')}
try {
    if (-not $UseVerifiedBuild) {
        & (Join-Path $projectRoot 'mvnw.cmd') verify *> (Join-Path $output 'maven.log')
        if ($LASTEXITCODE -ne 0) { throw 'Maven 构建或测试失败，详见本次 maven.log。' }
    }
    . (Join-Path $PSScriptRoot 'build-evidence.ps1')
    $report.build=Get-VerifiedBuild $projectRoot
    Write-Host "自动测试 $($report.build.tests) 项通过，$($report.build.skipped) 项 MySQL 专用测试未在本次构建运行；开始独立 MySQL 检查。"
    $arguments=@{MySqlBin=$MySqlBin;DatabasePort=$DatabasePort;ApplicationPort=$ApplicationPort;CheckUsers=$true;CheckCatalog=$true;CheckContracts=$true;CheckCollections=$true;CheckRecovery=$true}
    if ($UpgradeFromJar) { $arguments.UpgradeFromJar=$UpgradeFromJar }
    $mysqlText=& (Join-Path $PSScriptRoot 'smoke-mysql.ps1') @arguments
    $report.mysql=($mysqlText -join [Environment]::NewLine) | ConvertFrom-Json
    if ($report.mysql.result -ne 'PASS') { throw 'MySQL 检查未通过。' }
    $report.result='A_CHECKS_PASS'
} catch {
    # Avoid serializing SQL, command arguments or any credential-bearing exception.
    $report.failure='Verification failed; inspect local build and isolated smoke diagnostics.'
    throw
} finally {
    [IO.File]::WriteAllText((Join-Path $output 'delivery.json'),($report | ConvertTo-Json -Depth 12),[Text.UTF8Encoding]::new($false))
}
$report | ConvertTo-Json -Depth 12
