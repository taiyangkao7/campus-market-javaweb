. (Join-Path (Split-Path -Parent $PSScriptRoot) 'tunnel-health.ps1')

Describe 'Shared tunnel recovery policy' {
    $record=[pscustomobject]@{edgeBindAddress='10.0.0.10'}
    It 'replaces an owned connector after DHCP changes the address' {
        Get-ShareDecision $record $true $false 'WLAN' '10.0.0.20' 'reconnecting' 5 0 | Should Be 'restart-address'
    }
    It 'never keeps a connector pinned to an address which disappeared even if an old ready probe succeeded' {
        Get-ShareDecision $record $true $true 'WLAN' '10.0.0.20' 'connected' 0 0 | Should Be 'restart-address'
    }
    It 'waits during a Wi-Fi disconnect instead of creating unusable public URLs' {
        Get-ShareDecision $record $true $false 'WLAN' $null 'reconnecting' 180 0 | Should Be 'wait-network'
    }
    It 'preserves a healthy connector and its existing URL' {
        Get-ShareDecision $record $true $true 'WLAN' '10.0.0.10' 'connected' 0 0 | Should Be 'keep'
    }
    It 'treats an absent bind address as the default route' {
        Get-ShareDecision ([pscustomobject]@{edgeBindAddress=$null}) $true $true '' '' 'connected' 0 0 | Should Be 'keep'
    }
    It 'lets cloudflared reconnect after a brief network interruption' {
        Get-ShareDecision $record $true $false 'WLAN' '10.0.0.10' 'reconnecting' 20 0 | Should Be 'wait-reconnect'
    }
    It 'replaces a connector after a persistent failed ready check' {
        Get-ShareDecision $record $true $false 'WLAN' '10.0.0.10' 'reconnecting' 91 0 | Should Be 'restart-unhealthy'
    }
    It 'recovers a connector which exited unexpectedly' {
        Get-ShareDecision $record $false $false 'WLAN' '10.0.0.10' 'unknown' 0 0 | Should Be 'start'
    }
    It 'does not mistake a reused metrics port for a living connector' {
        Get-ShareDecision $record $false $true 'WLAN' '10.0.0.10' 'connected' 0 0 | Should Be 'start'
    }
    It 'backs off after a failed start instead of restarting every cycle' {
        Get-ShareDecision $record $false $false 'WLAN' '10.0.0.10' 'unknown' 100 20 | Should Be 'cooldown'
    }
    It 'also backs off if the wireless address keeps changing' {
        Get-ShareDecision $record $true $false 'WLAN' '10.0.0.20' 'reconnecting' 5 20 | Should Be 'cooldown'
    }
    It 'recreates a quick tunnel explicitly expired by Cloudflare' {
        Get-ShareDecision $record $true $false 'WLAN' '10.0.0.10' 'expired' 5 0 | Should Be 'restart-expired'
    }
}

Describe 'Current identity and readiness checks' {
    It 'reads the current wireless address on every call' {
        Mock Get-NetIPAddress { [pscustomobject]@{AddressState='Preferred';IPAddress=$script:testAddress} }
        $script:testAddress='10.0.0.10'
        Get-ShareAddress 'WLAN' | Should Be '10.0.0.10'
        $script:testAddress='10.0.0.20'
        Get-ShareAddress 'WLAN' | Should Be '10.0.0.20'
    }
    It 'does not infer health from an old Registered log message' {
        Mock Get-ShareHttp { [pscustomobject]@{status=503;challenge=''} }
        Get-ShareReady ([pscustomobject]@{pid=1}) ([pscustomobject]@{metrics='http://127.0.0.1:20241';connection='connected'}) | Should Be $false
    }
    It 'accepts an actual successful local readiness check' {
        Mock Get-ShareHttp { [pscustomobject]@{status=200;challenge=''} }
        Get-ShareReady ([pscustomobject]@{pid=1}) ([pscustomobject]@{metrics='http://127.0.0.1:20241'}) | Should Be $true
    }
    It 'cannot be redirected by a metrics URL outside loopback' {
        Mock Get-ShareHttp { throw 'An external request must not occur' }
        Get-ShareReady ([pscustomobject]@{pid=1}) ([pscustomobject]@{metrics='https://example.com'}) | Should Be $false
    }
    It 'rejects a reused PID with a different process start time' {
        $me=Get-Process -Id $PID
        $record=[pscustomobject]@{pid=$PID;startTicks='1'}
        (Get-ShareProcess $record $me.Path).process | Should Be $null
    }
    It 'recognizes the expected path and start time before permitting process control' {
        $me=Get-Process -Id $PID
        $record=[pscustomobject]@{pid=$PID;startTicks=[string]$me.StartTime.ToUniversalTime().Ticks}
        (Get-ShareProcess $record $me.Path).process.Id | Should Be $PID
    }
    It 'keeps a permission limitation separate from a stopped process' {
        $me=Get-Process -Id $PID
        Mock Get-CimInstance { [pscustomobject]@{Name='powershell.exe';ExecutablePath=$null;CommandLine=$null} }
        $record=[pscustomobject]@{pid=$PID;startTicks=[string]$me.StartTime.ToUniversalTime().Ticks}
        (Get-ShareProcess $record $me.Path).unreadable | Should Be $true
    }
}
