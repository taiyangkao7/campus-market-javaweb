. (Join-Path (Split-Path -Parent $PSScriptRoot) 'build-evidence.ps1')

function Write-BuildEvidenceSuite($Root, $Name, [int]$Count, [int]$Skipped=0, [string]$Reason='', [int]$Failures=0, [int]$Errors=0) {
    $document = New-Object System.Xml.XmlDocument
    $suite = $document.CreateElement('testsuite')
    $suite.SetAttribute('name', $Name)
    $suite.SetAttribute('tests', [string]$Count)
    $suite.SetAttribute('skipped', [string]$Skipped)
    $suite.SetAttribute('failures', [string]$Failures)
    $suite.SetAttribute('errors', [string]$Errors)
    [void]$document.AppendChild($suite)
    for ($index=0; $index -lt $Count; $index++) {
        $case = $document.CreateElement('testcase')
        $case.SetAttribute('name', "case$index")
        if ($index -lt $Skipped) {
            $skip = $document.CreateElement('skipped')
            $skip.SetAttribute('message', $Reason)
            [void]$case.AppendChild($skip)
        }
        [void]$suite.AppendChild($case)
    }
    $path = Join-Path $Root "target/surefire-reports/TEST-$Name.xml"
    $document.Save($path)
    (Get-Item -LiteralPath $path).LastWriteTimeUtc = [DateTime]::UtcNow.AddMinutes(-1)
}

function New-BuildEvidenceFixture($Parent) {
    $root = Join-Path $Parent ([guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path (Join-Path $root 'src/test/java'), (Join-Path $root 'target/surefire-reports') -Force | Out-Null
    [IO.File]::WriteAllText((Join-Path $root 'pom.xml'), '<project/>')
    [IO.File]::WriteAllText((Join-Path $root 'target/campus-market-0.1.0-SNAPSHOT.jar'), 'test fixture')
    $definitions = @(
        @{Name='SmokeTest'; Count=2; Property=''},
        @{Name='TradeStateServiceMySqlIntegrationTest'; Count=7; Property='b1.mysql'},
        @{Name='ProductGalleryMySqlIntegrationTest'; Count=12; Property='b2.mysql'},
        @{Name='TradeAccountWaitMySqlIntegrationTest'; Count=2; Property='b2.review.mysql'}
    )
    foreach ($definition in $definitions) {
        [IO.File]::WriteAllText((Join-Path $root ('src/test/java/'+$definition.Name+'.java')), '// test fixture')
        $count = $definition.Count
        $skip = if ($definition.Property) { $count } else { 0 }
        Write-BuildEvidenceSuite $root ('com.campus.market.'+$definition.Name) $count $skip "System property [$($definition.Property)] does not exist"
    }
    Get-ChildItem -LiteralPath (Join-Path $root 'src') -Recurse -File | ForEach-Object { $_.LastWriteTimeUtc = [DateTime]::UtcNow.AddMinutes(-5) }
    (Get-Item -LiteralPath (Join-Path $root 'pom.xml')).LastWriteTimeUtc = [DateTime]::UtcNow.AddMinutes(-5)
    return $root
}

Describe 'Verified build packaging gate' {
    BeforeEach { $fixture = New-BuildEvidenceFixture $TestDrive }

    It 'allows only opt-in MySQL skips and counts them separately from passes' {
        $build = Get-VerifiedBuild $fixture
        $build.tests | Should Be 2
        $build.totalTests | Should Be 23
        $build.skipped | Should Be 21
        $build.skippedSuites.Count | Should Be 3
    }

    It 'accepts a complete run with all MySQL cases enabled' {
        Write-BuildEvidenceSuite $fixture 'com.campus.market.TradeStateServiceMySqlIntegrationTest' 7
        Write-BuildEvidenceSuite $fixture 'com.campus.market.ProductGalleryMySqlIntegrationTest' 12
        Write-BuildEvidenceSuite $fixture 'com.campus.market.TradeAccountWaitMySqlIntegrationTest' 7
        $build = Get-VerifiedBuild $fixture
        $build.tests | Should Be 28
        $build.skipped | Should Be 0
    }

    It 'rejects skipped ordinary tests even with an opt-in property message' {
        Write-BuildEvidenceSuite $fixture 'com.campus.market.SmokeTest' 2 2 'System property [b1.mysql] does not exist'
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'rejects a MySQL suite disabled for another reason' {
        Write-BuildEvidenceSuite $fixture 'com.campus.market.TradeAccountWaitMySqlIntegrationTest' 2 2 'Disabled for investigation'
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'rejects partial MySQL skips' {
        Write-BuildEvidenceSuite $fixture 'com.campus.market.TradeAccountWaitMySqlIntegrationTest' 2 1 'System property [b2.review.mysql] does not exist'
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'rejects a mismatched MySQL opt-in property' {
        Write-BuildEvidenceSuite $fixture 'com.campus.market.TradeAccountWaitMySqlIntegrationTest' 2 2 'System property [b1.mysql] does not exist'
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'rejects MySQL test failures' {
        Write-BuildEvidenceSuite $fixture 'com.campus.market.TradeAccountWaitMySqlIntegrationTest' 7 -Failures 1
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'rejects ordinary test errors' {
        Write-BuildEvidenceSuite $fixture 'com.campus.market.SmokeTest' 2 -Errors 1
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'rejects an empty suite' {
        Write-BuildEvidenceSuite $fixture 'com.campus.market.SmokeTest' 0
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'rejects reports older than source changes' {
        (Get-Item -LiteralPath (Join-Path $fixture 'src/test/java/SmokeTest.java')).LastWriteTimeUtc = [DateTime]::UtcNow
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'rejects a jar older than the current source' {
        (Get-Item -LiteralPath (Join-Path $fixture 'target/campus-market-0.1.0-SNAPSHOT.jar')).LastWriteTimeUtc = [DateTime]::UtcNow.AddMinutes(-10)
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'rejects a missing report' {
        Move-Item -LiteralPath (Join-Path $fixture 'target/surefire-reports/TEST-com.campus.market.SmokeTest.xml') -Destination (Join-Path $fixture 'omitted-report.xml')
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'rejects reports from suites absent in source' {
        Write-BuildEvidenceSuite $fixture 'com.campus.market.RemovedTest' 1
        { Get-VerifiedBuild $fixture } | Should Throw
    }

    It 'allows Maven to reuse the application jar after test-only changes were verified' {
        (Get-Item -LiteralPath (Join-Path $fixture 'target/campus-market-0.1.0-SNAPSHOT.jar')).LastWriteTimeUtc = [DateTime]::UtcNow.AddMinutes(-3)
        (Get-Item -LiteralPath (Join-Path $fixture 'src/test/java/SmokeTest.java')).LastWriteTimeUtc = [DateTime]::UtcNow.AddMinutes(-2)
        (Get-VerifiedBuild $fixture).tests | Should Be 2
    }

    It 'still rejects a stale production jar even when test reports are current' {
        $main = Join-Path $fixture 'src/main/java'
        New-Item -ItemType Directory -Path $main -Force | Out-Null
        [IO.File]::WriteAllText((Join-Path $main 'Entry.java'), '// production fixture')
        (Get-Item -LiteralPath (Join-Path $main 'Entry.java')).LastWriteTimeUtc = [DateTime]::UtcNow.AddMinutes(-2)
        (Get-Item -LiteralPath (Join-Path $fixture 'target/campus-market-0.1.0-SNAPSHOT.jar')).LastWriteTimeUtc = [DateTime]::UtcNow.AddMinutes(-3)
        { Get-VerifiedBuild $fixture } | Should Throw
    }
}
