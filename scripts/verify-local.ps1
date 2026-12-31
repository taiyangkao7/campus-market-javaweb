param(
    [Parameter(Mandatory=$true)][ValidateLength(1,40)][string]$Name,
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [switch]$Build
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$uri = [Uri]$BaseUrl
if ($uri.Scheme -notin @('http','https') -or -not $uri.IsLoopback -or $uri.Query -or $uri.UserInfo -or $uri.AbsolutePath -ne '/') {
    throw 'BaseUrl 只允许本机根地址，例如 http://127.0.0.1:8080。'
}
$reportRoot = Join-Path $projectRoot 'output/team-verification'
New-Item -ItemType Directory -Path $reportRoot -Force | Out-Null
$checks = [System.Collections.Generic.List[object]]::new()
function Add-Result([string]$Item, [bool]$Passed) { $checks.Add([ordered]@{ item = $Item; passed = $Passed }) }
$javaVersion = 'unavailable'
$mavenOverrides = @($env:MAVEN_ARGS,$env:MAVEN_OPTS) -join ' '
Add-Result 'no toolchain bypass in Maven environment' ($mavenOverrides -notmatch '-Denforcer\.skip(?:=true)?(?:\s|$)' -and $mavenOverrides -notmatch '-D(?:maven\.compiler\.release|java\.version)=(?!25(?:\s|$))\S+')
try {
    $javaExe = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { (Get-Command java -ErrorAction Stop).Source }
    $info = [System.Diagnostics.ProcessStartInfo]::new()
    $info.FileName = $javaExe
    $info.Arguments = '-version'
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardError = $true
    $process = [System.Diagnostics.Process]::Start($info)
    $javaVersion = $process.StandardError.ReadToEnd().Trim()
    $process.WaitForExit()
    Add-Result 'JDK 25 available' ($process.ExitCode -eq 0 -and $javaVersion -match 'version "25[.\"]')
} catch { Add-Result 'JDK 25 available' $false }
$baselinePath = Join-Path $projectRoot 'TEAM_BASELINE.json'
$baseline = 'not supplied; workspace verification only'
if (Test-Path -LiteralPath $baselinePath) {
    $manifest = Get-Content -LiteralPath $baselinePath -Raw -Encoding UTF8 | ConvertFrom-Json
    $baseline = (Get-FileHash -LiteralPath $baselinePath -Algorithm SHA256).Hash
    $matches = $true
    if (-not $manifest.files.'pom.xml' -or -not $manifest.files.'mvnw.cmd') { throw '基线清单缺少必要工程文件。' }
    foreach ($property in $manifest.files.PSObject.Properties) {
        $candidate = [System.IO.Path]::GetFullPath((Join-Path $projectRoot $property.Name))
        if (-not $candidate.StartsWith($projectRoot + '\', [StringComparison]::OrdinalIgnoreCase)) { throw '基线清单包含越界路径。' }
        if (-not (Test-Path -LiteralPath $candidate) -or (Get-FileHash -LiteralPath $candidate -Algorithm SHA256).Hash -ne $property.Value) { $matches = $false }
    }
    foreach ($directory in @('src','docs','scripts','database','.mvn')) {
        foreach ($file in (Get-ChildItem -LiteralPath (Join-Path $projectRoot $directory) -Recurse -File -Force)) {
            $relative = $file.FullName.Substring($projectRoot.Length + 1).Replace('\','/')
            if (-not $manifest.files.PSObject.Properties[$relative]) { $matches = $false }
        }
    }
    Add-Result 'source matches delivered baseline' $matches
}
if ($Build) {
    Push-Location -LiteralPath $projectRoot
    try {
        $buildLog = Join-Path $reportRoot 'build.log'
        $wrapperPath = Join-Path $projectRoot 'mvnw.cmd'
        if (-not (Test-Path -LiteralPath $wrapperPath -PathType Leaf)) { throw '未找到项目 Maven Wrapper。' }
        $previousAction = $ErrorActionPreference
        try {
            # Windows PowerShell 5.1 turns redirected native stderr warnings into
            # NativeCommandError records. Maven's exit code determines build success.
            $ErrorActionPreference = 'Continue'
            & $wrapperPath 'verify' *> $buildLog
            $buildExit = $LASTEXITCODE
        } finally { $ErrorActionPreference = $previousAction }
        Add-Result 'mvnw verify' ($buildExit -eq 0)
    } finally { Pop-Location }
}
function Get-Status([string]$Path) {
    $request = [System.Net.HttpWebRequest]::Create($BaseUrl.TrimEnd('/') + $Path)
    $request.AllowAutoRedirect = $false
    $request.Timeout = 10000
    try { $response = $request.GetResponse() }
    catch [System.Net.WebException] { if ($_.Exception.Response) { $response = $_.Exception.Response } else { throw } }
    try { return [int]$response.StatusCode } finally { $response.Close() }
}
try {
    $dictionaries = Invoke-RestMethod ($BaseUrl.TrimEnd('/') + '/api/public/dictionaries')
    Add-Result 'public dictionary response' ($dictionaries.code -eq 0)
    $products = Invoke-RestMethod ($BaseUrl.TrimEnd('/') + '/api/public/products')
    Add-Result 'public product pagination' ($products.code -eq 0 -and $products.data.size -eq 12)
    Add-Result 'home HTML' ((Get-Status '/') -eq 200)
    Add-Result 'anonymous center redirects to login' ((Get-Status '/user/center') -eq 302)
    Add-Result 'anonymous session is HTTP 401' ((Get-Status '/api/session') -eq 401)
    Add-Result 'unknown page is HTTP 404' ((Get-Status '/local-verification-not-found') -eq 404)
    Add-Result 'forgot-password page is public' ((Get-Status '/forgot-password') -eq 200)
    Add-Result 'anonymous security page redirects to login' ((Get-Status '/user/security') -eq 302)
} catch { Add-Result 'application reachable and responses valid' $false }
$report = [ordered]@{
    name = $Name; checkedAt = [DateTimeOffset]::Now.ToString('o'); baselineManifestSha256 = $baseline
    java = $javaVersion; baseUrl = $BaseUrl; checks = $checks.ToArray()
    result = $(if (@($checks | Where-Object { -not $_.passed }).Count -eq 0) { 'AUTOMATED_CHECKS_PASS' } else { 'FAIL' })
    pendingManual = @('MySQL version and V001-V004 plus V004_1 migration evidence','Register/login/profile/logout in own MySQL instance','Recovery code rotation/reset and rejection of old sessions','Stop/restart and verify account/profile persisted','Identify preview versus mysql profile','Attach screenshots without passwords, recovery codes or personal contacts')
}
$reportPath = Join-Path $reportRoot ('local-' + [guid]::NewGuid().ToString('N') + '.json')
$report | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $reportPath -Encoding UTF8
Write-Output "验证报告：$reportPath"
$report | ConvertTo-Json -Depth 6
if ($report.result -eq 'FAIL') { exit 1 }
