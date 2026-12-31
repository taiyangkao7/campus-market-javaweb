param(
    [ValidateSet('Start','Status','Stop')][string]$Action='Start',
    [string]$BaseUrl='http://127.0.0.1:8080',
    [ValidateRange(1024,65535)][int]$GatewayPort=18090,
    [string]$EdgeInterface='',
    [switch]$SupervisorCycle
)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'tunnel-health.ps1')
$root=Join-Path $projectRoot '.run/shared-site'
New-Item -ItemType Directory -Path $root -Force | Out-Null
$statePath=Join-Path $root 'state.json'
$settingsPath=Join-Path $root 'settings.json'
$healthPath=Join-Path $root 'health.json'
$supervisorPath=Join-Path $root 'supervisor-state.json'
$executable=Join-Path $projectRoot '.tools/cloudflared/cloudflared.exe'
$shell=Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe'
$worker=Join-Path $PSScriptRoot 'tunnel-supervisor.ps1'
$origin=[Uri]$BaseUrl
if ($origin.Scheme -ne 'http' -or -not $origin.IsLoopback -or $origin.UserInfo -or $origin.Query -or $origin.Fragment -or $origin.AbsolutePath -ne '/') { throw '只允许分享本机 HTTP 根地址。' }
$gateway='http://127.0.0.1:'+$GatewayPort

