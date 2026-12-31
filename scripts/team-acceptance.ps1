param(
    [ValidateSet('Menu','Prepare','Check','Submit','Collect')][string]$Mode = 'Menu',
    [string]$Member = '',
    [ValidateSet('','A','B','C')][string]$Role = '',
    [string[]]$Receipts = @(),
    [switch]$NoOpen
)
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$nodeCommand = Get-Command node -ErrorAction SilentlyContinue
if (-not $nodeCommand) { throw '此可选验收工具需要Node.js 20或以上。日常启动网站不需要Node，亦可直接按docs/B8_TEAM_ACCEPTANCE_20261102.md人工验收。' }
$node = $nodeCommand.Source
function Read-ReceiptPath([string]$Prompt) {
    return (Read-Host $Prompt).Trim().Trim([char]34).Trim([char]39)
}
if ($Mode -eq 'Menu') {
    Write-Host '1 准备本机验收（生成操作清单和空白回执）'
    Write-Host '2 提交填好的回执（核对源码并复制证据）'
    Write-Host '3 组长汇总三份提交目录'
    Write-Host '4 只检查本机源码'
    switch (Read-Host '输入序号') {
        '1' { $Mode = 'Prepare' }
        '2' { $Mode = 'Submit' }
        '3' { $Mode = 'Collect' }
        '4' { $Mode = 'Check' }
        default { throw '未选择有效操作，未生成回执。' }
    }
}
$arguments = @((Join-Path $PSScriptRoot 'team-acceptance.mjs'), $Mode.ToLowerInvariant(), '--project', $project)
if ($Mode -eq 'Prepare') {
    if (-not $Member) { $Member = Read-Host '填写本人姓名' }
    if (-not $Role) { $Role = (Read-Host '填写组内角色A/B/C').Trim().ToUpperInvariant() }
    $arguments += @('--member', $Member, '--role', $Role)
} elseif ($Mode -eq 'Submit') {
    if ($Receipts.Count -eq 0) { $Receipts = @(Read-ReceiptPath '拖入HTML导出的草稿JSON完整路径后回车') }
    if ($Receipts.Count -ne 1) { throw '提交时需一份草稿JSON。' }
    $arguments += @('--receipt', $Receipts[0])
} elseif ($Mode -eq 'Collect') {
    if ($Receipts.Count -eq 0) {
        $Receipts = @()
        foreach ($groupRole in @('A','B','C')) { $Receipts += Read-ReceiptPath ("拖入" + $groupRole + '提交目录中的member-receipt.json完整路径') }
    }
    if ($Receipts.Count -ne 3) { throw '汇总时需A/B/C三份member-receipt.json，保留旁边的evidence目录。' }
    foreach ($receipt in $Receipts) { $arguments += @('--receipt', $receipt) }
}
$previousOutputEncoding = $OutputEncoding
$previousConsoleEncoding = [Console]::OutputEncoding
try {
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    $OutputEncoding = $utf8
    [Console]::OutputEncoding = $utf8
    $json = & $node @arguments
    $nativeExitCode = $LASTEXITCODE
} finally {
    $OutputEncoding = $previousOutputEncoding
    [Console]::OutputEncoding = $previousConsoleEncoding
}
if ($nativeExitCode -ne 0) { throw '本轮验收操作已停止，请核对上方具体提示；不要将未完成项填写为通过。' }
$result = ($json -join [Environment]::NewLine) | ConvertFrom-Json
Write-Host ('状态：' + $result.result)
if ($result.folder) { Write-Host ('结果目录：' + $result.folder) }
if ($Mode -eq 'Prepare') {
    Write-Host '全部项目默认为待测。打开回执逐项操作、填写并下载JSON。截图/日志放在下载JSON旁，再选择提交。'
    if (-not $NoOpen) { Start-Process -FilePath $result.html }
} elseif ($Mode -eq 'Submit') {
    Write-Host '请压缩整个结果目录交给组长，保留member-receipt.json和evidence目录。'
} elseif ($Mode -eq 'Collect') {
    Write-Host '汇总仅核对源码、回执和证据文件，仍需组长查看证据、确认真实三机与交叉复测后签认。'
} else { Write-Host ('源码指纹：' + $result.fingerprint) }
