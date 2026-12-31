# A3 数据、状态与接口交接基准

版本：A1-A3-v1，2026-10-12。A 已整理并提供可执行设计；B、C 的设计评审和三人签认仍待完成。下文“拟定”接口没有 Controller，不可当作已实现接口调用。现有接口以 API_CONTRACT.md 为准。

A5-v1 更新：收藏与求购（含共享管理关闭 API）已实现，现行 DTO/路由见 FAVORITE_WANTED_FEATURES.md。留言与 B/C 其余接口仍为拟定。求购本人 DTO 实际采用嵌套 post，管理关闭增加 changed 幂等标识；不改变现有数据表及状态。

A6-entry-v1 更新（2026-10-13）：A 已提供举报 HTML 入口与 `ProductReportSubmission` 接入接口，C 的真实实现、JSON API 与 reports 正式迁移仍待交付。该次更新保留 V001—V004，无新增迁移；路由归属和接入校验见 ANNOUNCEMENT_REPORT_INTEGRATION.md。后续新回执已补两人 JDK 25 与 V004 阶段验证，当前恢复码基线的 V004_1 与源码标识仍待补核，见 TEAM_VERIFICATION_RECEIPTS.md；B1/C1 契约仍待共同签认。

## 1. 表和迁移由谁维护

2026-10-13 A2 找回扩展：新增 **V004_1__account_recovery.sql**，Flyway 版本 004.1，执行顺序 V004 → V004_1 → V005 → V006。当前正常启动共五条迁移；没有改写 V001—V004，没有占用 B/C 预留编号。新增 users.credential_version、recovery_code_hash、recovery_code_expires_at、recovery_failed_attempts、recovery_locked_until；码摘要 64 位十六进制，单用户一份，版本非负。旧用户版本为 0、码为空，原资料和密码保留。SessionUser 内部版本用于重置后撤销旧会话，模块认证须使用数据库版本。详见 USER_FEATURES.md、A1_A6_PROGRESS.md。

- V001 用户、分类、区域；V002 初始分类；V003 商品、收藏、公告。已经共享，禁止改写校验和或重复建表。
- **V004：A，已纳入 Flyway。** 新增 wanted_posts、product_messages；求购页面/写入/权限已在 A5 实现，留言仍只有结构、归属待 J1 确认。
- **V005：预留给 B。** orders、order_action_logs、order_change_requests、reviews，以及 products.current_order_id 外键。审核与强制下架的业务 Service 归 B 维护，C 调用。
- **V006：预留给 C，依赖 V005。** reports、admin_action_logs。用户/字典/公告管理复用已有表；审核历史也使用 admin_action_logs，不另建重复状态表。
- B/C 可执行草案位于 database/design/shared-modules-v1.sql，**不在 Flyway 目录，不随正常启动执行**。评审后按上面归属拆成正式迁移。临时 MySQL 检查会执行整份草案，不能在已有业务库手工执行。
- 后续 V007 起由 A 统一登记后分配。若 B/C 原设计不同，先评审字段和依赖，再新增迁移；不私自抢号，不删除 flyway_schema_history，不用 repair 掩盖修改历史脚本。

B/C 将草案转为正式迁移时，同时补齐 db/preview/schema.sql 的 H2 对应结构及本人业务测试；MySQL 生成列、并发和事务仍以独立 MySQL 复测为准。不要仅把 SQL 拷到迁移目录就视为模块交付。

编号统一 BIGINT/Long，金额 DECIMAL(10,2)/BigDecimal，非负、最多两位小数，最大 99999999.99。不允许浮点金额。所有用户、字典、商品、订单引用都有外键；禁止级联删除交易历史。软停用字典和用户，保留历史名称及关联。

MySQL 8.0.46、InnoDB、utf8mb4；时间按 Asia/Shanghai 解释，DTO 输出 ISO 8601 +08:00。预约 DATETIME 存业务当地时间，接口必须有偏移并转为业务时区。MySQL TIMESTAMP 有取值范围，禁止用 2099 年伪造测试时间。

## 2. A 负责的数据设计

### 收藏 favorites（V003）

- user_id、product_id、created_at；组合唯一 uk_favorites_user_product，按 product_id/user_id 聚合热门。
- 添加仅限当下 APPROVED + ON_SALE 的商品，身份来自 Session。重复添加幂等成功，不能用重复插入增加热度。取消用 user_id + product_id 条件删除，重复取消成功。
- 商品失效不删收藏；本人列表返回 favoriteId、productId、available、unavailableReason。失效时 title/image/price 等商品内容置空，只提示“商品暂不可查看”，不绕过公开查询泄露被屏蔽内容。
- favoriteCount 为全部当前收藏的不同用户人数，非最近七天增量；加入/取消后实时变化。本人列表按收藏时间、收藏编号倒序。

