param(
    [ValidateSet('Start','Stop','Status')][string]$Action='Start',
    [string]$BaseUrl='http://127.0.0.1:8080',
    [ValidateRange(1024,65535)][int]$Port=18090,
    [switch]$ValidateOnly
)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$root=Join-Path $projectRoot '.run/shared-site'
New-Item -ItemType Directory -Path $root -Force | Out-Null
$statePath=Join-Path $root 'access-state.json'
$accountsPath=Join-Path $root 'access.json'
$credentialsPath=Join-Path $root 'access-accounts.txt'
$executable=Join-Path $projectRoot '.tools/caddy/caddy.exe'
$origin=[Uri]$BaseUrl
if ($origin.Scheme -ne 'http' -or -not $origin.IsLoopback -or $origin.Query -or $origin.Fragment -or $origin.UserInfo -or $origin.AbsolutePath -ne '/') { throw '访问保护只允许连接本机 HTTP 根地址。' }
$record=$null;$running=$null;$unreadable=$false
if (Test-Path $statePath) {
    $record=Get-Content $statePath -Raw -Encoding UTF8 | ConvertFrom-Json
    $candidate=Get-Process -Id $record.pid -ErrorAction SilentlyContinue
    if ($candidate) {
        $details=Get-CimInstance Win32_Process -Filter "ProcessId = $($record.pid)"
        if ($details.Name -eq 'caddy.exe' -and [string]::IsNullOrEmpty($details.ExecutablePath) -and [string]$candidate.StartTime.ToUniversalTime().Ticks -eq [string]$record.startTicks) { $unreadable=$true }
        if ($details.ExecutablePath -eq $executable -and [string]$candidate.StartTime.ToUniversalTime().Ticks -eq [string]$record.startTicks) { $running=$candidate }
    }
}
if ($Action -eq 'Status') { [ordered]@{running=$(if($unreadable){$null}else{$null -ne $running});processDetailsReadable=(-not $unreadable);accountCount=3;gatewayPort=$Port;credentialsFile=$credentialsPath} | ConvertTo-Json;return }
if ($unreadable -and -not $ValidateOnly) { throw '访问网关由管理员窗口启动，请在原管理员 PowerShell 中运行命令。现有网关未停止。' }
if ($Action -eq 'Stop') { if ($running) { Stop-Process -Id $running.Id };return }
if ($running -and -not $ValidateOnly) {
    if ([Uri]$record.origin -ne $origin -or $record.port -ne $Port) { throw '保护入口正在代理另一地址，请先停止。' }
    if ($record.configVersion -eq 6) { return }
}
if (-not (Test-Path $executable)) { & (Join-Path $PSScriptRoot 'install-caddy.ps1') }
function New-AccessHash([string]$Secret) {
    $info=New-Object Diagnostics.ProcessStartInfo
    $info.FileName=$executable;$info.Arguments='hash-password --algorithm bcrypt --bcrypt-cost 12'
    $info.UseShellExecute=$false;$info.CreateNoWindow=$true;$info.RedirectStandardInput=$true;$info.RedirectStandardOutput=$true;$info.RedirectStandardError=$true
    $hashProcess=[Diagnostics.Process]::Start($info)
    # Caddy removes LF only; avoid Windows StreamWriter's CRLF entering the hash.
    $hashProcess.StandardInput.Write($Secret+"`n");$hashProcess.StandardInput.Close()
    $hash=$hashProcess.StandardOutput.ReadToEnd().Trim();$discard=$hashProcess.StandardError.ReadToEnd();$hashProcess.WaitForExit()
    if ($hashProcess.ExitCode -ne 0 -or $hash -notmatch '^\$2[aby]\$12\$[./A-Za-z0-9]{53}$') { throw '密码哈希生成失败。' }
    return $hash
}
if (-not (Test-Path $accountsPath)) {
    $bytes=New-Object byte[] 24
    $random=[Security.Cryptography.RandomNumberGenerator]::Create()
    try { $random.GetBytes($bytes) } finally { $random.Dispose() }
    $password='Campus-'+[Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+','-').Replace('/','_')+'!'
    $hashes=[ordered]@{}
    foreach ($name in @('taiyangkao','ladao','yangguoshi')) {
        $hashes[$name]=New-AccessHash $password
    }
    $accounts=[ordered]@{usernames=@('taiyangkao','ladao','yangguoshi');password=$password;hashes=$hashes;encodingVersion=2}
    [IO.File]::WriteAllText($accountsPath,($accounts | ConvertTo-Json -Depth 4),[Text.UTF8Encoding]::new($false))
    $privateText="共享测试网站账号（请只在三人之间保存）`r`n`r`n账号：taiyangkao`r`n账号：ladao`r`n账号：yangguoshi`r`n共同初始密码：$password`r`n`r`n这些密码不会放入源码包。`r`n"
    [IO.File]::WriteAllText($credentialsPath,$privateText,[Text.UTF8Encoding]::new($true))
    $password=$null
}
$accounts=Get-Content $accountsPath -Raw -Encoding UTF8 | ConvertFrom-Json
if (($accounts.usernames -join ',') -ne 'taiyangkao,ladao,yangguoshi') { throw '本机账号配置与三人名单不一致。' }
if ($accounts.encodingVersion -ne 2) {
    foreach ($name in $accounts.usernames) { $accounts.hashes.$name=New-AccessHash $accounts.password }
    $accounts | Add-Member -NotePropertyName encodingVersion -NotePropertyValue 2 -Force
    [IO.File]::WriteAllText($accountsPath,($accounts | ConvertTo-Json -Depth 4),[Text.UTF8Encoding]::new($false))
}
$storage=(Join-Path $root 'caddy-storage').Replace('\','/')
$lines=@('{','    admin off','    persist_config off','    storage file_system {',('        root "'+$storage+'"'),'    }','}',"http://:$Port {",'    bind 127.0.0.1',
    '    @dynamic {','        not path_regexp ^(/w/[a-f0-9]{32})?/(css|js|images)/','    }',
    '    header @dynamic Cache-Control "no-store"','    encode zstd gzip','    basic_auth bcrypt CampusTeam {')
foreach ($name in $accounts.usernames) {
    $hash=$accounts.hashes.$name
    if ($hash -notmatch '^\$2[aby]\$12\$[./A-Za-z0-9]{53}$') { throw '账号哈希不合法。' }
    $lines+="        $name $hash"
}
$downloads=(Join-Path $root 'downloads').Replace('\','/')
New-Item -ItemType Directory -Path $downloads -Force | Out-Null
$lines+=@('    }',
    '    @downloads path_regexp downloads ^(/w/[a-f0-9]{32})?/team-downloads(/.*)?$',
    "    forward_auth @downloads $($origin.Authority) {",'        uri {http.regexp.downloads.1}/internal/team-download-access',
    '        header_up -Authorization','        header_up -Proxy-Authorization','        header_up -Forwarded','        header_up -X-Forwarded-Prefix','        header_up X-Forwarded-Proto https','    }',
    '    @sourcePage path_regexp sourcePage ^(/w/[a-f0-9]{32})?/team-downloads/?$',
    '    handle @sourcePage {','        rewrite * /index.html',('        root * "'+$downloads+'"'),'        file_server','    }',
    '    @sourceFiles path_regexp sourceFiles ^(/w/[a-f0-9]{32})?/team-downloads/(latest\.json|[0-9a-f]{64}/campus-market-starter\.zip)$',
    '    handle @sourceFiles {','        uri strip_prefix {http.regexp.sourceFiles.1}/team-downloads',('        root * "'+$downloads+'"'),
    '        @zip path *.zip','        header @zip Content-Disposition "attachment; filename=campus-market-starter.zip"',
    '        file_server','    }',
    '    @invalidDownloads path_regexp invalidDownloads ^(/w/[a-f0-9]{32})?/team-downloads/.*$',
    '    handle @invalidDownloads {','        respond 404','    }',
    '    handle {',"        reverse_proxy $($origin.Authority) {",'            header_up -Authorization','            header_up -Proxy-Authorization','            header_up -Forwarded','            header_up -X-Forwarded-Prefix','            header_up X-Forwarded-Proto https','        }','    }','}')
$config=Join-Path $root $(if($ValidateOnly){'Caddyfile.preview'}else{'Caddyfile'})
[IO.File]::WriteAllText($config,($lines -join "`n"),[Text.UTF8Encoding]::new($false))
$run=Join-Path $root ('access-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $run -Force | Out-Null
$validationInfo=New-Object Diagnostics.ProcessStartInfo
$validationInfo.FileName=$executable;$validationInfo.Arguments='validate --config "'+$config+'" --adapter caddyfile'
$validationInfo.UseShellExecute=$false;$validationInfo.CreateNoWindow=$true;$validationInfo.RedirectStandardOutput=$true;$validationInfo.RedirectStandardError=$true
$validation=[Diagnostics.Process]::Start($validationInfo)
$validationOutput=$validation.StandardOutput.ReadToEnd();$validationError=$validation.StandardError.ReadToEnd();$validation.WaitForExit()
[IO.File]::WriteAllText((Join-Path $run 'validate.log'),$validationOutput+$validationError,[Text.UTF8Encoding]::new($false))
if ($validation.ExitCode -ne 0) { throw '访问保护配置验证失败。' }
if ($ValidateOnly) { Write-Output '账号保护与管理员下载授权配置验证通过；当前网关未重启。';return }
if ($running) { Stop-Process -Id $running.Id;$running.WaitForExit(10000) | Out-Null }
$arguments=@('run','--config',('"'+$config+'"'),'--adapter','caddyfile')
$process=Start-Process $executable -ArgumentList $arguments -WorkingDirectory $projectRoot -WindowStyle Hidden -RedirectStandardOutput (Join-Path $run 'stdout.log') -RedirectStandardError (Join-Path $run 'stderr.log') -PassThru
[ordered]@{pid=$process.Id;startTicks=[string]$process.StartTime.ToUniversalTime().Ticks;origin=$BaseUrl;port=$Port;config=$config;configVersion=6} | ConvertTo-Json | Set-Content $statePath -Encoding UTF8
Write-Host "三账号访问保护已启动；账号密码仅保存在 $credentialsPath。"
