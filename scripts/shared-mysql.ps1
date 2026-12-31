param(
    [ValidateSet('Start','Status','Stop')][string]$Action='Start',
    [string]$MySqlBin='C:\Program Files\MySQL\MySQL Server 8.0\bin'
)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$root=Join-Path $projectRoot '.run/shared-mysql'
$data=Join-Path $root 'data'
$statePath=Join-Path $root 'state.json'
$credentialsPath=Join-Path $root 'credentials.json'
$server=Join-Path $MySqlBin 'mysqld.exe'
$client=Join-Path $MySqlBin 'mysql.exe'
$port=33308
New-Item -ItemType Directory -Path $root -Force | Out-Null
$running=$null
if (Test-Path $statePath) {
    $record=Get-Content $statePath -Raw -Encoding UTF8 | ConvertFrom-Json
    $candidate=Get-Process -Id $record.pid -ErrorAction SilentlyContinue
    if ($candidate) {
        $details=Get-CimInstance Win32_Process -Filter "ProcessId = $($record.pid)"
        if ($details.ExecutablePath -eq $server -and $details.CommandLine.Contains($data) -and [string]$candidate.StartTime.ToUniversalTime().Ticks -eq [string]$record.startTicks) { $running=$candidate }
    }
}
function Invoke-SharedSql([string]$Sql) {
    $credentials=Get-Content $credentialsPath -Raw -Encoding UTF8 | ConvertFrom-Json
    $info=New-Object Diagnostics.ProcessStartInfo
    $info.FileName=$client;$info.Arguments="--no-defaults --protocol=TCP --host=127.0.0.1 --port=$port --user=root --batch --skip-column-names --default-character-set=utf8mb4"
    $info.UseShellExecute=$false;$info.CreateNoWindow=$true;$info.RedirectStandardInput=$true;$info.RedirectStandardOutput=$true;$info.RedirectStandardError=$true
    $info.StandardOutputEncoding=[Text.UTF8Encoding]::new($false)
    $info.EnvironmentVariables['MYSQL_PWD']=$credentials.rootPassword
    $process=[Diagnostics.Process]::Start($info)
    $writer=New-Object IO.StreamWriter($process.StandardInput.BaseStream,([Text.UTF8Encoding]::new($false)))
    $writer.Write($Sql);$writer.Flush();$process.StandardInput.Close()
    $output=$process.StandardOutput.ReadToEnd();$discard=$process.StandardError.ReadToEnd();$process.WaitForExit()
    if ($process.ExitCode -ne 0) { throw '独立共享 MySQL 查询失败。' }
    return $output.Trim()
}
if ($Action -eq 'Status') { [ordered]@{running=($null -ne $running);port=$port;dataDirectory=$data} | ConvertTo-Json;return }
if ($Action -eq 'Stop') { if ($running) { [void](Invoke-SharedSql 'SHUTDOWN;');$running.WaitForExit(10000) | Out-Null };return }
if ($running) {
    if ((Invoke-SharedSql 'SELECT 1;') -ne '1') { throw '共享 MySQL 尚未就绪，请稍后重试。' }
    Write-Host "独立共享 MySQL 已运行，端口 $port。";return
}
if (-not (Test-Path $server) -or -not (Test-Path $client)) { throw '请安装 MySQL Server 程序，或传入 MySqlBin。' }
$listener=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,$port)
try { $listener.Start() } finally { $listener.Stop() }
if (-not (Test-Path $credentialsPath)) {
    if (Test-Path (Join-Path $data 'mysql')) { throw '已有数据库但缺少本机凭据，不能重新初始化。' }
    $random=[Security.Cryptography.RandomNumberGenerator]::Create()
    try { $bytes=New-Object byte[] 32;$random.GetBytes($bytes);$rootPassword=[BitConverter]::ToString($bytes).Replace('-','');$random.GetBytes($bytes);$appPassword=[BitConverter]::ToString($bytes).Replace('-','') } finally { $random.Dispose() }
    [ordered]@{rootPassword=$rootPassword;appPassword=$appPassword;appUser='campus_shared';database='campus_market';port=$port} | ConvertTo-Json | Set-Content $credentialsPath -Encoding UTF8
}
$credentials=Get-Content $credentialsPath -Raw -Encoding UTF8 | ConvertFrom-Json
$first=-not (Test-Path (Join-Path $data 'mysql'))
if ($first) {
    New-Item -ItemType Directory -Path $data -Force | Out-Null
    $initializeInfo=New-Object Diagnostics.ProcessStartInfo
    $initializeInfo.FileName=$server;$initializeInfo.Arguments='--no-defaults --initialize-insecure --datadir="'+$data+'" --console'
    $initializeInfo.UseShellExecute=$false;$initializeInfo.CreateNoWindow=$true;$initializeInfo.RedirectStandardOutput=$true;$initializeInfo.RedirectStandardError=$true
    $initialize=[Diagnostics.Process]::Start($initializeInfo)
    $initializeOutput=$initialize.StandardOutput.ReadToEnd();$initializeError=$initialize.StandardError.ReadToEnd();$initialize.WaitForExit()
    [IO.File]::WriteAllText((Join-Path $root 'initialize.stderr.log'),$initializeError,[Text.UTF8Encoding]::new($false))
    if ($initialize.ExitCode -ne 0) { throw '独立共享 MySQL 初始化失败，原有 MySQL 服务未改动。' }
}
$arguments=@('--no-defaults',('--datadir="'+$data+'"'),"--port=$port",'--bind-address=127.0.0.1','--mysqlx=0','--skip-log-bin','--innodb-buffer-pool-size=128M','--console')
$initFile=Join-Path $root 'initialize-password.sql'
if ($credentials.initializedPassword -ne $true) { [IO.File]::WriteAllText($initFile,("ALTER USER 'root'@'localhost' IDENTIFIED BY '"+$credentials.rootPassword+"';"),[Text.UTF8Encoding]::new($false));$arguments+='--init-file="'+$initFile+'"' }
$process=Start-Process $server -ArgumentList $arguments -WindowStyle Hidden -RedirectStandardOutput (Join-Path $root 'server.stdout.log') -RedirectStandardError (Join-Path $root 'server.stderr.log') -PassThru
[ordered]@{pid=$process.Id;startTicks=[string]$process.StartTime.ToUniversalTime().Ticks;port=$port;dataDirectory=$data} | ConvertTo-Json | Set-Content $statePath -Encoding UTF8
$ready=$false
for ($attempt=0;$attempt -lt 50;$attempt++) {
    if ($process.HasExited) { throw '共享 MySQL 启动失败，请查看本机诊断日志。' }
    try { if ((Invoke-SharedSql 'SELECT 1;') -eq '1') { $ready=$true;break } } catch { }
    Start-Sleep -Milliseconds 400
}
if (-not $ready) { throw '共享 MySQL 尚未就绪。' }
$credentials | Add-Member -NotePropertyName initializedPassword -NotePropertyValue $true -Force
$credentials | ConvertTo-Json | Set-Content $credentialsPath -Encoding UTF8
if (Test-Path $initFile) { Remove-Item -LiteralPath $initFile }
[void](Invoke-SharedSql ("CREATE DATABASE IF NOT EXISTS campus_market CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; CREATE USER IF NOT EXISTS 'campus_shared'@'localhost' IDENTIFIED BY '"+$credentials.appPassword+"'; GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,ALTER,INDEX,REFERENCES ON campus_market.* TO 'campus_shared'@'localhost';"))
$envPath=Join-Path $projectRoot '.env.local'
if (-not (Test-Path $envPath)) {
    $settings="DB_HOST=127.0.0.1`r`nDB_PORT=$port`r`nDB_NAME=campus_market`r`nDB_USERNAME=campus_shared`r`nDB_PASSWORD=$($credentials.appPassword)`r`nSERVER_PORT=8080`r`n"
    [IO.File]::WriteAllText($envPath,$settings,[Text.UTF8Encoding]::new($false))
}
Write-Host "独立共享 MySQL 已启动，端口 $port；数据保存在 .run/shared-mysql/data，停止程序不会清空。"
