$sourceProject = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)

function New-SourcePublicationFixture($Parent) {
    $root = Join-Path $Parent ([guid]::NewGuid().ToString('N'))
    foreach ($directory in @('src/test/java','docs','scripts','database','.mvn/wrapper','target/surefire-reports')) {
        New-Item -ItemType Directory -Path (Join-Path $root $directory) -Force | Out-Null
    }
    foreach ($name in @('publish-source-download.ps1','build-evidence.ps1','package-team.ps1','source-download-page.html')) {
        Copy-Item -LiteralPath (Join-Path $sourceProject ('scripts/'+$name)) -Destination (Join-Path $root ('scripts/'+$name))
    }
    foreach ($name in @('pom.xml','mvnw','mvnw.cmd','README.md','.env.example','.editorconfig','.gitattributes','.gitignore','src/test/java/SmokeTest.java','docs/note.md','.mvn/wrapper/maven-wrapper.properties','database/test.sql')) {
        [IO.File]::WriteAllText((Join-Path $root $name), 'publication test fixture')
        (Get-Item -LiteralPath (Join-Path $root $name) -Force).LastWriteTimeUtc = [DateTime]::UtcNow.AddMinutes(-5)
    }
    [IO.File]::WriteAllText((Join-Path $root 'target/campus-market-0.1.0-SNAPSHOT.jar'), 'publication test jar fixture')
    [IO.File]::WriteAllText((Join-Path $root '.env.local'), 'synthetic-private-fixture')
    [IO.File]::WriteAllText((Join-Path $root 'target/surefire-reports/TEST-com.campus.market.SmokeTest.xml'), '<testsuite name="com.campus.market.SmokeTest" tests="1" skipped="0" failures="0" errors="0"><testcase name="smoke"/></testsuite>')
    return $root
}

Describe 'Source-only publication' {
    BeforeEach { $fixture = New-SourcePublicationFixture $TestDrive }

    It 'publishes verified source without runtime state and marks its separate scope' {
        $result = & (Join-Path $fixture 'scripts/publish-source-download.ps1') -SourceOnly | ConvertFrom-Json
        $metadata = Get-Content -LiteralPath (Join-Path $fixture '.run/shared-site/downloads/latest.json') -Raw | ConvertFrom-Json
        $html = [Net.WebUtility]::HtmlDecode([IO.File]::ReadAllText((Join-Path $fixture '.run/shared-site/downloads/index.html')))
        $result.result | Should Be 'PUBLISHED'
        $metadata.publicationMode | Should Be 'source-only'
        $metadata.runningSiteVerified | Should Be $false
        $metadata.tests | Should Be 1
        $metadata.skipped | Should Be 0
        $html.Contains('尚未同步部署网站') | Should Be $true
        $html.Contains('@@') | Should Be $false
        (Test-Path -LiteralPath (Join-Path $fixture '.run/team-site/state.json')) | Should Be $false
        $archivePath = Join-Path $fixture ('.run/shared-site/downloads/'+$metadata.sha256+'/campus-market-starter.zip')
        (Get-FileHash -LiteralPath $archivePath -Algorithm SHA256).Hash.ToLowerInvariant() | Should Be $metadata.sha256
        $zip = [IO.Compression.ZipFile]::OpenRead($archivePath)
        try {
            @($zip.Entries | Where-Object { $_.FullName -match '(^|[\\/])(\.env\.local|\.run|target)([\\/]|$)' }).Count | Should Be 0
        } finally { $zip.Dispose() }
    }

    It 'keeps the default runtime requirement when SourceOnly is absent' {
        { & (Join-Path $fixture 'scripts/publish-source-download.ps1') } | Should Throw
        (Test-Path -LiteralPath (Join-Path $fixture '.run/shared-site/downloads/latest.json')) | Should Be $false
    }

    It 'preserves the last publication when the build has failed' {
        & (Join-Path $fixture 'scripts/publish-source-download.ps1') -SourceOnly | Out-Null
        $latestPath = Join-Path $fixture '.run/shared-site/downloads/latest.json'
        $before = (Get-FileHash -LiteralPath $latestPath -Algorithm SHA256).Hash
        [IO.File]::WriteAllText((Join-Path $fixture 'target/surefire-reports/TEST-com.campus.market.SmokeTest.xml'), '<testsuite name="com.campus.market.SmokeTest" tests="1" skipped="0" failures="1" errors="0"/>')
        { & (Join-Path $fixture 'scripts/publish-source-download.ps1') -SourceOnly } | Should Throw
        (Get-FileHash -LiteralPath $latestPath -Algorithm SHA256).Hash | Should Be $before
    }

    It 'retains the previous immutable ZIP when publishing a new source snapshot' {
        $first = & (Join-Path $fixture 'scripts/publish-source-download.ps1') -SourceOnly | ConvertFrom-Json
        [IO.File]::WriteAllText((Join-Path $fixture 'docs/note.md'), 'new source snapshot')
        $second = & (Join-Path $fixture 'scripts/publish-source-download.ps1') -SourceOnly | ConvertFrom-Json
        ($first.sha256 -eq $second.sha256) | Should Be $false
        (Test-Path -LiteralPath (Join-Path $fixture ('.run/shared-site/downloads/'+$first.sha256+'/campus-market-starter.zip'))) | Should Be $true
        (Test-Path -LiteralPath (Join-Path $fixture ('.run/shared-site/downloads/'+$second.sha256+'/campus-market-starter.zip'))) | Should Be $true
    }
}