### 求购 wanted_posts（V004）

- user_id、title(1—120)、category_id、budget、area_id、description(1—2000)、status、created_at、updated_at；文本去首尾空白，拒绝纯空白及控制字符，输出转义。
- closed_by、close_reason、closed_at 记录本人或管理关闭；resolved_at 记录解决时间。管理员原因必填 1—300，本次关闭追踪直接保存在同一行。C 接独立管理日志时在同一外层事务调用 A5 服务，只在 changed=true 时追加，失败整体回滚。
- 默认 OPEN。公开列表/详情仅 OPEN，按 created_at/id 倒序；仅本人列表可以查看本人 RESOLVED/CLOSED。不输出联系方式和账号。
- OPEN 可由本人修改、转 RESOLVED 或 CLOSED；终态不能修改或恢复。管理员可关闭 OPEN，不能代用户标记解决。历史求购使用停用字典时仍可查看，新建/修改必须选择有效字典。
- 索引 ix_wanted_public(status,created_at,id)、ix_wanted_user(user_id,created_at,id)。类别、区域组合查询按需求量后续评估索引，不提前承诺全量搜索性能。

### 留言与卖家回复 product_messages（V004，功能归属待确认）

- product_id、author_id、parent_id（根留言为空）、content(1—300)、created_at；hidden、hidden_by、hidden_reason 用于管理屏蔽和留痕。
- 登录用户仅能对公开且在售的商品发根留言；卖家只能回复自己商品下的根留言。回复必须属于同一商品、parent 必须为根，不允许多层递归回复。
- 数据库 parent 外键兜底存在性；“同一商品、仅卖家、根留言未屏蔽”必须由 Service 校验，外键不能替代业务授权。
- 根留言分页按 created_at/id 倒序，每页 12；每个根的回复按 created_at/id 正序另取，不直接 join 后 LIMIT 导致分页重复。根屏蔽时连同回复不公开，商品失效后整个留言列表不公开。
- 公开字段 messageId、productId、parentId、authorNickname、sellerReply、content、createdAt，禁止 authorId 对应的联系方式。是否保留此功能由 J1 确认；当前没有留言页面或接口。

## 3. B/C 草案重点和数据库兜底

完整类型、外键、索引、CHECK 见可执行 SQL；这些表尚未进入正常运行库。

- **orders（B）：** product_id、buyer_id、seller_id、title_snapshot、price_snapshot、status、meeting_area_id/time、completed_at、ended_at、created_at/updated_at。买家必须不等于卖家；标题和价格从锁定后的商品读取，禁止客户端传价格。completed_at 只在买家完成时写。
- orders.active_product_id 为生成列，仅两种有效状态取 product_id，其他取 NULL；唯一索引确保同一商品最多一个有效订单，同时保留多条取消/拒绝历史。不得把 product_id 本身设为全表唯一。
- products.current_order_id 指向占用商品的有效订单，COMPLETED 也清空，保留 orders.product_id 查历史。数据库外键只保存在性；“指向本商品订单、状态匹配”由事务保证。
- **order_action_logs（B）：** order_id、actor_id、action、from_status/to_status、reason、created_at。只追加，与状态同事务，失败不留“成功”日志；不存密码、完整联系方式或请求原文。
- **order_change_requests（B）：** kind=CANCELLATION/APPOINTMENT；状态 PENDING/ACCEPTED/REJECTED/VOIDED，requester_id、responded_by/at、reason、proposed_area_id/time。统一每单至多一份待确认变更，生成列唯一索引兜底。取消申请不填新预约，预约申请必须填区域和时间。对方确认前不覆盖 orders 的有效预约；终态将未处理申请 VOIDED。
- **reviews（B）：** order_id 唯一、author_id、score(1—5)、content(1—300)、hidden/hidden_by/hidden_reason、created_at。只有已完成订单的买家能新增，数据库唯一约束兜底重复评价；权限和订单完成条件由 Service 负责。
- **reports（C）：** reporter_id、product_id、reason(1—300)、status、handled_by、handling_note、handled_at、created_at。生成列只对 PENDING 建用户商品组合唯一，处理后可接受新的举报，历史保留；不能用全历史组合唯一阻止再次举报。
- **admin_action_logs（C）：** actor_id、resource_type/id、action、before_state/after_state、reason(1—300)、created_at。管理员权限由 Service 重新核验，不靠 actor_id 外键判断角色。
- 公告沿用 V003 的纯文本 title/content、DRAFT/PUBLISHED、published_at。正文拟定 1—10000，标题 1—120；发布写发布时间，撤回改 DRAFT，公开查询已过滤未来发布时间。

