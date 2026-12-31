# 11月5日：独立MySQL进程识别与清理修复

基于正式累计包 campus-market_tools_fix_20261103.zip；本版候选 B8-20261105。保留全部商品、订单、预约、1—15栋、评价、管理员处置、页面与验收工具。生产Java、页面、SQL、pom、启动入口不变，无新迁移。原汇报 GROUP_LEADER_REPORT_20261027.md 原样保留。

## 修改及目的

1. 实际服务PID取自本轮PID文件，允许Windows启动监控进程与服务进程PID不同。只接纳本轮启动进程及其已观察到的后代；记录启动时间，拒绝PID重用和无关同名进程。继续核对程序路径、JDBC所见datadir及pid_file；系统提供参数时同时核对defaults-file。
2. 缓存已观察的父子关系，启动监控进程退出后仍跟踪服务。正常重启通过同一条已核对连接发SHUTDOWN，等整棵已跟踪进程树退出；异常时仅终止本轮确证进程，不扫描并关闭其他MySQL。
3. 确认进程全部退出、随机监听端口关闭后，才删除本轮专用目录。删除采用15秒有界重试应对短暂文件占用；持续占用保留目录和原始原因。
4. 清理失败会把结果降为FAIL；启动阶段失败也写失败证据。新运行清除旧结果，不可沿用旧PASS。增加process-evidence.json，记录各轮launcherPid、servicePid、启动时间、核对结果及退出清理状态。
5. 验收入口要求20阶段、两次数据库重启、三次独立实际服务PID、全部进程退出、监听关闭、目录删除同时满足，才能通过。

## 更新及正常启动

先Ctrl+C停止旧服务，完整解压到新文件夹，双击外层install.cmd，默认更新 D:\javaweb大作业\campus-market。安装器保留本机配置、上传图片、README和已有说明；未知源码变化会停止，不要强制覆盖。有备份，可重复安装。

日常网站仍用原命令启动，无新增业务页面。本轮重点是组长所用的独立数据库验收工具，不要求你重做已经通过的手机业务流程。

## 组长Windows补测

在工程根目录的Windows PowerShell 5.1中执行；若MySQL程序安装位置不同，请替换MySqlBin。工具使用独立临时实例和随机本机端口，不关闭日常MySQL服务，不操作campus_market业务库。运行可能需要数分钟。

无空格ASCII根目录：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\verify-trade-db-restart.ps1 -MySqlBin 'C:\Program Files\MySQL\MySQL Server 8.0\bin' -TempRoot 'D:\campus-mysql-test'
```

先保存本轮 target\trade-db-restart 整个目录，再用有空格ASCII根目录复测：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\verify-trade-db-restart.ps1 -MySqlBin 'C:\Program Files\MySQL\MySQL Server 8.0\bin' -TempRoot 'D:\campus mysql test'
```

每轮预期：20阶段PASS、应用重启2次、数据库重启2次、三个实际服务PID互不相同；servicePid与PID文件一致且属于本轮进程树；allTrackedProcessesStopped、listenerClosed、runtimeDirectoryRemoved均为true。launcherPid与servicePid不同是允许的。保留result.json、process-evidence.json、MySQL日志和Maven输出；若失败保留失败证据及未删目录，不手动杀所有mysqld。

可选原生进程探针（辅助检查，不能替代真实MySQL流程）：

```powershell
.\mvnw.cmd '-DskipTests' test-compile
java -cp target/test-classes com.campus.market.NativeOwnedProcessProbe target/native-process-probe
```

候选核对可用 Node.js 20以上运行 scripts\team-acceptance.ps1 -Mode Check；旧日期回执不代表新候选的三机验收。

## 验证边界

本轮云环境ProcessBuilder所见PID与系统进程表命名空间不一致，真实原生进程归属检查被拒绝；此项记录为环境阻塞，未跳过归属保护以制造成功。确定性进程图/文件占用注入测试只证明对应逻辑，不能代替Windows实机结果。Windows上述两轮通过前，不能签整体验收。三台实体机器同版闭环与14项回执仍待完成；未合并组长主工程，未更新共享站。
