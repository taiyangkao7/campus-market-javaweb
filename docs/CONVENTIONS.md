# 公共开发规范

## 身份与权限

- 唯一 Session 键为 `SessionKeys.CURRENT_USER`，值为 `SessionUser(id, nickname, role)`；不再分别维护 userId、role 等重复键。
- `SessionUser` 不含密码或联系方式。编号和角色取自数据库，禁止从表单传入后直接写 Session。
- 所有 Controller 方法默认要求登录；公开入口必须使用 `@PublicEndpoint`。敏感操作不要放进标有该注解的 Controller 类。
- `/admin/**`、`/api/admin/**` 以及 `@AdminRequired` 方法或类始终要求数据库中的管理员角色，公开注解不能覆盖。
- 每次携带登录态的请求重新查询账号启停和角色；账号被停用或删除时使 Session 失效。业务 Service 仍须核验资源归属、参与关系和当前状态。
- 注册登录模块接入时先验证账号、启停状态和 `PasswordEncoder.matches`，再调用 `SessionManager.establish`，该方法更新会话标识。退出通过 POST + CSRF，调用 `invalidate`。
- 当前注册、登录和本人资料已实现于 `module/user`。表单只绑定白名单字段，并禁用 Spring MVC 请求头到字段的自动绑定；不要把角色、编号、账号状态或密码哈希放入可编辑表单 DTO。
- 联系方式只用于本人资料维护；公开 DTO 与 SessionUser 不携带。订单联系人功能接入时必须先核验有效订单及双方参与关系，禁止复用本人资料接口传入任意目标编号。
- Spring Security 当前负责 CSRF 和安全头，身份与授权由 MVC 认证组件负责；不另开 Basic Auth 或默认 Security 登录。
- 所有写操作使用 POST；Thymeleaf 表单使用 `th:action` 自动附加 CSRF，Ajax 使用 `Campus.request`。令牌过期统一返回 40301。

## 分层与公共组件

- Controller 绑定请求、执行 Bean Validation、组织页面或 JSON；Service 检查权限、归属和状态，处理事务；Repository 使用 JdbcTemplate 参数绑定。
- SQL 条件值使用 `?` 参数；排序字段由固定枚举 / 白名单选择。公开商品可见性由后端 SQL 固定约束。
- 页面通过 `Model` 传递 `viewModel`、`errorMessage`、`fieldErrors`；公共建议还支持 `successMessage`。列表视图保留筛选条件。
- 页面模型与 Session 使用相同的 `currentUser` 含义；不要把数据库实体或密码哈希直接返回页面或 JSON。
- Controller 默认不声明事务。订单等多表变更由 Service 的 `@Transactional` 方法统一处理；跨模块调用相同 Service，禁止旁路更新状态。
- 金额统一使用 `BigDecimal` / `DECIMAL`；业务编号使用 Java `long/Long` 与 SQL `BIGINT`。
- 分页使用 `PageRequest.of(page, size)`；默认第 1 页、12 条，上限 100 条，非法值报 40000。SQL 使用 `LIMIT ? OFFSET ?`，offset 为 long。空列表返回 `items: []`、`total: 0`。
- `PageResult` 包含 items、total、page、size、totalPages、hasPrevious、hasNext。默认排序为发布时间倒序、编号倒序；热门按去重收藏人数倒序，再按发布时间、编号倒序。
- JSON 固定为 `ApiResponse` 的 `code/message/data`，成功码 0。HTTP 状态反映结果，禁止全部返回 200。
- 预期业务失败抛 `BusinessException(ErrorCode)`；不要把数据库异常文本、堆栈或请求敏感字段返回前端。

## 统一状态

数据库保存枚举英文名称，页面使用枚举 `label()`；不得新增另一套数字状态映射。

- 角色 `Role`：USER、ADMIN。
- 审核 `AuditStatus`：PENDING、APPROVED、REJECTED、BLOCKED。
- 商品 `ProductTradeStatus`：ON_SALE、ORDERED、SOLD、OFF_SHELF。
- 订单 `OrderStatus`：PENDING_CONFIRMATION、WAITING_HANDOVER、COMPLETED、CANCELLED、REJECTED、ADMIN_CLOSED。
- 求购 `WantedStatus`：OPEN、RESOLVED、CLOSED。
- 举报 `ReportStatus`：PENDING、PROCESSED、DISMISSED。
- 公告 `AnnouncementStatus`：DRAFT、PUBLISHED。

审核、商品和订单状态各自保存。不得使用商品状态替代订单处理进度；有效订单锁定关系按需求报告由交易模块维护。

## 页面接入

公共模板为 `fragments/layout :: page(title, content)`。新页面可参考 `home.html`，传入 pageTitle、activeNav 和页面主体。当前布局提供导航、登录状态、CSRF 元信息、提示区域、页脚及窄屏布局。

尚未实现的商品发布保持禁用；个人中心收藏/求购已接真实数据，商品/订单/评价通过 A7 MemberActivityPage 对接 B 的真实页面，标识按实际 Bean 注册情况显示。购买 HTML 入口调用 ProductPurchase，缺真实服务时保持暂未开放，不伪造记录或统计。错误页统一为 `error/status.html`，覆盖 400、401、403、404、405、409、413、415、500、503。账号/资料/求购字段错误返回原表单，密码不回填。表单复用 common.web.FormSupport，严格白名单并禁用请求头绑定；含路径变量的表单用 fields(binding, request) 排除服务端路径编号，客户端同名编号仍拒绝。

## 数据库与协作

- MySQL 初始化通过 Flyway 自动执行 `db/migration/VNNN__description.sql`。已共享执行的迁移不修改，追加新脚本；团队先协调编号。
- V001 为用户与字典基础表，V002 为初始分类，V003 为商品、收藏和公告的共享查询结构。后续商品管理/收藏写入/公告管理复用这些表，以新迁移扩展。V003 的字段与交接说明见 CATALOG_FEATURES.md。
- V004 为 A 的求购/留言结构，A5 已实现求购写入，留言尚待分工；V005 预留 B 的订单/变更/评价/日志，V006 预留 C 的举报/管理日志。A5 不新增迁移、不改旧迁移。B/C 草案只在 database/design，不由 Flyway 执行。V007 起先登记再编号；完整约定见 DATA_STATE_CONTRACT.md。
- 2026-10-13 A2 扩展新增 V004_1（004.1），位于 V004 与 B/C 预留之间，当前五条迁移。新增恢复码摘要/有效期/失败计数/锁定时间和凭据版本，禁止记录明文恢复码；密码重置后旧会话和旧 Service 身份的版本必须被拒绝。SessionUser 对外 JSON 仍为原三字段；登录态只能由认证服务建立。
- 预览 / 测试专用 H2 初始化与 MySQL 脚本分别维护；MySQL 的锁、事务、并发、约束和索引验收必须在 MySQL 执行。
- 用户注册不可设置 ADMIN；管理员由受控脚本建立，密码必须经 BCrypt 生成。
- 本地配置、凭据、上传文件、构建缓存和运行产物不提交。
- 功能分支开发；提交前运行 `mvnw verify` 和本人模块自测。公共文件、pom 和公共状态变更先与工程负责人协调。
- 每周至少一次全流程联调；记录接口版本、前置数据、预期、实际、负责人和复测结论。