## 4. 商品与订单状态规则（供三人评审）

公开可见始终满足 **audit_status=APPROVED 且 trade_status=ON_SALE**。列表、详情、收藏新增、留言新增和下单分别重新检查；旧页面不获得永久授权。

1. 发布：卖家身份取 Session，PENDING + ON_SALE + current_order_id=NULL，实际不可公开。
2. 审核：管理员只能把 PENDING 改为 APPROVED 或 REJECTED，记录原因和操作者；通过更新 published_at，含重新审核通过，前台“发布时间”指最近一次审核通过时间。重复同决定返回现状，不重复记日志；决定相反或状态已变化报 40900。
3. 编辑：只允许本人、无有效订单、非 SOLD；标题、价格、说明、图片、分类/区域、教材信息修改都重新 PENDING。BLOCKED 不允许本人恢复，必须管理复核；卖家不能直接写审核状态。
4. 本人下架：无有效订单且非 SOLD/BLOCKED 时转 OFF_SHELF；重新发布重新 PENDING + ON_SALE，不能绕过审核。ORDERED 期间禁止卖家单方编辑、下架和重发。
5. 下单：公开商品且 current_order_id=NULL，买家非卖家。订单 PENDING_CONFIRMATION，商品 ORDERED，设置 current_order_id，保存快照和日志，一次事务完成。
6. 卖家接受：本人卖家，PENDING_CONFIRMATION → WAITING_HANDOVER，商品继续 ORDERED。卖家拒绝：PENDING_CONFIRMATION → REJECTED；申请阶段买家取消：PENDING_CONFIRMATION → CANCELLED。
7. 交接阶段取消：WAITING_HANDOVER 的任一方提交 CANCELLATION 待确认申请，对方接受才转 CANCELLED；拒绝只结束申请，订单和有效预约不变。申请者不能自批。提交申请本身不得解锁商品。
8. 取消/拒绝恢复：锁定产品后检查它仍 APPROVED、仍 ORDERED、current_order_id 仍等于该订单，才恢复 ON_SALE 并清空关联；任一条件冲突不强行恢复，返回冲突并回滚，交管理员处理。不假设 ORDERED 商品天然可恢复。
9. 完成：仅买家在 WAITING_HANDOVER → COMPLETED，写 completed_at/ended_at、商品 SOLD、清空 current_order_id、作废待确认变更、追加日志，同事务。卖家和管理员不能代完成。
10. 强制下架：管理员原因必填；无有效订单时 BLOCKED + OFF_SHELF；有未完成订单时订单 ADMIN_CLOSED + ended_at、商品 BLOCKED + OFF_SHELF + 清空关联、作废变更、两类日志同事务。SOLD/COMPLETED 历史保留，只可屏蔽公开内容，不改成未成交。
11. 终态 CANCELLED/REJECTED/COMPLETED/ADMIN_CLOSED 不再接受另一种转移。相同已成功动作按角色检查后返回现状，不重写时间或新增日志；不同目标返回 40900。新建订单重复点击在已有有效订单时 40900，不能创建第二单。
12. 不设自动超时取消、自动退款、网上支付或物流流程。

### 事务执行顺序

所有商品/订单写动作由 B 的同一个事务 Service 维护，C 不另写 UPDATE。按 **商品 → 订单 → 变更记录 → 日志** 加锁。通过只读查找获得 productId 后，必须在锁后重新核验订单归属和关联，不能使用锁前快照判定授权。

下单可先执行以下条件更新；数据库事务锁会串行同商品竞争。必须检查影响行数为 1，随后插入订单、设置 current_order_id、写日志；任一步失败抛运行时异常或配置 rollbackFor=Exception，全部回滚。

```sql
UPDATE products SET trade_status='ORDERED'
 WHERE id=? AND seller_id<>? AND audit_status='APPROVED'
   AND trade_status='ON_SALE' AND current_order_id IS NULL;
```

