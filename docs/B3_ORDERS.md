# B3订单主流程交付说明

日期：2026-10-25。负责人：刘镇强（B）。
基线：组长最新campus-market-starter(7).zip；B3为独立开发增量，未部署共享站。
C统计、审核页面和既有十二条SQL迁移保持原样；成交调用现有StatisticsChartRepository.markSold，
不接管C的统计口径、分母、清零和图表维护。

## 实际实现
- ProductPurchase真实实现：从A现有购买表单进入既有createOrder事务，返回真实订单编号。
- 订单本人列表：MemberActivityPage接入ORDERS，仍由A的MemberController持有/user/orders。
- 订单详情：/order/{id}，显示价格/标题快照、买卖双方昵称、状态和真实操作日志。
- 卖家接受/拒绝；买家申请阶段取消；待交接任一方提出取消、另一方同意或拒绝。
- 仅待交接买家可完成；商品SOLD、清空current_order_id、订单COMPLETED、写完成/结束时间、
  待确认变更VOIDED、操作日志同事务；sold_at由C原方法以微秒写入。
- 重复已成功操作保留原时间、原因和日志；旧订单请求不解锁后来创建的新订单。
- 账号启停、credential_version、参与关系、角色、状态均在服务中复核；JSON和HTML复用Session和CSRF。
- 不返回联系方式；前端输出转义，订单读接口no-store。
- JSON每页12条，可按状态筛选；HTML本人列表沿用A约定，只接受page。

## 表与锁顺序
使用已存在的orders、order_change_requests、order_action_logs和products，无新增迁移。
保留生成列唯一约束，不重复建表。订单/日志原字段精度沿用V005；
统计读取的products.sold_at沿用V010的TIMESTAMP(6)，本轮未擅改其他表精度。

写事务：商品 → 双方账号（编号升序）→ 订单 → 变更记录 → 日志。
首次普通订单查询只用于取得加锁所需编号；加锁后重新核验实际参与人、账号版本、状态与商品关联，
不使用首次快照授权。账号当前读采用已有FOR UPDATE方法，涵盖外层REPEATABLE READ情形。
买家/卖家/价格取数据库；订单快照不随后来商品内容变化。

取消/拒绝恢复商品前，必须同时满足APPROVED、ORDERED、未删除且current_order_id为本订单；
不满足则冲突回滚，不能将违规商品恢复。已结束订单不再进入其他目标状态。

## JSON接口（已实现）

成功统一ApiResponse；业务码沿用40000/40100/40300/40400/40900等。
所有写入要求登录和CSRF，未知JSON业务字段、身份/价格注入及重复/额外查询参数被拒绝。

| 方法与路径 | 参数 | 权限/前置条件 | 成功data |
|---|---|---|---|
| POST /api/orders/create | JSON productId正整数 | 非本人、审核通过且在售 | orderId/productId/status |
| POST /api/orders/{id}/accept | 无业务参数，可空对象 | 卖家，待确认 | orderId/productId/status |
| POST /api/orders/{id}/reject | JSON reason，1—300字 | 卖家，待确认 | 同上 |
| POST /api/orders/{id}/cancel | JSON reason，1—300字 | 买家，待确认；待交接拒绝直接取消 | 同上 |
| POST /api/orders/{id}/complete | 无业务参数，可空对象 | 买家，待交接 | 同上 |
| POST /api/orders/{id}/changes | JSON kind=CANCELLATION、reason | 任一参与者，待交接且无待确认变更 | requestId/status/orderId/orderStatus |
| POST /api/order-changes/{id}/accept | 无业务参数，可空对象 | 另一参与者确认取消 | 同上 |
| POST /api/order-changes/{id}/reject | 无业务参数，可空对象 | 另一参与者拒绝取消 | 同上 |
| GET /api/user/orders | page可选、status可选合法OrderStatus | 当前参与者，不接受userId/size等 | PageResult<OwnOrder> |
| GET /api/orders/{id} | 无参数 | 仅本订单参与者 | order、pendingChange、logs |

OwnOrder字段：id、productId、titleSnapshot、priceSnapshot、status、partyRole（BUYER/SELLER）、
buyerNickname、sellerNickname、meetingAreaName、meetingTime、createdAt、completedAt、endedAt。
pendingChange为null或requestId/kind/status/reason/requestedByMe。
logs为按id正序的id/action/actionLabel/fromStatus/toStatus/reason/createdAt。
时间返回+08:00的ISO格式。不含密码、账号、联系方式、恢复码或完整会话数据。

