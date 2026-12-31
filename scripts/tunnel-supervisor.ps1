$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$root=Join-Path $projectRoot '.run/shared-site'
. (Join-Path $PSScriptRoot 'tunnel-health.ps1')
$settingsPath=Join-Path $root 'settings.json'
$statePath=Join-Path $root 'supervisor-state.json'
$logPath=Join-Path $root 'supervisor.log'
# Parent publishes our identity before the first cycle.
Start-Sleep -Milliseconds 500
$lastMessage=''
while ($true) {
    $identity=Read-ShareJson $statePath
    if (-not $identity -or $identity.pid -ne $PID) { break }
    $settings=Read-ShareJson $settingsPath
    if (-not $settings -or -not $settings.enabled) { break }
    try {
        & (Join-Path $PSScriptRoot 'share-site.ps1') -BaseUrl $settings.origin -GatewayPort $settings.gatewayPort -EdgeInterface $settings.edgeInterface -SupervisorCycle
        $message='cycle complete'
    } catch { $message=$_.Exception.Message }
    if ($message -ne $lastMessage) {
        if ((Test-Path -LiteralPath $logPath) -and (Get-Item -LiteralPath $logPath).Length -gt 1MB) { [IO.File]::WriteAllText($logPath,'') }
        [IO.File]::AppendAllText($logPath,([DateTimeOffset]::Now.ToString('o')+' '+$message+"`r`n"),[Text.UTF8Encoding]::new($false))
        $lastMessage=$message
    }
    $identity=Read-ShareJson $statePath
    if (-not $identity -or $identity.pid -ne $PID) { break }
    $identity | Add-Member -NotePropertyName heartbeat -NotePropertyValue ([DateTimeOffset]::UtcNow.ToString('o')) -Force
    Write-ShareJson $statePath $identity
    Start-Sleep -Seconds 10
}
