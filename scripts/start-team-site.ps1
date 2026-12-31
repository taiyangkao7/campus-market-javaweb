param(
    [ValidateSet('Start','Status','Stop')][string]$Action='Start',
    [ValidateRange(1024,65535)][int]$Port=8080,
    [switch]$Publish,
    [switch]$NoShare,
    [switch]$StopDatabase
)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $projectRoot
$root=Join-Path $projectRoot '.run/team-site'
New-Item -ItemType Directory -Path $root -Force | Out-Null
$statePath=Join-Path $root 'state.json'
$record=$null;$running=$null;$unreadable=$false
if (Test-Path $statePath) {
    $record=Get-Content $statePath -Raw -Encoding UTF8 | ConvertFrom-Json
    $candidate=Get-Process -Id $record.pid -ErrorAction SilentlyContinue
    if ($candidate) {
        $details=Get-CimInstance Win32_Process -Filter "ProcessId = $($record.pid)"
        if ($details.Name -eq 'java.exe' -and [string]$candidate.StartTime.ToUniversalTime().Ticks -eq [string]$record.startTicks) {
            if ([string]::IsNullOrEmpty($details.CommandLine)) { $unreadable=$true }
            elseif ($details.CommandLine.Contains($record.jar)) { $running=$candidate }
        }
    }
}
if ($Action -eq 'Status') {
    [ordered]@{running=$(if($unreadable){$null}else{$null -ne $running});processDetailsReadable=(-not $unreadable);profile='mysql';port=$(if($record){$record.port}else{$Port})} | ConvertTo-Json
    & (Join-Path $PSScriptRoot 'share-site.ps1') -Action Status
    return
}
if ($unreadable) { throw '当前网站由更高权限的 PowerShell 启动，无法核对进程；请在原来的管理员 PowerShell 中执行此命令。现有网站未停止。' }
if ($Action -eq 'Stop') {
    & (Join-Path $PSScriptRoot 'share-site.ps1') -Action Stop
    if ($running) { Stop-Process -Id $running.Id }
    if ($StopDatabase) { & (Join-Path $PSScriptRoot 'shared-mysql.ps1') -Action Stop }
    return
}
if ($running -and -not $Publish) {
    if ($record.port -ne $Port) { throw '本项目已在其他端口运行，请先停止或使用原端口。' }
    if (-not $NoShare) { & (Join-Path $PSScriptRoot 'share-site.ps1') -BaseUrl "http://127.0.0.1:$Port" }
    return
}
if ($Publish) {
    & (Join-Path $projectRoot 'mvnw.cmd') verify
    if ($LASTEXITCODE -ne 0) { throw '构建失败，原网站继续运行，未发布。' }
}
. (Join-Path $PSScriptRoot 'build-evidence.ps1')
$build=Get-VerifiedBuild $projectRoot
& (Join-Path $PSScriptRoot 'shared-mysql.ps1') -Action Start
$localEnv=Join-Path $projectRoot '.env.local'
foreach ($line in Get-Content $localEnv -Encoding UTF8) {
    if ($line -match '^\s*(#|$)') { continue }
    if ($line -notmatch '^([A-Z][A-Z0-9_]*)=(.*)$') { throw '本地配置必须使用 KEY=value。' }
    [Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')
}
if ([string]::IsNullOrWhiteSpace($env:DB_PASSWORD)) { throw '没有 MySQL 应用凭据。' }
$listeners=[Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
if (@($listeners | Where-Object Port -eq $Port).Count -gt 0 -and (-not $running -or $record.port -ne $Port)) { throw '目标端口被其他进程占用，未停止该进程。' }
$releaseRoot=Join-Path $root ('runtime-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $releaseRoot -Force | Out-Null
$jar=Join-Path $releaseRoot 'campus-market.jar'
Copy-Item -LiteralPath $build.jar -Destination $jar
if ($running) { Stop-Process -Id $running.Id;$running.WaitForExit(10000) | Out-Null }
$java=if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { (Get-Command java -ErrorAction Stop).Source }
$sockets=Join-Path $projectRoot '.run/sockets'
New-Item -ItemType Directory -Path $sockets -Force | Out-Null
$arguments=@(('"-Djdk.net.unixdomain.tmpdir='+$sockets+'"'),'-jar',('"'+$jar+'"'),'--spring.profiles.active=mysql',"--server.port=$Port",'--server.address=127.0.0.1','--server.forward-headers-strategy=framework','--server.servlet.session.cookie.secure=true','--app.team-downloads.enabled=true')
$process=Start-Process $java -ArgumentList $arguments -WorkingDirectory $projectRoot -WindowStyle Hidden -RedirectStandardOutput (Join-Path $releaseRoot 'stdout.log') -RedirectStandardError (Join-Path $releaseRoot 'stderr.log') -PassThru
[ordered]@{pid=$process.Id;startTicks=[string]$process.StartTime.ToUniversalTime().Ticks;jar=$jar;port=$Port;profile='mysql';jarSha256=$build.sha256} | ConvertTo-Json | Set-Content $statePath -Encoding UTF8
$ready=$false
for ($attempt=0;$attempt -lt 40;$attempt++) {
    if ($process.HasExited) { throw "网站启动失败，诊断保存在 $releaseRoot。" }
    try { $response=Invoke-WebRequest "http://127.0.0.1:$Port/login" -UseBasicParsing -TimeoutSec 2;if ($response.StatusCode -eq 200) { $ready=$true;break } } catch { }
    Start-Sleep -Milliseconds 300
}
if (-not $ready) { throw '网站尚未就绪，请检查启动日志。' }
Write-Host "共享网站已在 MySQL 模式运行：http://127.0.0.1:$Port/；账号与数据会保留。"
& (Join-Path $PSScriptRoot 'publish-source-download.ps1') | Out-Host
if (-not $NoShare) { & (Join-Path $PSScriptRoot 'share-site.ps1') -BaseUrl "http://127.0.0.1:$Port" }
