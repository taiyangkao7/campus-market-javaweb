# Shared by the command and its project-local supervisor. Windows PowerShell 5.1.
function Read-ShareJson([string]$Path) {
    if (Test-Path -LiteralPath $Path) { return Get-Content -LiteralPath $Path -Raw -Encoding UTF8 | ConvertFrom-Json }
    return $null
}
function Write-ShareJson([string]$Path,$Value) {
    $temporary=Join-Path (Split-Path -Parent $Path) ([guid]::NewGuid().ToString('N')+'.tmp')
    [IO.File]::WriteAllText($temporary,($Value | ConvertTo-Json -Depth 6),[Text.UTF8Encoding]::new($false))
    if (Test-Path -LiteralPath $Path) { [IO.File]::Replace($temporary,$Path,[NullString]::Value) }
    else { [IO.File]::Move($temporary,$Path) }
}
function Get-ShareProcess($Record,[string]$Executable,[string]$Marker='') {
    if (-not $Record) { return [pscustomobject]@{process=$null;unreadable=$false} }
    $candidate=Get-Process -Id $Record.pid -ErrorAction SilentlyContinue
    if (-not $candidate -or [string]$candidate.StartTime.ToUniversalTime().Ticks -ne [string]$Record.startTicks) { return [pscustomobject]@{process=$null;unreadable=$false} }
    $details=Get-CimInstance Win32_Process -Filter "ProcessId = $($Record.pid)"
    $expectedName=Split-Path -Leaf $Executable
    if ($details.Name -eq $expectedName -and [string]::IsNullOrEmpty($details.ExecutablePath)) { return [pscustomobject]@{process=$null;unreadable=$true} }
    $owned=$details.ExecutablePath -eq $Executable -and ([string]::IsNullOrEmpty($Marker) -or $details.CommandLine.Contains($Marker))
    return [pscustomobject]@{process=$(if($owned){$candidate}else{$null});unreadable=$false}
}
function Get-ShareAddress([string]$Interface) {
    if ([string]::IsNullOrWhiteSpace($Interface)) { return '' }
    $address=Get-NetIPAddress -InterfaceAlias $Interface -AddressFamily IPv4 -ErrorAction SilentlyContinue |
        Where-Object { $_.AddressState -eq 'Preferred' -and $_.IPAddress -notlike '169.254.*' } | Select-Object -First 1
    if ($address) { return $address.IPAddress }
    return $null
}
function Get-ShareHttp([string]$Url,[int]$TimeoutMs=1800) {
    $response=$null
    try {
        $request=[Net.HttpWebRequest]::Create($Url)
        $request.Timeout=$TimeoutMs;$request.ReadWriteTimeout=$TimeoutMs;$request.AllowAutoRedirect=$false
        $request.Proxy=$null
        try { $response=$request.GetResponse() } catch [Net.WebException] { $response=$_.Exception.Response }
        if ($response) { return [pscustomobject]@{status=[int]$response.StatusCode;challenge=$response.Headers['WWW-Authenticate']} }
    } catch { }
    finally { if ($response) { $response.Close() } }
    return [pscustomobject]@{status=0;challenge=''}
}
function Get-ShareLog($Record) {
    $result=[ordered]@{connection='unknown';url='';metrics=''}
    if (-not $Record -or -not (Test-Path -LiteralPath $Record.log)) { return [pscustomobject]$result }
    # Tail bounds work even after several days of retries.
    $log=(Get-Content -LiteralPath $Record.log -Tail 500 -Encoding UTF8) -join "`n"
    if ($Record.url) { $result.url=$Record.url }
    if ($Record.metricsUrl) { $result.metrics=$Record.metricsUrl }
    if ($log -match 'https://[a-z0-9-]+\.trycloudflare\.com') { $result.url=$Matches[0] }
    if ($log -match 'Starting metrics server on (127\.0\.0\.1:\d+)/metrics') { $result.metrics='http://'+$Matches[1] }
    $registered=$log.LastIndexOf('Registered tunnel connection')
    if ($log.LastIndexOf('Unauthorized: Tunnel not found') -gt $registered) { $result.connection='expired' }
    elseif ($registered -lt 0) { $result.connection=$(if($log.Contains('Unable to establish connection with Cloudflare edge')){'network-error'}else{'connecting'}) }
    elseif ([Math]::Max($log.LastIndexOf('Connection terminated'),$log.LastIndexOf('Lost connection with the edge')) -gt $registered) { $result.connection='reconnecting' }
    else { $result.connection='connected' }
    return [pscustomobject]$result
}
function Get-ShareReady($Record,$Log) {
    if (-not $Record -or $Log.metrics -notmatch '^http://127\.0\.0\.1:[0-9]+$') { return $false }
    return (Get-ShareHttp ($Log.metrics+'/ready') 1000).status -eq 200
}
function Get-ShareDecision($Record,[bool]$Alive,[bool]$Ready,[string]$Interface,[AllowNull()][string]$Address,[string]$Connection,[double]$UnhealthySeconds,[double]$RetryAfterSeconds) {
    if ($Interface -and [string]::IsNullOrWhiteSpace($Address)) { return 'wait-network' }
    if (-not $Alive) {
        if ($RetryAfterSeconds -gt 0) { return 'cooldown' }
        return 'start'
    }
    if ($Alive -and [string]$Record.edgeBindAddress -ne [string]$Address) {
        if ($RetryAfterSeconds -gt 0) { return 'cooldown' }
        return 'restart-address'
    }
    if ($Ready) { return 'keep' }
    if ($RetryAfterSeconds -gt 0) { return 'cooldown' }
    if ($Connection -eq 'expired') { return 'restart-expired' }
    if ($UnhealthySeconds -ge 90) { return 'restart-unhealthy' }
    return 'wait-reconnect'
}
function Update-ShareUrl([string]$Root,[string]$Url) {
    if ($Url -notmatch '^https://[a-z0-9-]+\.trycloudflare\.com$') { throw 'Unexpected share URL' }
    foreach ($name in @('taiyangkao','ladao','yangguoshi')) {
        $path=Join-Path $Root ('accounts/'+$name+'.txt')
        if (Test-Path -LiteralPath $path) {
            $content=[IO.File]::ReadAllText($path)
            $content=[regex]::Replace($content,'https://[a-z0-9-]+\.trycloudflare\.com',$Url)
            [IO.File]::WriteAllText($path,$content,[Text.UTF8Encoding]::new($true))
        }
    }
    [IO.File]::WriteAllText((Join-Path $Root 'current-url.txt'),$Url+"`r`n",[Text.UTF8Encoding]::new($false))
}
