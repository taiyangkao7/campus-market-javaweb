# A1—A3 本地交付与组内验收

版本 A1-A3-v1，2026-10-12。

当前协作包为 A7-A8-v1：含恢复码找回与 V004_1（004.1），仍为五条迁移，98 项测试；新增购买与本人页面接入、独立验证及部署包。下文历史记录保留当时数字；组员当前补核按 A_TASK_STATUS.md 和 TEAM_VERIFICATION_RECEIPTS.md 执行。

2026-10-13 新回执：刘镇强报告 JDK 25.0.2，附 74 项构建与 V004 升级截图；卢深宝报告 JDK 25.0.4.1 干净构建、74 项与四迁移，附 A6-entry-v1 源码哈希和功能回执。原工具版本问题关闭，当前 A1-A6-v2 的 86 项 / V004_1 / 恢复码仍待两人增量补核。个人剩余项及收件证据见 [TEAM_VERIFICATION_RECEIPTS.md](TEAM_VERIFICATION_RECEIPTS.md)，初次 JDK 21 回执仅保留历史。

后续更新：A5 收藏与求购已在 2026-10-12 实现，当前功能/接口及 64 项回归记录见 FAVORITE_WANTED_FEATURES.md；本文件保留 A1—A3 的阶段交付记录和待签认事项。

## 已补齐的组长工作

- A1：工程和公共规范已有实现；新增 scripts/verify-local.ps1，核验环境、源码包基线、构建和本机公开/受保护入口，输出可回传 JSON。新增 scripts/package-team.ps1，生成不含本地凭据的源码包及逐文件 SHA256 清单。
- A2：用户模块已有实现；在 DATA_STATE_CONTRACT.md 补齐模块如何使用 Session、CSRF、本人路由交接、订单联系人授权建议和用户停用衔接。当前未开放任意他人联系方式接口。
- A3：补齐收藏、求购、留言/回复设计；V004 求购/留言表随 MySQL 启动迁移。补齐 B/C 数据和接口评审草案、迁移登记、状态转换、事务顺序、预约变更、一次评价及统计口径。
- A3：提供可执行 B/C 草案 SQL 和临时 MySQL 检查，通过 -CheckContracts 验证约束、两买家条件更新竞争、注入异常回滚、取消后的再次下单以及旧请求不能恢复新单/屏蔽商品。

**数据表设计与事务原型不是业务模块实现。** 收藏/求购已随后由 A5 实现；留言、订单/预约/评价及后台页面继续按分工开发。A1—A3 不能因已交付文档而直接勾选全组验收完成。

## 刘镇强和卢深宝各自在本机执行

1. 领取同一份 target/campus-market-starter.zip，解压到普通工作目录，不要覆盖正在修改的代码。TEAM_BASELINE.json 是该源码包的文件哈希清单，保留它。
2. 安装 README 指定的 JDK 25.0.2、MySQL 8.0.46；使用附带 Maven Wrapper 3.9.11。
3. 依 README 建本机空数据库和专用账号，复制 .env.example 为 .env.local，填写本机配置。不要发送此文件或数据库密码。
4. 在项目根目录终端一启动 MySQL 环境：

```powershell
.\scripts\start.ps1 -Profile mysql
```

5. 保持应用运行，在终端二验证；将 Name 换成本人姓名。该脚本只读 HTTP，不创建账号、不修改现有数据库，Build 只运行独立 H2 测试和打包。

```powershell
.\scripts\verify-local.ps1 -Name '刘镇强' -Build
# 卢深宝在自己的电脑上执行：
.\scripts\verify-local.ps1 -Name '卢深宝' -Build
```

若用其他端口，两个终端一致，例如启动 -Port 8081，验证 -BaseUrl http://127.0.0.1:8081。直接运行 target JAR 会占用构建输出，Windows 下先停止它再打包；用上述 Maven 启动方式通常不会锁 target JAR。

6. 在本机 MySQL 客户端查询，保存非敏感结果：

```sql
SELECT VERSION();
SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;
SHOW TABLES;
```

当前应有 V001—V004 加 V004_1（004.1），共五条成功记录；V005/V006 草案不应被正常启动执行。首次空库商品和公告列表为空是正常结果，没有内置示例交易或管理员密码。

7. 浏览器注册本人测试账号、登录、改昵称与合成联系方式、退出、重新登录；Ctrl+C 停止应用，再用 mysql profile 启动，确认账号和修改仍存在。预览 H2 重启会丢数据，不能作为 MySQL 持久化验收。
8. 回传 output/team-verification/local-*.json，及构建成功、迁移成功、个人中心和重启资料保留截图。脚本结果 AUTOMATED_CHECKS_PASS 只代表自动检查部分，manual 项仍需实际填写。

## 每人回传模板

