param(
    [ValidateSet('Start','Status','Stop')][string]$Action='Start',
    [string]$BaseUrl='http://127.0.0.1:8080',
    [ValidateRange(1024,65535)][int]$GatewayPort=18090,
    [string]$EdgeInterface='',
    [switch]$SupervisorCycle
)
$ErrorActionPreference='Stop'
& (Join-Path $PSScriptRoot 'share-site-core.ps1') @PSBoundParameters
