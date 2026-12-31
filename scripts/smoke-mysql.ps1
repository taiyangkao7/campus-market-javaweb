#requires -Version 7.0
param(
    [string]$MySqlBin = 'C:\Program Files\MySQL\MySQL Server 8.0\bin',
    [int]$DatabasePort = 33307,
    [int]$ApplicationPort = 18081,
    [switch]$CheckUsers,
    [switch]$CheckCatalog,
    [switch]$CheckContracts,
    [switch]$CheckCollections,
    [switch]$CheckRecovery,
    [string]$UpgradeFromJar = ''
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$jar = Join-Path $projectRoot 'target/campus-market-0.1.0-SNAPSHOT.jar'
if (-not (Test-Path -LiteralPath $jar)) { throw '请先运行 mvnw verify 生成 JAR。' }
if ($UpgradeFromJar -and (-not $CheckRecovery -or -not (Test-Path -LiteralPath $UpgradeFromJar -PathType Leaf))) { throw '升级验收需 -CheckRecovery 及有效的旧版 JAR 路径。' }
$serverExe = Join-Path $MySqlBin 'mysqld.exe'
$clientExe = Join-Path $MySqlBin 'mysql.exe'
foreach ($executable in @($serverExe, $clientExe)) {
    if (-not (Test-Path -LiteralPath $executable)) { throw '未找到 MySQL 程序，请指定 -MySqlBin。' }
}
foreach ($port in @($DatabasePort, $ApplicationPort)) {
    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, $port)
    try { $listener.Start() } finally { $listener.Stop() }
}
$runRoot = Join-Path $projectRoot ('.run/mysql-smoke-' + [guid]::NewGuid().ToString('N'))
$dataRoot = Join-Path $runRoot 'data'
New-Item -ItemType Directory -Path $dataRoot -Force | Out-Null
$socketRoot = Join-Path $projectRoot '.run\sockets'
New-Item -ItemType Directory -Path $socketRoot -Force | Out-Null
$password = [Convert]::ToHexString([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(24))
$initFile = Join-Path $runRoot 'init.sql'
Set-Content -LiteralPath $initFile -Value "ALTER USER 'root'@'localhost' IDENTIFIED BY '$password';" -Encoding utf8NoBOM
$children = [System.Collections.Generic.List[object]]::new()
$userTestPassword = 'Test_' + [guid]::NewGuid().ToString('N')
if ($CheckUsers -or $CheckCatalog -or $CheckCollections -or $CheckRecovery) { $nodeExe = (Get-Command node -ErrorAction Stop).Source }

function Start-OwnedProcess([string]$File, [string[]]$Arguments, [hashtable]$Variables = @{}, [string]$InputText = '') {
    $info = [System.Diagnostics.ProcessStartInfo]::new($File)
    $info.WorkingDirectory = $projectRoot
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $info.RedirectStandardInput = $true
    $info.StandardInputEncoding = [System.Text.UTF8Encoding]::new($false)
    $info.StandardOutputEncoding = [System.Text.UTF8Encoding]::new($false)
    $info.StandardErrorEncoding = [System.Text.UTF8Encoding]::new($false)
    foreach ($argument in $Arguments) { $info.ArgumentList.Add($argument) }
    foreach ($key in $Variables.Keys) { $info.Environment[$key] = $Variables[$key] }
    $process = [System.Diagnostics.Process]::new()
    $process.StartInfo = $info
    [void]$process.Start()
    $entry = @{ Process = $process; Output = $process.StandardOutput.ReadToEndAsync(); Error = $process.StandardError.ReadToEndAsync() }
    $children.Add($entry)
    if ($InputText) { $process.StandardInput.Write($InputText) }
    $process.StandardInput.Close()
    return $entry
}

function Invoke-Sql([string]$Sql) {
    $entry = Start-OwnedProcess $clientExe @('--no-defaults', '--protocol=TCP', '--host=127.0.0.1', "--port=$DatabasePort", '--user=root', '--batch', '--skip-column-names', '--default-character-set=utf8mb4') @{ MYSQL_PWD = $password } $Sql
    if (-not $entry.Process.WaitForExit(10000)) { throw 'MySQL 查询超时。' }
    if ($entry.Process.ExitCode -ne 0) { throw '临时 MySQL 查询失败，请查看本次运行日志。' }
    return $entry.Output.GetAwaiter().GetResult().Trim()
}

function Wait-Application {
    for ($attempt = 0; $attempt -lt 80; $attempt++) {
        if ($script:app.Process.HasExited) { throw '应用启动失败，请查看本次运行日志。' }
        try {
            $result = Invoke-RestMethod "http://127.0.0.1:$ApplicationPort/api/public/dictionaries" -TimeoutSec 2
            if ($result.code -eq 0) { return $result }
        } catch { }
        Start-Sleep -Milliseconds 500
    }
    throw '应用启动超时。'
}

function Invoke-UserSmoke([string]$Mode, [string]$Account = '') {
    $arguments = @((Join-Path $projectRoot 'scripts/verify-users.mjs'), "http://127.0.0.1:$ApplicationPort", $Mode)
    if ($Account) { $arguments += $Account }
    $entry = Start-OwnedProcess $nodeExe $arguments @{ USER_SMOKE_PASSWORD = $userTestPassword }
    $waitLimit = if ($Mode -eq 'expiry') { 90000 } else { 20000 }
    if (-not $entry.Process.WaitForExit($waitLimit) -or $entry.Process.ExitCode -ne 0) { throw "用户 HTTP 验收失败（$Mode），请查看本次运行日志。" }
    return ($entry.Output.GetAwaiter().GetResult() | ConvertFrom-Json)
}

function Invoke-RecoverySmoke([string]$Mode,[string]$Account = '') {
    $arguments = @((Join-Path $projectRoot 'scripts/verify-recovery.mjs'),"http://127.0.0.1:$ApplicationPort",$Mode)
    if ($Account) { $arguments += $Account }
    $entry = Start-OwnedProcess $nodeExe $arguments @{ USER_SMOKE_PASSWORD = $userTestPassword }
    if (-not $entry.Process.WaitForExit(45000) -or $entry.Process.ExitCode -ne 0) { throw "恢复码 HTTP 验收失败（$Mode），请查看本次运行日志。" }
    return ($entry.Output.GetAwaiter().GetResult() | ConvertFrom-Json)
}

try {
    $initialize = Start-OwnedProcess $serverExe @('--no-defaults', '--initialize-insecure', "--datadir=$dataRoot", '--console')
    if (-not $initialize.Process.WaitForExit(60000) -or $initialize.Process.ExitCode -ne 0) { throw '临时 MySQL 初始化失败。' }
    $server = Start-OwnedProcess $serverExe @('--no-defaults', "--datadir=$dataRoot", "--port=$DatabasePort", '--bind-address=127.0.0.1', '--mysqlx=0', '--skip-log-bin', "--init-file=$initFile", '--console')
    $ready = $false
    for ($attempt = 0; $attempt -lt 60; $attempt++) {
        if ($server.Process.HasExited) { throw '临时 MySQL 启动失败。' }
        try { [void](Invoke-Sql 'SELECT 1;'); $ready = $true; break } catch { Start-Sleep -Milliseconds 500 }
    }
    if (-not $ready) { throw '临时 MySQL 启动超时。' }
    [void](Invoke-Sql (Get-Content -LiteralPath (Join-Path $projectRoot 'database/00-create-database.sql') -Raw))
    $appEnv = @{ DB_HOST = '127.0.0.1'; DB_PORT = "$DatabasePort"; DB_NAME = 'campus_market'; DB_USERNAME = 'root'; DB_PASSWORD = $password; SERVER_PORT = "$ApplicationPort" }
    $javaExe = (Get-Command java).Source
    $upgradeReport = $null
    if ($UpgradeFromJar) {
        $script:app = Start-OwnedProcess $javaExe @("-Djdk.net.unixdomain.tmpdir=$socketRoot", '-jar', ([IO.Path]::GetFullPath($UpgradeFromJar)), '--spring.profiles.active=mysql', '--server.address=127.0.0.1') $appEnv
        [void](Wait-Application)
        if ((Invoke-Sql 'SELECT COUNT(*) FROM campus_market.flyway_schema_history WHERE success=1;') -ne '4') { throw '升级起点必须是 V001-V004 四条迁移的旧版。' }
        $legacy = Invoke-RecoverySmoke 'legacy'
        if ($legacy.account -notmatch '^legacy_[a-f0-9]{12}$') { throw '旧版验收账号格式错误。' }
        $script:app.Process.Kill($true); $script:app.Process.WaitForExit()
    }
    $script:app = Start-OwnedProcess $javaExe @("-Djdk.net.unixdomain.tmpdir=$socketRoot", '-jar', $jar, '--spring.profiles.active=mysql', '--server.address=127.0.0.1') $appEnv
    $first = Wait-Application
    if ($first.data.categories.Count -ne 4 -or $first.data.areas.Count -ne 0) { throw 'MySQL 初始字典数据不匹配。' }
    $migrationCount = Invoke-Sql 'SELECT COUNT(*) FROM campus_market.flyway_schema_history WHERE success = 1;'
    $expectedMigrations = @(Get-ChildItem -LiteralPath (Join-Path $projectRoot 'src/main/resources/db/migration') -Filter 'V*.sql').Count
    if ([int]$migrationCount -ne $expectedMigrations) { throw 'Flyway 迁移数量不匹配。' }
    if ($UpgradeFromJar) { $upgradeReport = [ordered]@{ legacy=$legacy; upgraded=(Invoke-RecoverySmoke 'upgrade' $legacy.account); result='PASS' } }
    [void](Invoke-Sql "INSERT INTO campus_market.meeting_areas (name) VALUES ('复现验证区域');")
    $script:app.Process.Kill($true)
    $script:app.Process.WaitForExit()
    $script:app = Start-OwnedProcess $javaExe @("-Djdk.net.unixdomain.tmpdir=$socketRoot", '-jar', $jar, '--spring.profiles.active=mysql', '--server.address=127.0.0.1') $appEnv
    $second = Wait-Application
    if ($second.data.categories.Count -ne 4 -or $second.data.areas.Count -ne 1) { throw '重启后数据未保持或迁移重复执行。' }
    $missing = Invoke-WebRequest "http://127.0.0.1:$ApplicationPort/missing-page" -SkipHttpErrorCheck
    if ([int]$missing.StatusCode -ne 404 -or -not $missing.Content.Contains('页面或记录不存在')) { throw '错误页面不符合约定。' }
    $identity = Invoke-WebRequest "http://127.0.0.1:$ApplicationPort/api/session" -SkipHttpErrorCheck
    if ([int]$identity.StatusCode -ne 401 -or ($identity.Content | ConvertFrom-Json).code -ne 40100) { throw '未登录响应不符合约定。' }
    $catalogReport = $null
    if ($CheckCatalog) {
        function Invoke-CatalogSmoke([string]$Mode) {
            $entry = Start-OwnedProcess $nodeExe @((Join-Path $projectRoot 'scripts/verify-catalog.mjs'), "http://127.0.0.1:$ApplicationPort", $Mode)
            if (-not $entry.Process.WaitForExit(45000) -or $entry.Process.ExitCode -ne 0) { throw "商品查询验收失败（$Mode），请查看本次运行日志。" }
            return ($entry.Output.GetAwaiter().GetResult() | ConvertFrom-Json)
        }
        $catalogEmpty = Invoke-CatalogSmoke 'empty'
        [void](Invoke-Sql (Get-Content -LiteralPath (Join-Path $projectRoot 'src/test/resources/db/catalog-smoke.sql') -Raw -Encoding UTF8))
        $catalogFull = Invoke-CatalogSmoke 'full'
        [void](Invoke-Sql "INSERT IGNORE INTO campus_market.favorites(user_id,product_id) VALUES(700002,1);")
        if ((Invoke-Sql 'SELECT COUNT(*) FROM campus_market.favorites WHERE product_id=1;') -ne '2') { throw '收藏唯一约束未生效。' }
        $queryPlan = Invoke-Sql "EXPLAIN SELECT id FROM campus_market.products WHERE audit_status='APPROVED' AND trade_status='ON_SALE' ORDER BY published_at DESC,id DESC LIMIT 12;"
        [void](Invoke-Sql "UPDATE campus_market.products SET audit_status='BLOCKED' WHERE id=1; UPDATE campus_market.announcements SET status='DRAFT' WHERE id=1;")
        $catalogRevoked = Invoke-CatalogSmoke 'revoked'
        $catalogReport = [ordered]@{ empty = $catalogEmpty; full = $catalogFull; revoked = $catalogRevoked; favoriteUnique = $true; explain = $queryPlan; result = 'PASS' }
    }
    $usersReport = $null
    if ($CheckUsers) {
        $userHttp = Invoke-UserSmoke 'full'
        if ($userHttp.primaryAccount -notmatch '^member_[a-f0-9]{12}$' -or $userHttp.raceAccount -notmatch '^race_[a-f0-9]{12}$') { throw '验收账号格式不匹配。' }
        $primaryAccount = $userHttp.primaryAccount
        $raceAccount = $userHttp.raceAccount
        $storedHash = Invoke-Sql "SELECT IF(LEFT(password_hash,1)=CHAR(36) AND SUBSTRING(password_hash,2,2) IN ('2a','2b','2y') AND CHAR_LENGTH(password_hash)=60 AND role='USER' AND enabled=1,1,0) FROM campus_market.users WHERE account='$primaryAccount';"
        if ($storedHash -ne '1') { throw 'MySQL 中的 BCrypt 哈希或默认角色不正确。' }
        $raceCount = Invoke-Sql "SELECT COUNT(*) FROM campus_market.users WHERE account='$raceAccount';"
        if ($raceCount -ne '1') { throw '并发注册在 MySQL 中产生了重复账号。' }
        [void](Invoke-Sql "UPDATE campus_market.users SET enabled=0 WHERE account='$primaryAccount';")
        $disabled = Invoke-UserSmoke 'disabled' $primaryAccount
        [void](Invoke-Sql "UPDATE campus_market.users SET enabled=1 WHERE account='$primaryAccount';")
        $script:app.Process.Kill($true)
        $script:app.Process.WaitForExit()
        $script:app = Start-OwnedProcess $javaExe @("-Djdk.net.unixdomain.tmpdir=$socketRoot", '-jar', $jar, '--spring.profiles.active=mysql', '--server.address=127.0.0.1', '--server.servlet.session.timeout=1m') $appEnv
        [void](Wait-Application)
        $expiry = Invoke-UserSmoke 'expiry' $primaryAccount
        $usersReport = [ordered]@{
            httpChecks = $userHttp.passed
            checks = $userHttp.checks
            bcryptStoredInMySql = $true
            concurrentAccountRows = [int]$raceCount
            disabledChecks = $disabled.checks
            expiryChecks = $expiry.checks
            persistedAcrossRestart = $true
            result = 'PASS'
        }
    }
    $collectionsReport = $null
    if ($CheckCollections) {
        function Invoke-CollectionsSmoke([string]$Mode,[string[]]$Extra = @()) {
            $arguments = @((Join-Path $projectRoot 'scripts/verify-collections.mjs'),"http://127.0.0.1:$ApplicationPort",$Mode) + $Extra
            $entry = Start-OwnedProcess $nodeExe $arguments @{ USER_SMOKE_PASSWORD = $userTestPassword }
            if (-not $entry.Process.WaitForExit(60000) -or $entry.Process.ExitCode -ne 0) { throw "收藏求购 HTTP 验收失败（$Mode），请查看本次运行日志。" }
            return ($entry.Output.GetAwaiter().GetResult() | ConvertFrom-Json)
        }
        [void](Invoke-Sql (Get-Content -LiteralPath (Join-Path $projectRoot 'src/test/resources/db/collections-smoke.sql') -Raw -Encoding UTF8))
        $collectionFull = Invoke-CollectionsSmoke 'full'
        if ($collectionFull.accountA -notmatch '^a5a_[a-f0-9]{12}$' -or $collectionFull.accountB -notmatch '^a5b_[a-f0-9]{12}$') { throw '收藏求购验收账号格式错误。' }
        [void](Invoke-Sql "UPDATE campus_market.products SET audit_status='BLOCKED',trade_status='OFF_SHELF' WHERE id=720001; UPDATE campus_market.categories SET enabled=0 WHERE id=1; UPDATE campus_market.users SET role='ADMIN' WHERE account='$($collectionFull.accountB)';")
        $collectionRevoked = Invoke-CollectionsSmoke 'revoked' @($collectionFull.accountA,$collectionFull.accountB,"$($collectionFull.wantedId)")
        $closure = Invoke-Sql "SELECT COUNT(*) FROM campus_market.wanted_posts w JOIN campus_market.users u ON u.id=w.closed_by WHERE w.id=$($collectionFull.wantedId) AND w.status='CLOSED' AND w.closed_at IS NOT NULL AND u.role='ADMIN';"
        if ($closure -ne '1') { throw '管理员关闭的操作人或时间未保存。' }
        # Do not affect the independent A3 prototype or any subsequent checks.
        [void](Invoke-Sql 'UPDATE campus_market.categories SET enabled=1 WHERE id=1;')
        $collectionsReport = [ordered]@{ full=$collectionFull; revoked=$collectionRevoked; closureAudit=$true; result='PASS' }
    }
    $recoveryReport = $null
    if ($CheckRecovery) {
        $recoveryFull = Invoke-RecoverySmoke 'full'
        if ($recoveryFull.account -notmatch '^recover_[a-f0-9]{12}$') { throw '恢复码验收账号格式错误。' }
        $recoveryAccount = $recoveryFull.account
        $recoveryStored = Invoke-Sql "SELECT IF(credential_version=1 AND CHAR_LENGTH(recovery_code_hash)=64 AND recovery_code_expires_at>CURRENT_TIMESTAMP AND LEFT(password_hash,1)=CHAR(36),1,0) FROM campus_market.users WHERE account='$recoveryAccount';"
        if ($recoveryStored -ne '1') { throw '恢复码摘要、有效期或密码版本未正确保存。' }
        $script:app.Process.Kill($true); $script:app.Process.WaitForExit()
        $script:app = Start-OwnedProcess $javaExe @("-Djdk.net.unixdomain.tmpdir=$socketRoot", '-jar', $jar, '--spring.profiles.active=mysql', '--server.address=127.0.0.1') $appEnv
        [void](Wait-Application)
        $recoveryRestart = Invoke-RecoverySmoke 'restart' $recoveryAccount
        if ((Invoke-Sql "SELECT IF(credential_version=1 AND CHAR_LENGTH(recovery_code_hash)=64,1,0) FROM campus_market.users WHERE account='$recoveryAccount';") -ne '1') { throw '重启后恢复码摘要或版本丢失。' }
        $recoveryReport = [ordered]@{ full=$recoveryFull; restart=$recoveryRestart; storedDigestAndVersion=$true; result='PASS' }
    }
    $contractsReport = $null
    if ($CheckContracts) {
        . (Join-Path $projectRoot 'scripts/verify-contracts.ps1')
        $contractsReport = Invoke-ContractChecks
    }
    $report = [ordered]@{
        checkedAt = [DateTimeOffset]::Now.ToString('o')
        mysqlVersion = (Invoke-Sql 'SELECT VERSION();')
        migrations = [int]$migrationCount
        initialCategories = $first.data.categories.Count
        initialAreas = $first.data.areas.Count
        areasAfterRestart = $second.data.areas.Count
        html404 = [int]$missing.StatusCode
        session401 = [int]$identity.StatusCode
        users = $usersReport
        catalog = $catalogReport
        contracts = $contractsReport
        collections = $collectionsReport
        recovery = $recoveryReport
        recoveryUpgrade = $upgradeReport
        result = 'PASS'
    }
    $report | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $runRoot 'report.json') -Encoding utf8NoBOM
    $report | ConvertTo-Json -Depth 8
} finally {
    foreach ($child in $children) {
        if (-not $child.Process.HasExited) { $child.Process.Kill($true); $child.Process.WaitForExit() }
    }
    for ($index = 0; $index -lt $children.Count; $index++) {
        $children[$index].Output.GetAwaiter().GetResult() | Set-Content -LiteralPath (Join-Path $runRoot "$index.stdout.log") -Encoding utf8NoBOM
        $children[$index].Error.GetAwaiter().GetResult() | Set-Content -LiteralPath (Join-Path $runRoot "$index.stderr.log") -Encoding utf8NoBOM
    }
    # 仅删除本次创建的密码初始化文件，保留独立数据目录与诊断日志。
    if (Test-Path -LiteralPath $initFile) { Remove-Item -LiteralPath $initFile }
    $password = $null
    $userTestPassword = $null
}