MySQL 原型验证两买家竞争、注入失败后的商品/订单/日志回滚、取消后新单和旧请求不能解锁新单。原型中的存储过程仅为测试工具，生产实现应为 JdbcTemplate + Spring Service；没有验证 B/C 尚未编写的真实 Controller 权限及全部并发组合。

### 联系方式与账号停用的拟定白名单

- 当前仅本人资料可返回本人联系方式，继续保持。交易接口只能按 orderId 读取，禁止任意 userId 查询。
- **建议 J1 采用：只在 WAITING_HANDOVER 开放对方当前联系方式。** 查询者必须是 buyer/seller，双方账号有效、商品仍 ORDERED 且 current_order_id 对应该订单。PENDING_CONFIRMATION 及所有终态（含 COMPLETED）均拒绝；不存在 40400，非参与者或状态不允许 40300。不存联系人快照，响应 Cache-Control: no-store。
- 完成后双方如需保留联系方式，应在 J1 单独修改白名单并确定期限；当前不擅自实现无限期访问。这是待评审方案，并非用户已确认政策。
- 账号停用立即阻止其新请求，保留历史订单。**拟定不自动改变全部订单**：C 的停用结果列出受影响有效订单，管理员逐单显式管理关闭并记录原因；另一方仍可依法取消待确认订单。WAITING_HANDOVER 不能由一方单独取消，交管理员处理或恢复账号后协商。不得静默删订单或把停用视为已完成。

## 5. A5 接口基准：收藏/求购已实现，留言仍拟定

以下业务写接口统一 POST + 登录 + CSRF，JSON 请求 application/json，严格 DTO 白名单；未知业务字段报 40000。编号正 Long；文本去首尾空白、纯文本转义。未登录 40100，非本人 40300，不存在 40400，状态/唯一竞争 40900；数据库故障 50300。成功仍为 ApiResponse(code=0,message,data)。

- POST /api/favorites/add，body={productId}，A；重复收藏返回 {productId,favorited:true}，不可公开商品 40400。
- POST /api/favorites/remove，body={productId}，A；只按本人条件删除，返回 {productId,favorited:false}，重复取消成功，不接受 favoriteOwnerId。
- GET /api/user/favorites，A；本人，page（默认 1，固定 12），返回 PageResult<OwnFavorite>，字段见第 2 节，createdAt 带偏移。
- GET /wanted/list、/wanted/detail/{id}（HTML），GET /api/public/wanted、/api/public/wanted/{id}（JSON），A；公开仅 OPEN；列表 keyword≤80、categoryId、areaId、minBudget/maxBudget、page，可组合、固定 12，金额验证沿用商品筛选。
- PublicWanted={id,title,categoryId,categoryName,budget,areaId,areaName,description,ownerNickname,createdAt}；不含联系方式。本人 DTO 为 {post:PublicWanted,status,updatedAt,resolvedAt,closedAt,closeReason}，不暴露其他用户私有信息。
- POST /api/wanted/create，A；body={title,categoryId,budget,areaId,description}，全部必填、边界见第 2 节。成功 {wantedId,status:"OPEN"}；无效或停用字典 40000。
- POST /api/wanted/{id}/update，A；body 同创建，仅本人 OPEN，成功 {wantedId,status}。
- POST /api/wanted/{id}/resolve、/close，A；无业务参数，仅本人 OPEN，返回现状；重复同操作成功，不同终态 40900。
- GET /api/user/wanted，A；本人，page、可选合法 status，PageResult<OwnWanted>。
- GET /api/public/products/{id}/messages，拟定 A；公开商品才可查，page，PageResult<根留言>；回复单独 GET /api/public/messages/{id}/replies，同样检查商品/根可见性，固定 12。
- POST /api/products/{id}/messages，拟定 A；body={content}，登录，公开在售商品；成功 {messageId}。
- POST /api/messages/{id}/reply，拟定 A；body={content}，仅商品卖家、根留言有效且商品公开；成功 {messageId}，第三人 40300、失效目标 40400。

## 6. B 拟定接口

统一 JSON 和权限错误同上；商品上传单独 multipart；路径 actor 一律 Session，无客户端 buyerId/sellerId/priceSnapshot。

