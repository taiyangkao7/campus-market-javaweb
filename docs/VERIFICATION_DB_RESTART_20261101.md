# 数据库进程重启验证记录

本轮源码与campus-market_trade_acceptance_20261101.zip相比，src/main全部业务文件及15条迁移字节相同，没有新增迁移，最高V013。改动为6个测试/脚本文件：抽出TradeHttpAcceptance；原HTTP测试改为复用；新增PrivateMySqlInstance、TradeDatabaseRestartMySqlTest、verify-trade-db-restart.ps1；更新build-evidence.ps1登记b.db.restart.mysql。

## 最终结果

| 检查 | 结果 |
| --- | --- |
| clean verify | 总472，实际通过340，条件跳过132，失败/错误0 |
| 真实MySQL全部专项 | 156项全部通过，跳过/失败/错误0 |
| 构建守卫 | 24项通过：14个条件套件登记及10项错误拒绝 |
| 安装器 | 19项通过，新增上一份HTTP验收包升级路径，其他已知旧版路径继续通过 |
| 正式发布 | 实际生成、清单及嵌套源码哈希核对、解压用随附脚本启动通过，3个HTTP页面200 |
| Windows执行入口 | PowerShell语法检查通过，尚无用户Windows执行结果 |

环境为隔离Linux、JDK25.0.2、MySQL8.0.46、Maven3.9.11、PowerShell7。JVM限制2个处理器、最大堆768MiB；自建实例缓冲池64MiB，redo按初始化与运行一致的默认100MiB核验。独立实例路径特意含中文和空格，参数数组调用通过；不能因此宣布Windows路径已实测。

最终重启报告时间2026-11-01T12:27:42.198274025+08:00，应用启动3次、重启2次，独立MySQL实际重启2次，记录3个不同进程号；20阶段均PASS，fixtureCleanup=true。停止前验证数据目录、PID文件及Process身份，重新启动复用原数据目录。测试最终成功退出，JUnit收尾核验自己的系统临时数据目录已移除，databaseStopped和dataDirectoryRemoved均为true。标准HTTP模式另行运行，databaseRestarts=0、20阶段通过，两个模式分别留证。

第一次重启保存待交接订单、15栋预约、原时间和日志；第二次重启保存completed_at、sold_at精确值、商品逻辑删除标记、屏蔽评价原文证据、管理关闭订单和两条管理审计。公开差评、第三人权限、CSRF、自批预约、重复评价、关闭后旧请求等沿用同一真实HTTP断言。不是直接调用Service伪造交易。

## 本轮发现并处理的问题

初版独立运行通过，但一次完整专项在第二次MySQL重启报Missing redo log file，不能按成功交付。该次日志、JUnit错误和server.log保存在failed-full-run。内部复测启动器曾误读重复运行的旧启动记录，现改为每轮独立实例、清空本轮日志并核对实际连接；最终只认完整Maven成功和JUnit结果。测试实例初始化采用默认100MiB，初版启动却覆盖为16MiB；已移除覆盖并核验每次启动值，保持初始化与运行一致。同时将数据库文件移到系统临时目录，隔离源码/构建目录的清理或同步干扰，并显式核验停止和删除结果。MySQL官方文档说明容量修改可能需要时间完成，参考B_DATABASE_RESTART_20261101.md的原始链接；本轮观察不足以断言引擎缺陷根因。

没有删除redo或使用强制恢复来绕过失败。修正后先单独复测，再重新clean verify及全部MySQL专项。抽出的HTTP测试还保留最初异常，清理失败附加为suppressed，避免清理连接错误掩盖启动错误。初轮成功、失败轮次、修正后的单独复测和最终完整结果均按真实状态保存，最终结果只取最后完整运行。

## 证据与边界

完整解压包campus-market/docs/test-evidence/db-restart-20261101包含default-verify、mysql原始JUnit结果、最终trade-db-restart.json、标准trade-http-result.json、进程日志、初轮及失败记录、发布和安装记录。源码差异在docs/integration/DB_RESTART_FROM_HTTP_20261101.json和.diff。本轮清单见DELIVERY_CHECKLIST_DB_RESTART_20261101.md。

验证的是独立进程正常关闭后的持久化，不含断电、损坏或崩溃恢复。没有用户Windows服务、真实手机、三台独立电脑、共享测试站或组长签认结果，没有合入组长未知分支。原2026-10-27汇报和所有前序业务功能保留。

发布补核：在独立本地目录以字节一致的src、测试、scripts和pom重新生成可执行JAR，检查BOOT-INF及Start-Class，再复用该源码已完成的完整验证证据执行正式发布脚本。解压后的随附启动脚本和3个HTTP页面通过。ISOLATED_BUILD_VALIDATION.json和isolated-package.log记录该过程；未把仅编译成功或普通非可执行JAR当成部署成功。