```text
姓名：
源码包 SHA256（由组长提供）/TEAM_BASELINE.json SHA256（报告中）：
JDK / Maven / MySQL 版本：
mvnw verify：通过 / 失败（附结果）
启动 profile / 端口：
V001—V004 + V004_1（004.1）五条迁移：通过 / 失败（附记录）
注册 / 登录 / 资料修改 / 退出：
恢复码领取 / 轮换 / 找回 / 旧密码和旧会话失效：
重启后账号及资料保留：
未登录个人中心跳转 / 404 页面：
问题与复现步骤：
截图/JSON 文件名：
验收日期：
```

两位同学已回传 JDK 25 与 V004 阶段结果；补齐当前源码标识、V004_1 和恢复码增量及个人缺项后，A 才能把当前基线的“三机可运行”标为通过。不能用 A 电脑上运行三次代替。

## A 的复测与打包命令

```powershell
.\mvnw.cmd verify
# 下列命令需 PowerShell 7 + MySQL Server 程序；只使用独立临时实例。
pwsh -File .\scripts\smoke-mysql.ps1 -CheckCatalog -CheckContracts
# 用户停用和真实一分钟会话过期检查还需 Node.js 24，约两分钟。
pwsh -File .\scripts\smoke-mysql.ps1 -CheckUsers
.\scripts\package-team.ps1
```

CheckCatalog 也需 Node.js 24；单独 -CheckContracts 不需要 Node。临时 MySQL 默认 33307、应用 18081，端口占用可传 DatabasePort/ApplicationPort。脚本不连接现有 MySQL 服务；测试数据、进程和密码均由本次运行创建，结束时停止进程、删除密码初始化文件，诊断目录留在忽略的 .run 中。

源码包只包括 src/docs/scripts/database/.mvn 和明确列出的根文件，不包括 .env.local、上传、.run、output、JAR 或 IDE 配置。database/design 下 SQL 是评审稿，不能手工当正式迁移执行。

## 尚需共同完成的关口

- **A1/J1：** JDK 25 与 V004 阶段回执已归档；按 TEAM_VERIFICATION_RECEIPTS.md 补同一 A7-A8-v1 源码标识、98 项 / V004_1 / 恢复码与新增入口、JSON 和个人剩余项。
- **A2/J2：** C2 的真实管理员启停页面调用后，旧会话失效；普通用户不能直调后台；身份公共测试通过不代表后台模块已实现。
- **A2/J5：** B4 的真实联系人接口接入后，按最终白名单验证参与关系、状态和联系方式不泄露。
- **A3/J1：** B1/C1 返回设计差异，三人确认 DATA_STATE_CONTRACT.md 第 9 节，拆分正式 V005/V006 并共同签认。
- **J3/J5/J6/J7：** 商品审核、真实交易、预约/评价和统计由模块接通后再联调；原型不能替代模块验收。

## 三人评审记录（尚未签认）

- A 刘家旺：设计与原型已由本机工作交付；人工评审结论待填写。
- B 刘镇强：JDK 25 与 V004 阶段回执和截图已收到，当前恢复码基线及个人缺项待补；B1 字段、状态服务、上传记录方案与 V005 差异待填写。
- C 卢深宝：JDK 25 与 V004 阶段回执已收到，当前恢复码基线及 JSON/截图待补；C1 后台、管理员初始化及 V006 差异待填写。
- 共同决议：留言/回复是否保留及负责人、联系人白名单、停用账号有效订单处理、审批发布时间、统计口径、变更申请限制，均待三人确认。

签认填写姓名、日期、结论、异议、最终契约版本。未回复不算通过；修改契约必须让三人使用同一版本。

## 本次本机验证记录

2026-10-12，JDK 25.0.2 / Maven Wrapper 3.9.11 / MySQL 8.0.46：

- `mvnw verify` 成功，44 项测试、0 失败、0 错误；源码包独立解压后再次构建成功。
- `smoke-mysql.ps1 -CheckUsers -CheckCatalog -CheckContracts` 成功，V001—V004 四条迁移通过，重启后数据保留。
- 商品/公告 39 项 HTTP 检查通过；用户 33 项主流程检查通过，并验证 BCrypt 入库、并发注册仅一行、停用账号不能登录、真实 Tomcat 会话到期后联系方式不可读取。
- 数据契约 22 项通过，包括 B/C 草案可执行、求购/留言约束、两买家竞争仅一单、商品/订单/日志一起回滚、旧请求不能解锁新订单或恢复屏蔽商品、有效订单/待处理举报/一次评价的唯一约束。
- 组员只读脚本通过；Windows PowerShell 5.1 实测通过，修改解压副本 README 后能检测基线不一致，还原后通过。源码包不含本地凭据及运行目录。
- 证据保存在本机 output/team-verification：automated-tests.json、mysql-verification.json、package-build-verification.json、powershell51-verification.json；最终交接包哈希见 package.json。报告不包含数据库密码。

上述全部是组长电脑上的结果，未替两位组员签认，也未宣称 B/C 业务已完成。mysql 验证中停用由测试 SQL 模拟，真正的后台启停操作和订单联系方式接口仍需 J2/J5 联调。
