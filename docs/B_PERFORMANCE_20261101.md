# 100件商品、10个会话的性能样本

本轮新增可复现的TradePerformanceMySqlTest和Windows入口scripts/measure-trade-performance.ps1。工具通过真实TCP/HTTP访问嵌入式Tomcat，真实登录取CSRF和Session，不使用MockMvc，不读取真实账号密码。

## 数据和负载定义

独立库固定为本机campus_market_b_performance_test。Spring上下文初始化器在创建数据源和运行Flyway之前核验URL，仅允许127.0.0.1、合法端口、上述固定库名及固定时区参数。单元测试覆盖业务库、其他测试库、远程、多主机、附加参数和非法端口的拒绝。

表迁移后，工具要求users、products、orders、reviews为空、样本区域编号未占用。创建10个合成用户，每人10件商品共100件；使用真实服务将其中20件下单、接单、完成并评价，最终80件在售、20件已售、20条评价。每人有2条收到和2条发出评价、4条参与订单。测量完按固定样本编号清理，保留库结构；不会DROP数据库。

10位用户各建立独立HttpClient和Cookie容器，真实登录。每人先顺序预热7个入口各3次，共210请求不计入；随后10个固定工作线程在屏障后同时启动，每位用户每入口20次，闭环最多10个未完成请求，总计1400次、每入口200次。每个线程收到并校验响应后才发下一次，不是每秒强制注入的开放式压力模型。

| 测量名称 | 请求 |
| --- | --- |
| catalog-html | GET /product/list |
| product-html | GET /product/detail/{本人在售商品} |
| seller-reviews-html | GET /seller/{本人编号}/reviews |
| orders-html | GET /user/orders |
| received-html | GET /user/reviews/received |
| orders-api | GET /api/user/orders，校验total=4、code=0 |
| received-api | GET /api/user/reviews/received，校验total=2、code=0 |

每次检查HTTP200及预期页面文本/JSON，适用入口还检查Cache-Control含no-store；不会把返回登录页的HTTP200当作成功。报告保留每条请求时间、字节数、状态、校验结果、p50/p95/p99、最大值、均值、总吞吐与实际在途峰值。分位采用排序后nearest-rank，毫秒计时截至完整响应体收到，响应内容校验不计入单请求时间。总耗时包含闭环中的校验和调度。

## Windows自行复现（普通使用无需运行）

此流程会创建并使用独立测试库，须先在MySQL查询窗口以有权限账号执行；不要粘进PowerShell：

```sql
CREATE DATABASE campus_market_b_performance_test CHARACTER SET utf8mb4;
-- 使用你自己的独立测试账号，并授予该库的建表、迁移和读写权限。
-- 不要给测试账号其他业务库权限，也不要导入真实业务数据。
```

在IDEA PowerShell终端设置测试账号环境变量。密码为你创建测试账号时自己设置的密码；下面是提示文字，不能原样当密码使用：

```powershell
Set-Location -LiteralPath 'D:\javaweb大作业\campus-market'
$env:DB_USERNAME = '你自己的测试账号'
$testSecret = Read-Host '独立测试账号密码' -AsSecureString
$testCredential = New-Object System.Management.Automation.PSCredential($env:DB_USERNAME, $testSecret)
$env:DB_PASSWORD = $testCredential.GetNetworkCredential().Password
powershell -ExecutionPolicy Bypass -File .\scripts\measure-trade-performance.ps1 -DbPort 3306
Remove-Item Env:DB_PASSWORD
```

工具另启随机HTTP端口，无需指向8081；不加载.env.local或DB_NAME，不会向当前运行网站发压力。需JDK25、项目Maven Wrapper及MySQL。成功结果为target/performance/trade-performance.json。每次入口脚本先清除上一次生成报告，失败不能沿用旧报告。测试默认条件跳过，构建守卫已登记b.performance.mysql，不会重现BUILD SUCCESS却不能打包的问题。

## 结果与边界

本轮真实数据将在B_TEST_REPORT_20261101.md与docs/test-evidence/performance-20261101记录。这里测量单机回环HTTP完整响应，并非浏览器首屏：不包含图片/CSS/JS加载、渲染、真实网络或手机。数据量100件，不能推断大规模容量；负载只读，登录/造数/预热不计入，没有写入吞吐结论。延迟仅记录，不设易抖动的构建断言；若某次超过目标应先记录环境和瓶颈，再决定优化。

浏览器现有measure-page-performance.mjs仍作为另外的页面加载工具，本轮不接管已有浏览器会话。Windows本机、三机、手机和共享站尚待各成员实际验收。