相对早期拟定文档：详情将字段组织在order对象下，同时提供pendingChange和logs；
以本表和真实Controller为准。没有现存A/C调用者依赖旧的拟定扁平结构。

## HTML入口

A原有POST /product/{id}/purchase继续仅接收CSRF，不新增同路径Controller。
A原有GET /user/orders通过OwnOrdersPage渲染order/mine。
B新增GET /order/{id}，以及表单POST：
- /order/{id}/accept、/reject、/cancel、/complete。
- /order/{id}/changes提交协商取消。
- /order-changes/{id}/accept、/reject处理申请。

HTML写入成功固定重定向订单详情，不接受客户端跳转地址。失败使用已有统一错误页。
买家完成前页面有必选确认框；服务端以账号、参与关系和订单状态决定权限，不依赖按钮隐藏。

## 本轮未实现
- B4强制下架/管理关闭的完整共享事务及C后台按钮、联系人授权。
- B5预约确认；现有changes仅支持CANCELLATION，APPOINTMENT明确拒绝，预约字段保持原样。
- B6评价及本人评价页面。REVIEWS在生产中仍无适配器，A的测试夹具使用该空闲section，
  不把测试适配器算作真实评价模块。
- 真实手机相机、Windows本机操作、三人共同验收及共享站部署。
- 停用账号不自动取消历史有效订单。当前操作者失效不能执行动作；活跃另一方仍可依法取消待确认订单。
  待交接不得单方取消，涉及管理员处置要到B4/C5接通，不能把停用视为已完成。

## 验证与复测
- 原包基线251项报告：217项通过、34项默认跳过。
- 本轮完整verify：299项报告，245项通过、54项默认跳过，0失败、0错误，可运行JAR已生成。
- B3独立常规流程18项、Web10项全部通过。
- 隔离MySQL8.0.46：62项全部通过；其中B3新增23项，
  包括实际完成在清零同秒计入，以及新动作等待期间买家/卖家停用和凭据撤销四种情况。
- 真实内嵌Tomcat18081：15项HTTP检查通过，包含真实四会话登录、发布→审核→购买、
  双方本人页、接受、完成、两阶段取消、拒绝、CSRF、越权及页面转义。
- 浏览器自动化依赖下载失败，因此本轮没有浏览器像素/交互自动化结果；
  HTTP检查不能替代用户在实际浏览器、手机和三台电脑上的操作验收。
- 测试使用本环境独立MySQL3307和合成H2数据；未连接用户或组长业务库，测试进程均已停止。

默认验证：在project/pom.xml所在目录运行 .\mvnw.cmd verify。
不用先启动网站或MySQL；默认跳过的专用测试不能算作通过。

高级MySQL复测由已配置隔离库的成员执行。先沿用团队方式加载DB_HOST/DB_PORT/DB_USERNAME/DB_PASSWORD；
Maven不会自动加载.env.local。准备campus_market_b1_test、campus_market_c_integration_test及测试权限后执行：

    .\mvnw.cmd "-Db1.mysql=true" "-Db2.mysql=true" "-Db2.review.mysql=true" "-Db3.mysql=true" "-Dc.mysql=true" "-Dtest=TradeStateServiceMySqlIntegrationTest,TradeAccountWaitMySqlIntegrationTest,ProductGalleryMySqlIntegrationTest,OrderWorkflowMySqlIntegrationTest,CIntegrationMySqlTest" test

预期62项、0失败、0跳过。测试连接写死隔离库名称，不依赖DB_NAME选择业务库。
C整合测试固定连127.0.0.1；远程测试主机应按团队环境另行核对。
测试初始化沿用团队已验证流程，本交付不提供未经本机历史核对的建库或repair SQL。

## 接下来交接给谁
A：按changes/和before/及review.diff合并本轮20个差异文件，保留其后其他组员的修改；
重新生成最终TEAM_BASELINE及构建/发布证据。project中TEAM_BASELINE是本轮所据父基线，未冒充新的统一发布标识。
C：复核B完成动作会写sold_at且统计照常计入；C代码和SQL未被本轮改动。
B：用户本机双账号操作并保留结果；随后继续B4接口与管理员处置/联系人白名单评审，
再做B5预约和B6评价。

原理参考（实现与团队现有契约一致）：
https://dev.mysql.com/doc/refman/8.0/en/innodb-locking-reads.html
https://dev.mysql.com/doc/refman/8.0/en/fractional-seconds.html