function Start-ShareSupervisor {
    $record=Read-ShareJson $supervisorPath
    $owned=Get-ShareProcess $record $shell $worker
    if ($owned.unreadable) { throw '守护进程由管理员窗口启动，请在原管理员 PowerShell 中操作。' }
    if ($owned.process) { return }
    $run=Join-Path $root ('supervisor-'+[guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $run -Force | Out-Null
    $p=Start-Process -FilePath $shell -ArgumentList @('-NoProfile','-ExecutionPolicy','Bypass','-File',('"'+$worker+'"')) -WorkingDirectory $projectRoot -WindowStyle Hidden -RedirectStandardOutput (Join-Path $run 'stdout.log') -RedirectStandardError (Join-Path $run 'stderr.log') -PassThru
    Write-ShareJson $supervisorPath ([ordered]@{pid=$p.Id;startTicks=[string]$p.StartTime.ToUniversalTime().Ticks;heartbeat=[DateTimeOffset]::UtcNow.ToString('o')})
}
function Save-TunnelLog($Record,$Log) {
    if (-not $Record) { return }
    $changed=$false
    if ($Log.url -and $Record.url -ne $Log.url) { $Record.url=$Log.url;$changed=$true }
    if ($Log.metrics -and $Record.metricsUrl -ne $Log.metrics) { $Record | Add-Member -NotePropertyName metricsUrl -NotePropertyValue $Log.metrics -Force;$changed=$true }
    if ($changed) { Write-ShareJson $statePath $Record }
}

if ($Action -eq 'Status') {
    $state=Read-ShareJson $statePath
    $settings=Read-ShareJson $settingsPath
    $network=$(if($settings){$settings.edgeInterface}else{$state.edgeInterface})
    $owned=Get-ShareProcess $state $executable
    $log=Get-ShareLog $state
    $address=Get-ShareAddress $network
    $ready=Get-ShareReady $state $log
    $connection=$(if(-not $owned.process -and -not $owned.unreadable){'stopped'}elseif($network -and -not $address){'waiting-network'}elseif([string]$state.edgeBindAddress -ne [string]$address){'address-changed'}elseif($ready){'connected'}else{$log.connection})
    # A historical log line is not sufficient evidence of a current connection.
    if (-not $ready -and $connection -eq 'connected') { $connection='reconnecting' }
    $guard=Get-ShareProcess (Read-ShareJson $supervisorPath) $shell $worker
    [ordered]@{running=$(if($owned.unreadable){$null}else{$null -ne $owned.process});processDetailsReadable=(-not $owned.unreadable);connectionState=$connection;ready=$ready;url=$log.url;origin=$(if($state){$state.origin}else{$BaseUrl});edgeInterface=$network;boundAddress=$state.edgeBindAddress;currentAddress=$address;supervisorRunning=$(if($guard.unreadable){$null}else{$null -ne $guard.process});health=(Read-ShareJson $healthPath)} | ConvertTo-Json -Depth 5
    return
}

# The command and supervisor may never replace a tunnel at the same time.
$lock=$null
try {
    try { $lock=[IO.File]::Open((Join-Path $root 'share-command.lock'),[IO.FileMode]::OpenOrCreate,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None) }
    catch [IO.IOException] { if ($SupervisorCycle) { return };throw '分享命令正在执行，请稍后再试。' }
    $state=Read-ShareJson $statePath
    $settings=Read-ShareJson $settingsPath
    $owned=Get-ShareProcess $state $executable
    $guard=Get-ShareProcess (Read-ShareJson $supervisorPath) $shell $worker
    if ($owned.unreadable -or ($guard.unreadable -and -not $SupervisorCycle)) { throw '当前分享进程由管理员窗口启动，请在原管理员 PowerShell 中执行本命令。现有进程未停止。' }
    if ($Action -eq 'Stop') {
        Write-ShareJson $settingsPath ([ordered]@{enabled=$false;origin=$BaseUrl;gatewayPort=$GatewayPort;edgeInterface=$(if($settings){$settings.edgeInterface}else{$state.edgeInterface})})
        if ($guard.process) { Stop-Process -Id $guard.process.Id }
        if ($owned.process) { Stop-Process -Id $owned.process.Id }
        & (Join-Path $PSScriptRoot 'shared-access.ps1') -Action Stop
        Write-Host '已停止分享和连接守护；网站与数据库保留。'
        return
    }
    if (-not $PSBoundParameters.ContainsKey('EdgeInterface')) { $EdgeInterface=$(if($settings){$settings.edgeInterface}else{$state.edgeInterface}) }
    if ($owned.process -and ([Uri]$state.origin -ne $origin -or $state.gateway -ne $gateway -or $state.access -ne 'three accounts')) { throw '现有连接代理另一地址或未使用三账号保护，请先停止分享。' }
    Write-ShareJson $settingsPath ([ordered]@{enabled=$true;origin=$BaseUrl;gatewayPort=$GatewayPort;edgeInterface=$EdgeInterface})
    $health=Read-ShareJson $healthPath
    if (-not $health) { $health=[pscustomobject]@{unhealthySince=$null;nextRetryAt=$null;restartCount=0;lastPublicCheckedAt=$null;publicStatus=0;lastAction='';lastCheckedAt=$null} }
    $now=[DateTimeOffset]::UtcNow
    $address=Get-ShareAddress $EdgeInterface
    $log=Get-ShareLog $state
    Save-TunnelLog $state $log
    $ready=Get-ShareReady $state $log
    if ($ready -and $log.url -and (-not $health.lastPublicCheckedAt -or ($now-[DateTimeOffset]::Parse($health.lastPublicCheckedAt)).TotalSeconds -ge 30)) {
        $public=Get-ShareHttp ($log.url+'/login') 4000
        $health.lastPublicCheckedAt=$now.ToString('o')
        $health.publicStatus=$public.status
        if ($public.status -eq 401 -and $public.challenge -like 'Basic*CampusTeam*') { Update-ShareUrl $root $log.url }
    }
    # A client-side timeout does not prove the tunnel is broken. Avoid needless URL churn.
    $publicFailed=$health.lastPublicCheckedAt -and $health.publicStatus -eq 530
    $healthy=$ready -and -not $publicFailed
    if ($healthy) { $health.unhealthySince=$null;$health.nextRetryAt=$null;$health.restartCount=0 }
    elseif (-not $health.unhealthySince) { $health.unhealthySince=$now.ToString('o') }
    $unhealthySeconds=$(if($health.unhealthySince){($now-[DateTimeOffset]::Parse($health.unhealthySince)).TotalSeconds}else{0})
    $retryAfter=$(if($health.nextRetryAt){([DateTimeOffset]::Parse($health.nextRetryAt)-$now).TotalSeconds}else{0})
    $decision=Get-ShareDecision $state ($null -ne $owned.process) $healthy $EdgeInterface $address $log.connection $unhealthySeconds $retryAfter
    # Changing the requested interface is also a reason to replace our own connector.
    if ($owned.process -and $state.edgeInterface -ne $EdgeInterface -and $decision -ne 'wait-network') { $decision='restart-address' }
    $site=Get-ShareHttp ($BaseUrl.TrimEnd('/')+'/login')
    $gate=Get-ShareHttp ($gateway+'/login')
    if ($site.status -ne 200) { $decision='wait-site' }
    elseif ($gate.status -eq 0) {
        & (Join-Path $PSScriptRoot 'shared-access.ps1') -Action Start -BaseUrl $BaseUrl -Port $GatewayPort | Out-Host
        $gate=Get-ShareHttp ($gateway+'/login')
    }
    if ($site.status -eq 200 -and ($gate.status -ne 401 -or $gate.challenge -notlike 'Basic*CampusTeam*')) {
        # Fail closed if the local gateway ever stops enforcing authentication.
        if ($owned.process) { Stop-Process -Id $owned.process.Id }
        $decision='blocked-gateway'
    }
    if ($decision -like 'restart-*' -or $decision -eq 'start') {
        if ($owned.process) { Stop-Process -Id $owned.process.Id;$owned.process.WaitForExit(5000) | Out-Null }
        if (-not (Test-Path -LiteralPath $executable)) { & (Join-Path $PSScriptRoot 'install-cloudflared.ps1') }
        $run=Join-Path $root ([guid]::NewGuid().ToString('N'))
        New-Item -ItemType Directory -Path $run -Force | Out-Null
        $stderr=Join-Path $run 'tunnel.log'
        $arguments=@('tunnel','--no-autoupdate','--protocol','http2','--edge-ip-version','4','--metrics','127.0.0.1:0','--url',$gateway,'--loglevel','info')
        if ($address) { $arguments+=@('--edge-bind-address',$address) }
        $process=Start-Process -FilePath $executable -ArgumentList $arguments -WorkingDirectory $projectRoot -WindowStyle Hidden -RedirectStandardOutput (Join-Path $run 'stdout.log') -RedirectStandardError $stderr -PassThru
        $state=[pscustomobject]@{pid=$process.Id;startTicks=[string]$process.StartTime.ToUniversalTime().Ticks;origin=$BaseUrl;gateway=$gateway;url='';log=$stderr;metricsUrl='';createdAt=$now.ToString('o');access='three accounts';edgeInterface=$EdgeInterface;edgeBindAddress=$address;ephemeralData=$false}
        Write-ShareJson $statePath $state
        $health.restartCount=[int]$health.restartCount+1
        $delay=[Math]::Min(300,30*[Math]::Pow(2,[Math]::Min(4,$health.restartCount-1)))
        $health.nextRetryAt=$now.AddSeconds($delay).ToString('o')
        $health.unhealthySince=$now.ToString('o')
        $health.lastPublicCheckedAt=$null;$health.publicStatus=0
        if (-not $SupervisorCycle) {
            for ($attempt=0;$attempt -lt 45;$attempt++) {
                if ($process.HasExited) { break }
                $log=Get-ShareLog $state
                Save-TunnelLog $state $log
                if (Get-ShareReady $state $log) { break }
                Start-Sleep -Milliseconds 500
            }
        }
    }
    $health.lastCheckedAt=[DateTimeOffset]::UtcNow.ToString('o')
    $health.lastAction=$decision
    Write-ShareJson $healthPath $health
    if (-not $SupervisorCycle) {
        Start-ShareSupervisor
        $log=Get-ShareLog $state
        Save-TunnelLog $state $log
        if ((Get-ShareReady $state $log) -and $log.url) {
            $public=Get-ShareHttp ($log.url+'/login') 4000
            if ($public.status -eq 401 -and $public.challenge -like 'Basic*CampusTeam*') {
                Update-ShareUrl $root $log.url
                Write-Host "共享已验证，组员登录后访问：$($log.url)"
                Write-Host '连接守护已启用；切换网络后会重新读取地址，重建时请以 current-url.txt 中的新网址为准。'
                return
            }
        }
        Write-Warning "共享尚未通过连接检查（$decision）；守护进程会等待网络并重试。请勿使用旧网址，运行 -Action Status 查看。"
    }
} finally { if ($lock) { $lock.Dispose() } }