- POST /api/products/create；body={title,categoryId,areaId,price,conditionText,description,imagePath?,courseName?,major?,edition?,isbn?}；成功 {productId,auditStatus:"PENDING",tradeStatus:"ON_SALE"}。title 1—120、conditionText 1—40、description 1—2000，教材 courseName/major≤80、edition≤40、isbn≤20；金额规则同第 1 节，有效字典。
- POST /api/products/{id}/update；body 同创建，仅本人可编辑状态，成功商品状态摘要；/off-shelf、/republish 无业务参数，按第 4 节。
- POST /api/products/images；multipart 字段 file，单图≤5MB、请求≤6MB，与现有配置一致；拟定允许 JPEG/PNG/WebP，校验真实解码/尺寸和 MIME，随机服务器文件名，禁止 SVG/脚本/客户端路径。返回 {imagePath}，同源 /uploads/；发布时验证图片属于当前用户。上传记录和孤立文件清理由 B 在 B1 补充，不接受任意路径写文件。
- GET /api/user/products；本人，page、可选 auditStatus/tradeStatus 合法枚举，PageResult<OwnProduct>（公开字段加本人状态及审核原因，不包含账号隐私）。
- POST /api/orders/create；body={productId}，成功 {orderId,status:"PENDING_CONFIRMATION"}。本人商品 40300，不可交易/并发占用 40900，不存在 40400；预约单独交接，不要求 A7 传价格或卖家。
- POST /api/orders/{id}/accept、/reject；卖家；reject body={reason}（1—300），accept 无业务参数；状态规则见第 4 节，返回 {orderId,status}。
- POST /api/orders/{id}/cancel；买家，body={reason}（1—300）；仅待确认直接取消。交接状态必须走变更申请，不能调用此接口单方解锁。
- POST /api/orders/{id}/changes；任一参与者，WAITING_HANDOVER；body={kind,reason?,meetingAreaId?,proposedTime?}。取消原因必填；预约区域有效、时间为带偏移 ISO 8601 且晚于服务端当前时间，先转换 +08:00；返回 {requestId,status:"PENDING"}。存在待处理申请 40900。
- POST /api/order-changes/{id}/accept、/reject；仅另一参与者；无业务参数；同事务生效或结束申请，返回 {requestId,status,orderId,orderStatus}。预约初次设置也走提议/确认，以免一方直接约定双方时间。
- POST /api/orders/{id}/complete；仅买家 WAITING_HANDOVER，无业务参数，返回 {orderId,status:"COMPLETED"}。
- GET /api/user/orders；本人参与订单，page、status 可选，PageResult<OwnOrder>；GET /api/orders/{id} 仅参与者，返回 id/productId/titleSnapshot/priceSnapshot/status/partyRole/meetingAreaId/meetingAreaName/meetingTime/createdAt/completedAt 及待确认变更摘要。响应不自动包含联系方式。
- GET /api/orders/{id}/contact；按第 4 节白名单，data={orderId,counterpartyNickname,contact}；联系方式为空可正常返回 null，不能越权退回读任意用户接口。
- POST /api/orders/{id}/review；body={score,content}，仅已完成订单买家；成功 {reviewId}；重复 40900；GET /api/user/reviews 为本人评价分页，不含被管理隐藏的正文，返回 hidden=true 提示。

B 交付商品状态共享 Service 最小方法：review(actor,productId,decision,reason)、forceOffShelf(actor,productId,reason)。Service 内再次核验管理员与状态；事务包含订单关闭、商品变更和日志。A/C 只调用这些方法，不自行更新相关状态。方法最终包名与签名由 B1 提交确认，本文不创建空实现 Bean。

## 7. C 拟定接口和统计口径

后台 Controller 使用 @AdminRequired 并走同一认证；所有写请求管理员 + CSRF，reason 必填 1—300；查询 page 默认 1、size 默认 12 最大 100，用公共分页对象。

