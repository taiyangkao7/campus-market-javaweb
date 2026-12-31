param()
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$toolRoot=Join-Path $projectRoot '.tools/caddy'
New-Item -ItemType Directory -Path $toolRoot -Force | Out-Null
$release=Invoke-RestMethod 'https://api.github.com/repos/caddyserver/caddy/releases/latest' -Headers @{'User-Agent'='campus-market-setup'} -TimeoutSec 30
$asset=$release.assets | Where-Object name -match '^caddy_[0-9.]+_windows_amd64\.zip$' | Select-Object -First 1
if (-not $asset -or $asset.digest -notmatch '^sha256:[a-fA-F0-9]{64}$' -or $asset.browser_download_url -notlike 'https://github.com/caddyserver/caddy/releases/download/*') { throw '官方发布或校验信息不完整。' }
$temporary=Join-Path $toolRoot ('download-'+[guid]::NewGuid().ToString('N')+'.zip')
Invoke-WebRequest $asset.browser_download_url -OutFile $temporary -UseBasicParsing -TimeoutSec 120
if ((Get-FileHash $temporary -Algorithm SHA256).Hash -ne $asset.digest.Substring(7)) { Remove-Item -LiteralPath $temporary; throw '官方文件 SHA256 校验失败。' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip=[IO.Compression.ZipFile]::OpenRead($temporary)
try { $entry=$zip.GetEntry('caddy.exe');if (-not $entry) { throw '官方程序缺失。' };[IO.Compression.ZipFileExtensions]::ExtractToFile($entry,(Join-Path $toolRoot 'caddy.exe'),$true) } finally { $zip.Dispose() }
Remove-Item -LiteralPath $temporary
Write-Host "Caddy 官方客户端安装完成：$($release.tag_name)"
