param()
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'build-evidence.ps1')
$temporary = Join-Path ([IO.Path]::GetTempPath()) ('campus-build-guard-' + [guid]::NewGuid().ToString('N'))
$script:checks = 0

# Synthetic reports exercise the guard only. A real verify/package run is required separately.
function New-Fixture([string]$Name = 'com.campus.market.ReviewEntryMySqlIntegrationTest', [string]$Property = 'review.entries.mysql') {
    $root = Join-Path $temporary ([guid]::NewGuid().ToString('N'))
    foreach ($relative in @('src/main', 'src/test/java', 'target/surefire-reports')) {
        New-Item -ItemType Directory -Path (Join-Path $root $relative) -Force | Out-Null
    }
    [IO.File]::WriteAllText((Join-Path $root 'pom.xml'), '<project/>')
    [IO.File]::WriteAllText((Join-Path $root 'src/main/fixture.txt'), 'synthetic production input')
    [IO.File]::WriteAllText((Join-Path $root 'src/test/java/PassedTest.java'), 'class PassedTest {}')
    $simple = $Name.Split('.')[-1]
    [IO.File]::WriteAllText((Join-Path $root ('src/test/java/' + $simple + '.java')), ('class ' + $simple + ' {}'))
    $passed = '<testsuite name="com.campus.market.PassedTest" tests="1" failures="0" errors="0" skipped="0"><testcase name="passed"/></testsuite>'
    [IO.File]::WriteAllText((Join-Path $root 'target/surefire-reports/TEST-passed.xml'), $passed)
    $reason = "System property [$Property] does not exist"
    $optional = '<testsuite name="' + $Name + '" tests="2" failures="0" errors="0" skipped="2"><testcase name="one"><skipped message="' + $reason + '"/></testcase><testcase name="two"><skipped message="' + $reason + '"/></testcase></testsuite>'
    [IO.File]::WriteAllText((Join-Path $root 'target/surefire-reports/TEST-optional.xml'), $optional)
    [IO.File]::WriteAllText((Join-Path $root 'target/campus-market-0.1.0-SNAPSHOT.jar'), 'synthetic JAR placeholder, not an application')
    foreach ($file in Get-ChildItem -LiteralPath $root -Recurse -File) {
        $old = if ($file.FullName -match '[\\/]target[\\/]') { -1 } else { -5 }
        [IO.File]::SetLastWriteTimeUtc($file.FullName, [datetime]::UtcNow.AddMinutes($old))
    }
    return $root
}
function Expect-Rejected([string]$Root, [string]$Label) {
    $rejected = $false
    try { Get-VerifiedBuild $Root | Out-Null } catch { $rejected = $true }
    if (-not $rejected) { throw "Guard accepted invalid build: $Label" }
    $script:checks++
    Write-Host "PASS: $Label"
}
function Change-Report([string]$Root, [string]$File, [string]$Before, [string]$After) {
    $path = Join-Path $Root ('target/surefire-reports/' + $File)
    $text = [IO.File]::ReadAllText($path)
    if (-not $text.Contains($Before)) { throw 'Invalid test fixture replacement.' }
    [IO.File]::WriteAllText($path, $text.Replace($Before, $After))
}

try {
    # Fail this check whenever a future conditional MySQL class is added without registration.
    $sourceTests = Join-Path (Split-Path -Parent $PSScriptRoot) 'src/test/java'
    $registered = 0
    foreach ($file in Get-ChildItem -LiteralPath $sourceTests -Recurse -Filter '*Test.java' -File) {
        $text = [IO.File]::ReadAllText($file.FullName)
        $annotation = [regex]::Match($text, '@EnabledIfSystemProperty\(\s*named\s*=\s*"([^"]+)"')
        if (-not $annotation.Success) { continue }
        $package = [regex]::Match($text, 'package\s+([A-Za-z0-9_.]+)\s*;').Groups[1].Value
        $name = $package + '.' + $file.BaseName
        $property = $annotation.Groups[1].Value
        $fixture = New-Fixture $name $property
        $result = Get-VerifiedBuild $fixture
        if ($result.tests -ne 1 -or $result.skipped -ne 2 -or $result.totalTests -ne 3 -or
            $result.skippedSuites[0].property -cne $property) { throw 'Skipped tests must remain reported as skipped.' }
        $registered++; $script:checks++
        Write-Host "PASS: exact optional class/property registration: $name"
    }
    if ($registered -lt 1) { throw 'No conditional MySQL source suites were checked.' }

    $fixture = New-Fixture 'com.campus.market.UnknownMySqlTest' 'unknown.mysql'
    Expect-Rejected $fixture 'unregistered optional suite'

    $fixture = New-Fixture
    Change-Report $fixture 'TEST-optional.xml' 'System property [review.entries.mysql] does not exist' 'Disabled by developer'
    Expect-Rejected $fixture 'manual Disabled skip'

    $fixture = New-Fixture
    Change-Report $fixture 'TEST-optional.xml' 'skipped="2"' 'skipped="1"'
    Expect-Rejected $fixture 'partial optional suite skip'

    $fixture = New-Fixture
    Change-Report $fixture 'TEST-passed.xml' 'failures="0"' 'failures="1"'
    Expect-Rejected $fixture 'failed test report'

    $fixture = New-Fixture
    Change-Report $fixture 'TEST-passed.xml' 'errors="0"' 'errors="1"'
    Expect-Rejected $fixture 'test execution error'

    $fixture = New-Fixture
    Change-Report $fixture 'TEST-passed.xml' 'tests="1"' 'tests="0"'
    Expect-Rejected $fixture 'empty test suite'

    $fixture = New-Fixture
    Remove-Item -LiteralPath (Join-Path $fixture 'target/surefire-reports/TEST-optional.xml')
    Expect-Rejected $fixture 'missing source suite report'

    $fixture = New-Fixture
    [IO.File]::SetLastWriteTimeUtc((Join-Path $fixture 'target/surefire-reports/TEST-passed.xml'), [datetime]::UtcNow.AddMinutes(-10))
    Expect-Rejected $fixture 'stale test report'

    $fixture = New-Fixture
    [IO.File]::SetLastWriteTimeUtc((Join-Path $fixture 'target/campus-market-0.1.0-SNAPSHOT.jar'), [datetime]::UtcNow.AddMinutes(-10))
    Expect-Rejected $fixture 'stale production JAR'

    $fixture = New-Fixture
    Change-Report $fixture 'TEST-optional.xml' 'System property [review.entries.mysql] does not exist' 'System property [b3.mysql] does not exist'
    Expect-Rejected $fixture 'wrong optional property reason'

    Write-Host "BUILD GUARD: $script:checks checks passed ($registered registered source suites)."
} finally {
    if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary -Recurse -Force }
}
