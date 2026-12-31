# 本轮实际验证：验收连接与临时MySQL路径

基于组长审核的11月2日累计包修改，原件SHA256为17e70924d2f88f15706921929899ed131f40c807a0c9256e1a76da9e4fa3db0c。生产Java、模板、共享CSS、SQL及pom保持原样。本轮改动集中于测试启动器、私有MySQL辅助类、重启入口和新候选标识。

## 已实际执行的本轮检查

| 检查 | 实际结果与条件 |
| --- | --- |
| 常规clean verify | 共483项：350通过、133条件跳过，失败/错误0；新增连接5项和路径5项普通单元回归 |
| 旧版问题复现 | 原11月2日源码，只有DB变量，专用隔离库账号带密码；实例root设置另一个非空密码，旧Flyway尝试无密码连接而失败 |
| 修复后MySQL业务/HTTP/页面/性能 | 156项全部通过，无跳过；专用非root账号带密码，仅DB变量，没有SPRING_FLYWAY_USER/PASSWORD补充配置 |
| 页面浏览器 | 实际Chrome Headless156.0.8078.80，320/390/768/1280宽度，共65组PASS，issues为空，含中文字体 |
| 独立数据库重启 | 另一次执行1项真实MySQL测试，复用20阶段，数据库/应用各重启2次、3个数据库PID；预约、成交、评价和审计保留 |
| 路径和清理 | Linux真实重启使用含ASCII空格的临时父目录，asciiRuntimePaths、databaseStopped、dataDirectoryRemoved均true；私有运行目录含配置和数据均清理 |
| 回执工具 | 30项通过，0失败/跳过，新候选B8-20261103；合成回执不当作真实成员结果 |
| PowerShell入口 | PowerShell7/Linux共10组模拟检查通过：三个入口解析、只用DB变量、环境恢复、路径拒绝、原报告/子进程失败拒绝；没有声称Windows执行通过 |

MySQL合计157项由上述156项和单独数据库重启1项组成，使用两个有明确环境条件的Maven执行。153项业务、性能1项、HTTP1项、页面1项、重启1项分开解释；不能把65组浏览器记录再算成65项独立JUnit。常规与MySQL覆盖重叠，不累计成不重复测试总数。

构建守卫25项、累计安装16组检查通过；正式发布脚本实际生成ZIP，清单与嵌套源码核对通过，解压后使用随附启动脚本启动，/、/login、/product/list均HTTP200。细节见本轮DELIVERY_VALIDATION.json。正式交付在这些实际检查通过后生成。证据目录为docs/test-evidence/tools-fixes-20261103；旧版失败对照、常规/MySQL原始JUnit、65组浏览器JSON、真实重启日志和结果均保留，不随包提供浏览器截图或合成成员回执。

## 平台与未完成事项

本轮执行环境为Linux、JDK25.0.2、MySQL8.0.46、Maven3.9.11、PowerShell7.5.4、Playwright1.62.1。Windows路径序列化和ASCII父目录拒绝有单元覆盖，PowerShell脚本按5.1兼容语法检查，但这些不等于Windows11/Windows PowerShell5.1的真实MySQL运行。

Windows须按TOOLS_FIXES_20261103.md重新执行仅DB变量的HTTP/页面和ASCII根目录中的两次数据库重启，并核对本轮日志及清理状态。Windows该项、真实手机/相机、三机联调、C举报入口接线、共享站部署与组长最终签认仍待实际结果。

本轮不覆盖原审核记录、不修改已应用的迁移，也未合入组长未知分支或更新共享站。当前任务状态及逐项清单分别见B_TASKS_CURRENT_20261103.md、DELIVERY_CHECKLIST_TOOLS_FIXES_20261103.md。
