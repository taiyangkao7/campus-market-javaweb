# 独立MySQL进程重启验收

本轮在HTTP交易验收包上补“数据库进程重启后持久化”这一项。上一版MySQL始终运行，只重启应用；本轮另建一个独立MySQL 8.0进程，使用新建的临时数据目录和随机127.0.0.1端口，完整运行同一套20阶段真实HTTP交易流程。

普通业务页面和15条迁移沿用原实现。新增TradeDatabaseRestartMySqlTest与scripts/verify-trade-db-restart.ps1，复用抽出的TradeHttpAcceptance；原TradeHttpLifecycleMySqlTest继续单独验证应用重启，不把两种结果混写。

## 本轮具体检查

| 节点 | 动作 | 应保留的结果 |
| --- | --- | --- |
| 第一轮 | 真实发布、审核、购买、接单，双方确认15栋预约，再拒绝改到1栋 | 有效预约仍是15栋和原时间 |
| 第一次重启 | 关闭应用→核验独立MySQL的进程、PID文件和数据目录→SQL SHUTDOWN→用同一数据目录启动新进程→启动应用并重新登录 | 待交接订单、预约、时间和动作日志保留，旧会话失效 |
| 第二轮 | 买家完成、1星评价、卖家删除已售商品、管理员屏蔽评价，再管理关闭另一订单 | 差评不会因卖家删除商品而消失；隐藏原文和管理关单有审计 |
| 第二次重启 | 再关闭应用、正常关闭并重新启动独立MySQL及应用 | completed_at、sold_at、商品删除标记、屏蔽评价原文、管理关闭订单及两条审计保留；仍15条迁移 |
| 收尾 | 清理合成账号/商品/订单，正常关闭自建MySQL进程，清理其临时数据文件 | Maven成功退出，结果PASS，保留诊断日志和JSON |

报告应有applicationStarts=3、applicationRestarts=2、databaseRestarts=2、3个不同databaseProcessIds、20阶段全部PASS、fixtureCleanup=true、databaseStopped=true及dataDirectoryRemoved=true。进程号发生变化用于证明MySQL实际退出并重新启动，数据目录身份检查用于证明复用同一份数据文件。

本轮验证正常关闭后的持久化，不模拟断电、损坏、崩溃恢复或备份还原。独立进程测试也不能替代组员本机Windows服务、真实浏览器、手机相机和三台电脑的实际结果。

测试实例初始化和每次启动统一使用MySQL 8.0默认100MiB redo容量，启动后读取变量核对。初版工具曾在初始化使用默认值、启动时缩小到16MiB；一次全量运行在第二次重启遇到缺失redo文件，原日志已保留。现已移除这项启动覆盖，保持配置一致并重新验证。这个现象不足以认定MySQL引擎缺陷的根因，不通过删除redo或强制恢复掩盖错误。默认值及容量调整行为参考[MySQL 8.0官方说明](https://dev.mysql.com/doc/refman/8.0/en/innodb-redo-log.html)和[变量定义](https://dev.mysql.com/doc/refman/8.0/en/innodb-parameters.html#sysvar_innodb_redo_log_capacity)。

## 如何执行

普通浏览网站无需运行此专项。需要复现时，在IDEA PowerShell终端执行：

```powershell
Set-Location -LiteralPath 'D:\javaweb大作业\campus-market'
powershell -ExecutionPolicy Bypass -File .\scripts\verify-trade-db-restart.ps1
```

默认使用C:\Program Files\MySQL\MySQL Server 8.0\bin。MySQL安装位置不同时，用-MySqlBin指定实际含mysqld.exe的bin目录。需要团队JDK25、MySQL 8.0程序文件、Maven Wrapper及足够空间创建临时实例。

本工具自行创建独立空库和4个随机密码的合成账号，自动登录并清理。无需手动提供卖家密码或创建测试库，也不加载.env.local。用于临时实例的root空初始密码只作用于新建、仅监听本机的测试进程，环境变量在脚本结束后恢复。日常MySQL服务不由这个脚本启停。

只从指定bin读取程序文件，数据写入系统临时目录下新建的随机目录，诊断日志与报告保存在工程target/trade-db-restart。停止前核对真实数据目录、PID文件和启动的Process对象；失败清理也只终止自己持有的子进程对象，不按mysql进程名或3306端口批量停止。中文及空格路径通过ProcessBuilder参数数组传递。

成功结果为target/trade-db-restart/result.json。入口先清除上次生成的报告，并要求本轮Maven成功以及重启、阶段和清理条件满足。数据库日志留在本轮mysql-开头目录，临时数据文件在进程停止后清理。

默认构建跳过此专项，build-evidence.ps1已登记b.db.restart.mysql。当前新增内容和测试对应以DELIVERY_CHECKLIST_DB_RESTART_20261101.md为准；真实HTTP人工截图节点继续看B_HTTP_ACCEPTANCE_20261101.md。
