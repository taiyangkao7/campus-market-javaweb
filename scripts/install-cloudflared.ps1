param()
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$toolRoot=Join-Path $projectRoot '.tools/cloudflared'
New-Item -ItemType Directory -Path $toolRoot -Force | Out-Null
$release=Invoke-RestMethod 'https://api.github.com/repos/cloudflare/cloudflared/releases/latest' -Headers @{'User-Agent'='campus-market-setup'} -TimeoutSec 30
$asset=$release.assets | Where-Object name -eq 'cloudflared-windows-amd64.exe' | Select-Object -First 1
if (-not $asset -or $asset.digest -notmatch '^sha256:[a-fA-F0-9]{64}$' -or $asset.browser_download_url -notlike 'https://github.com/cloudflare/cloudflared/releases/download/*') { throw '官方发布信息或 SHA256 不完整，未安装。' }
$temporary=Join-Path $toolRoot ('download-'+[guid]::NewGuid().ToString('N')+'.exe')
Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $temporary -TimeoutSec 120 -UseBasicParsing
$hash=(Get-FileHash -LiteralPath $temporary -Algorithm SHA256).Hash
if ($hash -ne $asset.digest.Substring(7)) { Remove-Item -LiteralPath $temporary; throw '官方程序校验失败，未安装。' }
$destination=Join-Path $toolRoot 'cloudflared.exe'
Move-Item -LiteralPath $temporary -Destination $destination -Force
[ordered]@{version=$release.tag_name;downloadUrl=$asset.browser_download_url;digest=$asset.digest;sha256Verified=$true} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $toolRoot 'download-metadata.json') -Encoding UTF8
Write-Host "Cloudflare 官方程序安装完成：$($release.tag_name)"
