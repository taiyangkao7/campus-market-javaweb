# 11月3日验收工具修复与复测

本版campus-market_tools_fix_20261103.zip基于组长审核的campus-market_team_acceptance_20261102.zip继续开发，原包SHA256为17e70924d2f88f15706921929899ed131f40c807a0c9256e1a76da9e4fa3db0c。前序业务、差评保留修复、打包门禁、页面改进及回执工具累计保留。本轮修复的是验收辅助代码，业务Java、页面和SQL未改。

## 修复一：Flyway与数据源使用同一隔离库账号

TradeHttpAcceptance启动真实应用时，仍显式指定隔离数据源/Flyway URL；新增内存初始化配置，分别把同一测试账号及密码提供给datasource和Flyway。URL/schema保护继续生效。凭据不放在应用命令行、持久配置文件或报告里，也不要求使用者补SPRING_FLYWAY_USER/PASSWORD。

已有DB_USERNAME/DB_PASSWORD和独立空库campus_market_b_http_test的成员，先在新的PowerShell窗口仅设置自己的隔离测试凭据。密码用安全输入框读取，不粘贴到报告：

```powershell
Set-Location -LiteralPath 'D:\javaweb大作业\campus-market'
$env:DB_USERNAME = '你自己的隔离测试账号'
$testSecret = Read-Host '隔离测试账号密码' -AsSecureString
$testCredential = New-Object System.Management.Automation.PSCredential($env:DB_USERNAME, $testSecret)
$env:DB_PASSWORD = $testCredential.GetNetworkCredential().Password
Remove-Item Env:SPRING_FLYWAY_USER, Env:SPRING_FLYWAY_PASSWORD -ErrorAction SilentlyContinue
```

上面移除操作仅作用于当前进程环境，为复核“只设置DB变量”而用，不修改系统环境。按实际端口运行，每条确认成功后再执行下一条：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\verify-trade-http.ps1 -DbPort 3306
```

目标：Maven成功，20阶段通过、应用重启2次、fixtureCleanup=true。

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\verify-trade-layout.ps1 -DbPort 3306
```

目标：Maven成功，5阶段浏览器报告PASS、issues为空、共65组记录。页面检查沿用原来的Node/Playwright及浏览器要求，见B_TRADE_LAYOUT_20261101.md；日常网站不需要这些依赖。完成后可Remove-Item Env:DB_PASSWORD清除当前进程中的测试密码。

这两个工具只连接受保护的独立测试库，不读取.env.local、不使用8081中的业务会话。schema须由测试账号有权迁移和读写；配置自己的测试库，不删原campus_market库。

## 修复二：独立MySQL使用完整ASCII运行路径

不再固定创建含“验收 sample”的datadir。工具在ASCII根目录下创建每轮唯一的campus-mysql目录，其中分开保存初始化配置、启动配置和data。自己的选项文件置于第一个启动参数，配置内路径使用带引号的正斜杠形式，兼容Program Files及ASCII空格路径。

MySQL在Windows对文件路径有ANSI代码页限制，因此同时检查完整父路径，不能只把最后一段改成英文。默认临时根目录若含中文，将在启动前明确停止，并提示用-TempRoot指定ASCII绝对路径。Java仍可把报告写入中文工程目录；MySQL程序目录和运行数据路径使用ASCII。

Windows PowerShell5.1复核命令（按本机实际MySQL程序位置调整；临时盘符选择本机可写盘）：

```powershell
Set-Location -LiteralPath 'D:\javaweb大作业\campus-market'
powershell -ExecutionPolicy Bypass -File .\scripts\verify-trade-db-restart.ps1 -MySqlBin 'C:\Program Files\MySQL\MySQL Server 8.0\bin' -TempRoot 'D:\campus-market-test-temp'
```

临时根目录不存在时由入口创建；每轮子目录由工具独立创建并清理，根目录保留。只启停本轮进程，不停止已安装的Windows MySQL服务。正常关停前核对数据目录、PID路径和PID；启动失败时只终止本轮确切的Process对象及其子进程。初始化进程也被跟踪，原始失败保留，清理异常作为附加信息。

同时修复Flyway凭据后，重启工具才可继续进入真实20阶段。完整成功需Maven成功，并在target/trade-db-restart/result.json看到：

| 字段 | 目标 |
| --- | --- |
| result | PASS |
| stages | 20项，全部PASS |
| databaseRestarts | 2 |
| databaseProcessIds | 3个互不相同的PID |
| applicationStarts / applicationRestarts | 3 / 2 |
| fixtureCleanup | true |
| databaseStopped / dataDirectoryRemoved | true / true |
| asciiRuntimePaths | true |

截图节点：保存本轮命令、Maven汇总和这些JSON字段，注明Windows/PowerShell/MySQL版本。原始JSON和本轮mysql-logs目录中的初始化/启动日志一起交组长；不提交密码、Cookie或个人联系方式。缺少执行结果时保留待测，不能只凭工具文件存在记为通过。

## 同版源码与验收边界

本轮候选标识更新为B8-20261103，原B8-20261102清单原样留档。回执工具按当前候选核对；旧版回执不能冒充新版三机结果。每人重新准备当前候选回执，原记录仍保留。

本轮实际执行范围和结果见VERIFICATION_TOOLS_FIXES_20261103.md。Windows真实两次数据库重启仍需组长/成员在Windows PowerShell5.1执行上述命令确认；Linux结果和路径/入口模拟检查不代替该项。真实手机、三机联调、C举报入口接线、共享站部署及最终签认继续按当前任务清单推进。

路径规则依据MySQL8.0官方说明：

- https://dev.mysql.com/doc/refman/8.0/en/windows-restrictions.html
- https://dev.mysql.com/doc/refman/8.0/en/option-files.html
- https://dev.mysql.com/doc/refman/8.0/en/data-directory-initialization.html
