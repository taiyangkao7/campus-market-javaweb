# 源码与部署包运行说明

当前源码已整合 B2 商品管理及 C 的审核、公告、用户启停和统计（2026-10-25），保留历史 A7-A8-v1 契约标识。完整订单、预约、评价和举报处理仍待接入；范围见 C_LOCAL_INTEGRATION.md。当前部署包不作为全组最终验收通过证明。

## 首次准备

1. 安装 JDK 25，团队基准 25.0.2；使用 MySQL 8.0.46。部署包直接运行 JAR，无需 Maven；源码开发使用 Maven Wrapper 3.9.11。
2. 解压 campus-market-release.zip 到普通目录。包含 app/campus-market.jar、source/campus-market-starter.zip、scripts/start-release.ps1、数据库创建脚本、说明和 RELEASE_MANIFEST.json。
3. MySQL 本机服务启动后，由维护人员执行 database/00-create-database.sql。另建应用账号并只授予该库权限，不使用全局 root 账号作为日常应用身份：

```sql
CREATE USER 'campus_app'@'localhost' IDENTIFIED BY '替换为自己的本地密码';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
    ON campus_market.* TO 'campus_app'@'localhost';
```

4. 复制 .env.example 为 .env.local，填写本机 DB_HOST / DB_PORT / DB_NAME / DB_USERNAME / DB_PASSWORD；不要回传该文件。正式库没有示例业务数据或默认管理员密码，校园区域由 C 配置实际地点。

## 每次启动

先启动自己的 MySQL 服务或绿色实例，再在部署包根目录运行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-release.ps1 -Profile mysql
```

保留该终端，浏览器访问 http://127.0.0.1:8080/。Ctrl+C 停止应用；MySQL 模式账号及资料保留。此命令只给当前 PowerShell 子进程放行脚本，不修改系统永久执行策略。脚本先检查 JAR 哈希及 Java 25，再从 .env.local 读取配置，默认绑定本机地址。

8080 已被自己的另一个实例占用时，可以先停止旧实例，或显式换端口：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-release.ps1 -Profile mysql -Port 8081
```

随后访问 http://127.0.0.1:8081/，验证命令使用相同端口。不要仅凭 URL 端口判断数据库模式，以启动参数和日志为准。

只看样式、无需持久化时可以显式使用 -Profile preview。该模式停止后清空账号、恢复码及业务数据，不能作为持久化验收。

注册、检索、收藏求购和恢复码的具体操作见 USER_GUIDE.md。

需要组员远程访问时，按 SHARED_SITE.md 使用三账号密码保护入口与 Cloudflare 穿透。组长当前协作站已配置独立持久化 MySQL，可用 start-team-site.ps1 启动和发布；不要删除 .run/shared-mysql/data。只开启穿透不会让另一个 preview 实例变为持久化。

## 升级与保留数据

在停止旧应用并备份本机 MySQL 后，把新包解压到独立目录，配置同一数据库。启动由 Flyway 增量迁移，不删除数据库或 flyway_schema_history，不修改已执行迁移。当前源码共十二条迁移：V001—V004、V004_1、V005、V005_1、V005_2、V007、V008、V009、V010。V006 未使用；以实际已执行历史和校验和核对，不能仅按文件名推断状态。V010 只提升统计边界时间精度，原迁移文件保持不变。

恢复码是一次性凭据，请本人保存，不截图回传。旧账号登录后到账号安全页面凭当前密码领取；同时失去密码和恢复码的账号不能凭昵称或公开联系方式自动重置，应走受控人工核验。

上传模块合入后，升级也必须保留它约定的上传目录及对应数据库记录；当前包不携带个人上传、数据库数据目录、密码或任何真实账号数据。

## 源码构建与独立检查

从 source/campus-market-starter.zip 解压源码，在项目根目录运行：

```powershell
.\mvnw.cmd verify
pwsh -File .\scripts\verify-delivery.ps1 -UseVerifiedBuild
.\scripts\package-release.ps1 -UseVerifiedBuild
```

verify-delivery 需要 PowerShell 7、Node.js 24、MySQL Server 程序，默认独立数据库端口 33307、应用端口 18081；可传 MySqlBin / DatabasePort / ApplicationPort。它创建临时实例，检查用户、商品公告、收藏求购、恢复码与数据契约，结束停止自建进程，不连接开发库。UpgradeFromJar 可指向四迁移旧版 JAR 补真实升级测试。

package-release 不传 UseVerifiedBuild 时先运行完整 Maven verify；传入时仍检查源码、JAR 和各测试报告的新旧关系，拒绝直接打包未验证的旧 JAR。失败、错误、空套件、报告缺失或非预期跳过仍会阻止打包。只有四组 MySQL 专用测试（TradeStateServiceMySqlIntegrationTest、ProductGalleryMySqlIntegrationTest、TradeAccountWaitMySqlIntegrationTest、CIntegrationMySqlTest）因为未设置对应的 b1.mysql / b2.mysql / b2.review.mysql / c.mysql 开关而整组跳过时允许打包；这不代表它们已通过，也不代替独立 MySQL 验收。清单和下载页分别记录实际通过数与跳过数。部署包内清单记录 JAR、源码和文档哈希。结果位于 output/a7-a8-verification；不把本机证据或凭据放入源码包。

## 常见启动问题

- 数据库连接失败：确认 MySQL 实例已启动，核对 .env.local 的主机、端口、库和应用账号权限。
- 首页空商品：正式库不自动插示例商品，需 B 发布、C 审核；空页面不等于程序未启动。
- 求购没有校园区域：先完成 C 的有效区域配置，不硬编码区域编号，不往正式库执行测试种子。
- 页面显示购买/举报暂未开放：对应真实服务尚未合入，按 A7_INTEGRATION.md 和 ANNOUNCEMENT_REPORT_INTEGRATION.md 接入。
- JAR 哈希不一致：重新解压原包，核对来源。开发后重新 verify 和 package-release，不修改清单绕过检查。
- Flyway 校验失败：保留日志与历史记录，核对成员迁移编号和执行顺序后修复；不要删库或清历史掩盖问题。
