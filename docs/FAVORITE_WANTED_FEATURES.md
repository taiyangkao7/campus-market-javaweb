# A5 收藏、求购及本人列表

实现与本机验收日期：2026-10-12。接口补充版本 A5-v1；A1-A3-v1 的 B/C 评审状态保持不变。

## 已完成

- [x] 商品详情收藏/取消收藏、登录提示、本人收藏列表、每页 12 条。
- [x] 同一用户商品组合唯一，重复添加/取消幂等；两独立会话并发添加均成功且仅一条记录。
- [x] 收藏新增重新检查 APPROVED + ON_SALE；商品失效保留收藏，但不返回标题、价格、图片或其他非公开内容，可继续取消。
- [x] 求购公开列表/详情、关键词/分类/区域/预算组合筛选、每页 12 条、翻页保留条件、清除筛选和空状态。
- [x] 求购发布/编辑、本人列表和状态筛选；本人 OPEN → RESOLVED/CLOSED，终态不能编辑或恢复。
- [x] 所有写操作 POST + CSRF，后端检查本人归属；JSON 和表单绑定白名单，身份只取 Session。
- [x] 公开 DTO 不含账号、联系方式、密码或发布者用户编号；页面内容转义。
- [x] 管理关闭共享 Service 与受保护 API，重新检查数据库 ADMIN，原因必填，保留 closed_by/closed_at/close_reason，关闭后本人不能恢复。
- [x] 个人中心“我的收藏”“我的求购”已替换占位页；导航、首页和商品详情接通真实入口。

留言/卖家回复的功能归属仍待 J1 确认，本次没有实现其页面或写接口。后台完整管理页、商品发布/审核/真实订单状态变更继续由 B/C 实现，不以本机合成数据验证代替 J4/J5 联调。

## 怎么使用

按 README 启动，打开 /register 创建账号并登录：

1. /product/list → 商品详情 → 收藏好物；/user/favorites 查看或取消。
2. /wanted/list 为公开求购广场；/wanted/new 发布，/user/wanted 编辑、标记解决或关闭。
3. 解决/关闭后立即不再公开，历史仅在本人列表中显示。关闭和解决无法恢复，页面提交前有确认提示，服务端仍独立校验状态。

preview 使用内存库，可使用演示分类/区域与商品练习，重启清空。MySQL 保留数据；空库没有区域时，发布表单明确提示先由管理员维护区域，禁用发布按钮，后端也拒绝无效字典。MySQL 不插入演示商品，不提供默认管理员口令。

## 接口（本版已实现）

所有 /api 写接口使用 JSON + CSRF 请求头；resolve/close 无业务参数，可提交空 JSON。成功 code=0；错误沿用 40000 参数、40100 登录、40300 权限、40301 CSRF、40400 不存在/非公开、40900 状态、50300 数据库。

- POST /api/favorites/add、/remove：{productId}，登录，仅本人；返回 {productId,favorited}。新增失效商品 40400；重复取消（含不存在的商品编号）成功。
- GET /api/user/favorites：登录，page 可选正 int，每页 12；PageResult<OwnFavorite>。
- OwnFavorite={favoriteId,productId,available,unavailableReason,title,imageUrl,price,createdAt}。失效时 title/imageUrl/price 为 null、unavailableReason="商品暂不可查看"，不暴露实际审核原因。
- GET /api/public/wanted、/wanted/{id}：公开；列表参数 keyword≤80、categoryId、areaId、minBudget、maxBudget、page。只查 OPEN，created_at/id 倒序，每页 12；预算非负≤99999999.99、最多两位小数、最低不高于最高。LIKE 中 % _ ! 按字面。
- PublicWanted={id,title,categoryId,categoryName,budget,areaId,areaName,description,ownerNickname,createdAt}。
- POST /api/wanted/create、/{id}/update：{title,categoryId,budget,areaId,description}，全部必填；title 1—120、description 1—2000，去首尾空白，标题拒绝控制字符、描述允许换行。选择有效分类和区域。更新只允许本人 OPEN。
- POST /api/wanted/{id}/resolve、/close：本人 OPEN；重复相同终态幂等，不同终态 40900；管理员关闭后重复本人 close 不改原管理原因、操作人或时间。
- GET /api/user/wanted：登录，page、status（OPEN/RESOLVED/CLOSED）可选；PageResult<OwnWanted>。OwnWanted={post:PublicWanted,status,updatedAt,resolvedAt,closedAt,closeReason}，采用嵌套 post；没有请求 userId 可以覆盖当前身份。
- POST /api/admin/wanted/{id}/close：管理员 + CSRF，{reason}，去空白后 1—300 字，无控制字符；返回 {wantedId,status,changed}，重复关闭 changed=false。该 API 已由 A5 实现，C 直接接页面，不重复注册同路径。

