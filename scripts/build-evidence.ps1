# Shared read-only build checks; compatible with Windows PowerShell 5.1.
function Get-VerifiedBuild([string]$ProjectRoot) {
    $jar = Join-Path $ProjectRoot 'target/campus-market-0.1.0-SNAPSHOT.jar'
    if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) { throw '请先运行 mvnw.cmd verify 生成 JAR。' }
    $inputs = @(Get-ChildItem -LiteralPath (Join-Path $ProjectRoot 'src') -Recurse -File)
    $inputs += Get-Item -LiteralPath (Join-Path $ProjectRoot 'pom.xml')
    $latestInput = ($inputs | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1).LastWriteTimeUtc
    # Maven may reuse an unchanged application JAR after only tests changed.
    # Reports must cover all inputs, while the JAR contains production inputs only.
    $jarInputs = @(Get-ChildItem -LiteralPath (Join-Path $ProjectRoot 'src/main') -Recurse -File -ErrorAction SilentlyContinue)
    $jarInputs += Get-Item -LiteralPath (Join-Path $ProjectRoot 'pom.xml')
    $latestJarInput = ($jarInputs | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1).LastWriteTimeUtc
    $reports = @(Get-ChildItem -LiteralPath (Join-Path $ProjectRoot 'target/surefire-reports') -Filter 'TEST-*.xml' -File)
    if ($reports.Count -eq 0) { throw '没有自动测试报告，请先运行 mvnw.cmd verify。' }
    $expected = @(Get-ChildItem -LiteralPath (Join-Path $ProjectRoot 'src/test/java') -Recurse -Filter '*Test.java' -File | ForEach-Object BaseName | Sort-Object)
    $actual = @()
    $tests = 0
    $skipped = 0
    $skippedSuites = @()
    # These classes are disabled by JUnit unless their isolated MySQL run is requested.
    # Match both the class and JUnit's exact reason; @Disabled/assumption skips still fail.
    $optionalMySql = @{
        'com.campus.market.TradeStateServiceMySqlIntegrationTest' = 'b1.mysql'
        'com.campus.market.ProductGalleryMySqlIntegrationTest' = 'b2.mysql'
        'com.campus.market.TradeAccountWaitMySqlIntegrationTest' = 'b2.review.mysql'
        'com.campus.market.CIntegrationMySqlTest' = 'c.mysql'
        'com.campus.market.OrderWorkflowMySqlIntegrationTest' = 'b3.mysql'
        'com.campus.market.TradeCompletionFeaturesMySqlIntegrationTest' = 'b456.mysql'
        'com.campus.market.AppointmentBuildingMigrationMySqlTest' = 'b456.mysql'
        'com.campus.market.ProductBuildingMySqlIntegrationTest' = 'building.mysql'
        'com.campus.market.ReviewEntryMySqlIntegrationTest' = 'review.entries.mysql'
        'com.campus.market.TradeModerationEntryMySqlIntegrationTest' = 'trade.moderation.entries.mysql'
        'com.campus.market.ReceivedReviewMySqlIntegrationTest' = 'received.reviews.mysql'
        'com.campus.market.TradePerformanceMySqlTest' = 'b.performance.mysql'
        'com.campus.market.TradeHttpLifecycleMySqlTest' = 'b.http.mysql'
        'com.campus.market.TradeDatabaseRestartMySqlTest' = 'b.db.restart.mysql'
        'com.campus.market.TradeLayoutMySqlTest' = 'b.layout.mysql'
    }
    foreach ($report in $reports) {
        [xml]$xml = Get-Content -LiteralPath $report.FullName -Raw -Encoding UTF8
        $suite = $xml.testsuite
        if ([int]$suite.failures -ne 0 -or [int]$suite.errors -ne 0 -or [int]$suite.tests -lt 1 -or
            [int]$suite.skipped -lt 0 -or [int]$suite.skipped -gt [int]$suite.tests) {
            throw "自动测试存在失败、错误或空测试套件，不能打交接包：$($suite.name)。"
        }
        if ([int]$suite.skipped -gt 0) {
            $property = $optionalMySql[[string]$suite.name]
            $skipNodes = @($suite.SelectNodes('testcase/skipped'))
            $reason = "System property [$property] does not exist"
            if (-not $property -or [int]$suite.skipped -ne [int]$suite.tests -or
                $skipNodes.Count -ne [int]$suite.skipped -or
                @($skipNodes | Where-Object { $_.GetAttribute('message') -cne $reason }).Count -gt 0) {
                throw "自动测试存在非预期跳过，不能打交接包：$($suite.name)。"
            }
            $skippedSuites += [ordered]@{ name=[string]$suite.name; property=$property; skipped=[int]$suite.skipped }
        }
        if ($report.LastWriteTimeUtc -lt $latestInput) { throw '测试报告早于源码，请重新运行 mvnw.cmd verify。' }
        $actual += ([string]$suite.name).Split('.')[-1]
        $tests += [int]$suite.tests - [int]$suite.skipped
        $skipped += [int]$suite.skipped
    }
    if (@(Compare-Object $expected @($actual | Sort-Object)).Count -ne 0) { throw '测试套件与源码不一致，请清理旧构建产物后运行 verify。' }
    if ($tests -lt 1) { throw '没有实际通过的自动测试，不能打交接包。' }
    if ((Get-Item -LiteralPath $jar).LastWriteTimeUtc -lt $latestJarInput) { throw 'JAR 早于生产源码，请重新运行 mvnw.cmd verify。' }
    return [ordered]@{ jar=$jar; tests=$tests; totalTests=($tests+$skipped); failures=0; errors=0; skipped=$skipped; skippedSuites=$skippedSuites; suites=$reports.Count; sha256=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash }
}