- GET /api/admin/categories、/areas；POST 同路径 /create（{name}），/{id}/update（{name}），/{id}/enable、/disable；name 分类1—40、区域1—60，去空白后唯一；成功 {id,enabled}。不硬删已有引用字典。
- GET /api/admin/users；keyword≤80、enabled 可选；DTO 仅 id/account/nickname/role/enabled/createdAt，不列联系方式或密码。POST /api/admin/users/{id}/enable、/disable，body={reason}，返回 {userId,enabled,affectedActiveOrderIds}；拟定禁止停用本人管理员、无普通注册升权接口。
- GET /api/admin/products，auditStatus/tradeStatus/keyword/page/size；POST /api/admin/products/{id}/approve、/reject、/force-off-shelf，body={reason}，返回 {productId,auditStatus,tradeStatus,closedOrderId?}，调用 B 的事务 Service。
- POST /api/reports/create，普通登录 + CSRF，body={productId,reason}；仅当下公开商品可举报，成功 {reportId,status:"PENDING"}；待处理重复 40900；GET /api/user/reports 只返回本人举报处理结果。
- GET /api/admin/reports，status/page/size；POST /api/admin/reports/{id}/process，body={decision,action,note}，decision 为 PROCESSED/DISMISSED，action 为 NONE/FORCE_OFF_SHELF，note 1—300。DISMISSED 只能 NONE；封禁商品与举报完成及日志同事务，失败整体回滚，不能只把举报标成处理完。
- GET /api/admin/announcements；POST /api/admin/announcements/create、/{id}/update，body={title,content}，创建为 DRAFT；/{id}/publish、/withdraw 无业务参数；成功 {announcementId,status}；发布后编辑拟定先撤回为草稿，避免未经确认立即改公开正文。
- POST /api/admin/wanted/{id}/close 已由 A5 实现，C 接页面或同事务调用同一求购 Service；POST /api/admin/reviews/{id}/hide、/api/admin/messages/{id}/hide 仍拟定，{reason}，调对应所有者 Service，管理记录同事务。留言接口是否做随 J1 结论。
- GET /api/admin/statistics；from/to 为 ISO 日期，含首含尾，服务端转当地 [from 00:00,to+1天 00:00)，默认最近 7 天，拟定上限 366 天、from≤to。统一 data={from,to,timeZone,productCount,completedOrderCount,categoryShares,dailyCompletedOrders}，空数据为 0/[]，失败用统一错误，不用假数据补齐。
- productCount 为 created_at 位于窗口内的全部商品（所有审核/交易状态，页面注明）；completedOrderCount 为 status=COMPLETED 且 completed_at 在窗口内；categoryShares 为窗口内新发布商品按 category_id 的数量/该窗口 productCount，停用类别仍计入；dailyCompletedOrders 按 completed_at 的当地日期补零。分类比例由整数数量计算，不把总和误差当新商品。
- 公开热门继续复用现有 /api/public/products?sort=popular，范围为全部当前收藏，与后台日期统计分开标注；去重收藏人数降序，published_at/id 倒序，始终公开条件过滤。

## 8. 本人页面和公共认证如何接入

2026-10-13 A7-A8-v1 已为 MemberController.activity 提供 MemberActivityPage 接口。B 优先提供三个页面适配器及真实模板/查询，A 保留现有路由外壳；同一 section 不能重复注册。若 B 已实现同路径 Controller，合并时统一交接对应映射并同步可用状态，不能同时保留两份。收藏与求购继续由各自 Controller 接管，详细接口见 A7_INTEGRATION.md。

- A 提供 /user/favorites、/user/wanted 及三个本人路由外壳；B 提供 /user/products、/user/orders、/user/reviews 对应的 MemberActivityPage、真实查询及模板。
- 原有 MemberSection 和个人中心入口保持路径；模板继承 fragments/layout :: page，activeNav="center"，空列表显示真实空状态，禁止展示假数量。
- 私有查询取 SessionManager.require(request)，Service 使用 actor.id() 加 SQL 归属条件；订单按 buyer_id/seller_id 校验，后台操作重新核验角色。不要将 @PublicEndpoint 放整个含写接口的 Controller。

```java
// 接入示意，尚不是已实现的订单接口。
SessionUser actor = sessions.require(request);
return ApiResponse.success(orderService.view(actor, orderId));
// Service 内验证 actor 是本单参与者；仅有“已登录”不能授权查看他人订单。
```

页面表单使用 th:action；Ajax 走 Campus.request 添加 CSRF。禁止另建登录、Session 键、密码编码器、返回格式或数字状态。角色更新在下次请求重新读取数据库，事务内关键写操作还应重新校验操作者有效性；后台停用与交易写入竞争由 B/C 联调覆盖。

## 9. 评审结论如何登记

A3 的本地设计与原型可交付；J1 仍需 B1、C1 提交自己的差异、共同确认。至少回答：V005/V006 草案是否沿用、上传记录方案、留言/回复归属、联系白名单、停用账号订单处理、published_at 定义、统计口径、变更申请单条限制、管理员初始化方式。未答复不视为同意。

管理员初始化由 C1 提供受控本地脚本，使用 BCrypt 和专用管理员账号，不加入公共注册、默认口令或预览后门；此处未代为创建管理员。

复测要分别记录“表约束/原型通过”和“真实 Service/接口/页面联调通过”。本版原型没有证明预约双方确认、联系方式授权、真实管理员页面、评价业务资格或全部竞争操作已经实现。