HTML 对应：GET /user/favorites、/wanted/list、/wanted/detail/{id}、/user/wanted、/wanted/new、/wanted/{id}/edit；POST /favorites/{productId}/add、/remove，/wanted/create、/{id}/update、/{id}/resolve、/{id}/close。写入成功重定向，浏览器刷新不会再次提交。收藏取消仅接受 fromList 布尔值及 page 来选择固定站内去向，没有任意跳转 URL。

## 交给 B/C 的接入点

- **B：** 使用原 products/favorites 表；订单锁定、成交或下架修改状态后，本人收藏会按同一公开规则显示失效。不要为了清理展示删除收藏或复制商品详情；真实 J5 仍需对接交易服务验证。
- **C：** 页面直接调用现有 /api/admin/wanted/{id}/close；或者在自己的 @Transactional Service 中调用 `WantedService.closeByAdmin(SessionUser, long, CloseReason)`。方法内部重新读数据库身份、加求购行锁并验证 OPEN。普通用户传入伪造 ADMIN 的 SessionUser 也不获授权。
- 关闭追踪现已写入同一 wanted_posts 行的 closed_by/closed_at/close_reason；三个字段在终态后不再改写。C 后续接 admin_action_logs 时，在同一外层事务调用关闭，只在返回 AdminClosure.changed=true 时追加日志，避免重复关闭重复记账；失败抛异常整体回滚，不另写求购 UPDATE。外层回滚已在集成测试验证，真实管理日志表/页面接入仍待 C。
- **迁移：** A5 当次没有修改 V001—V004，也没有抢占预留 V005/V006，当时为四条迁移。后续 A2 恢复码扩展新增 V004_1，当前五条迁移，收藏/求购结构未改。
- **路由：** MemberController.activity 只保留 /user/products、/user/orders、/user/reviews 占位；收藏与求购分别由自己的 Controller 接管。B 后续接另外三项时仍需移除原占位映射。

## 本机验收结果

- mvnw verify：64 项、0 失败、0 错误，包括新增 20 项收藏/求购集成测试及原有 44 项。
- MySQL 8.0.46 独立实例：V001—V004 四条迁移；收藏/求购 49 项 HTTP 检查（35 项主流程、14 项状态撤回/管理检查），另核对关闭人和时间入库。实际覆盖并发重复收藏、状态竞争、越权、字典停用、管理关闭后不能恢复。
- 同次回归商品/公告 39 项 HTTP 检查和 A3 数据契约 22 项通过。
- 浏览器 25 项通过，实际填写注册/登录/求购表单、收藏/取消、编辑和确认解决；1440px 桌面及 390px/320px 窄屏无横向溢出，无 JavaScript 异常。截图见 output/collections-preview。
- 详细报告在 output/collections-preview：verification.json、mysql-verification.json、automated-tests.json。

组员本机验证脚本兼容 Windows PowerShell 5.1 的原生命令 stderr 行为：Maven 警告写入 build.log，构建是否通过由退出码判断，避免误报失败。源码包继续包含逐文件 SHA256 基线。

```powershell
.\mvnw.cmd verify
# PowerShell 7 + MySQL Server 程序 + Node.js 24，使用独立临时实例
pwsh -File .\scripts\smoke-mysql.ps1 -CheckCatalog -CheckCollections -CheckContracts
```

浏览器脚本 scripts/verify-collections-ui.mjs 接收本机 preview 网址和独立 Chromium 调试地址；需要新启动、无公开求购的预览数据。浏览器测试创建独立测试账号，最终解决其求购、取消收藏；不调用正式 MySQL，也不对用户原有账号执行操作。

## 待组内验收

J4：B 真实发布、C 审核商品后，三人验证收藏写入/取消、热门变化、求购管理关闭和个人中心一致性。J5：实际下单、取消、售出、强制下架后验证失效收藏及公开详情；目前已用数据库状态变更验证查询规则，真实交易链尚未实现。
