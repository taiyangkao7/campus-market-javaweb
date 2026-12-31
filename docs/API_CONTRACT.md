# 接口约定

本文是三人协作基准。标为“已实现”的入口可以立即调用；“预留”入口只是约定，不代表业务已完成。

A1-A3-v1（2026-10-12）补充：收藏/求购/留言、商品写入/订单/预约/评价、后台管理接口的参数、权限、DTO、状态及错误详见 [DATA_STATE_CONTRACT.md](DATA_STATE_CONTRACT.md)。其中 B/C 接口和业务政策是待评审基准，尚未实现；不能把拟定接口当现有接口调用。

A5-v1（2026-10-12）：收藏、求购与管理关闭 API 已实现，最新调用说明见 [FAVORITE_WANTED_FEATURES.md](FAVORITE_WANTED_FEATURES.md)。管理关闭页面仍待 C 接入，留言接口未实现。

A6-entry-v1（2026-10-13）：A 新增 GET/POST `/product/{id}/report` HTML 接入层（登录 + POST CSRF，表单仅 reason，商品取路径、用户取 Session）。C 的真实 `ProductReportSubmission` Bean 尚未接入；当前页面显示暂未开放，直接合法 POST 返回 503/50301，不保存记录。C 继续拥有拟定 JSON 举报接口，不重复占用上述 HTML 路由。成功回执、重复 409、错误反馈和接入要求见 [A6 接入说明](ANNOUNCEMENT_REPORT_INTEGRATION.md)。公告公开路由保持原约定。

## 通用约定

- 同源部署，HTML 页采用 Thymeleaf；`/api/**` 固定返回 JSON。其他入口携带 `Accept: application/json` 或 `X-Requested-With: XMLHttpRequest` 时，错误也返回 JSON。
- 字符编码 UTF-8；时间采用带偏移的 ISO 8601 表达，业务时区 Asia/Shanghai；时间字段和状态由各模块 DTO 明确。
- GET 查询，POST 写入。表单为 `application/x-www-form-urlencoded`，JSON 为 `application/json`，上传使用 `multipart/form-data`。
- 写操作提交 CSRF 参数 `_csrf` 或页面元信息给出的请求头。`Campus.request` 自动为同源写请求添加令牌。
- 登录身份只从 Session 获取；客户端不得指定 buyerId、userId、sellerId、role 来覆盖当前身份。资源 owner 字段需要展示时与写入身份分开处理。
- 页面成功写入后重定向，避免刷新重复提交；JSON 成功返回 `{"code":0,"message":"成功","data":...}`。
- JSON 失败返回 `{"code":40000,"message":"请检查填写内容","data":{"fieldErrors":{"title":"标题不能为空"}}}`。没有字段错误时 data 为 null。
- 字段校验错误页和表单均采用 `fieldErrors`；需要保留输入的业务表单应在 Controller 使用 `BindingResult` 返回原页面，公共异常处理仅作为兜底。

## 已实现入口

- `GET /`：无需登录。HTML 首页，数据库查询商品、字典和最近三条已发布公告；接受与 `/product/list` 相同的筛选和分页参数。preview 使用独立内存库示例数据，MySQL 不自动插入示例业务数据。失败为 40000、50300 或 50000。
- `GET /login`：无需登录。HTML 登录表单；可选 `required=true` 显示未登录 / 会话过期提示。已登录跳转个人中心。
- `GET /register`：无需登录。HTML 注册表单；已登录跳转个人中心。
- `POST /auth/register`：公开、CSRF 必须，接收表单。account、password、confirmPassword、nickname 必填，contact 选填；规则见下节。成功重定向 `/login` 并提示注册成功。重复账号报 40900，字段错误报 40000。
- `POST /auth/login`：公开、CSRF 必须，接收表单 account、password。成功更新 Session 标识、刷新 CSRF 令牌，并重定向 `/user/center`。账号不存在、密码错误和停用账号统一报 40101；格式错误报 40000。不接收跳转地址。
- `POST /auth/logout`：要求登录、CSRF 必须，无业务参数。销毁原会话并重定向 `/login`；GET 不执行退出。
- `GET /user/center`：要求登录。HTML 个人中心，展示本人昵称和账号，以及六个入口。资料、收藏、求购可用；商品、订单、评价待 B 接入，不显示虚构数量。
- `GET /user/profile`：要求登录。HTML 本人资料表单，账号只读。
- `POST /user/profile`：要求登录、CSRF 必须，接收表单 nickname、contact。只更新当前 Session 用户，contact 留空可清除；禁止传入 id、userId、account、role、enabled、password_hash 等额外字段，报 40000。成功重定向同页并提示保存成功。
- `GET /api/user/profile`：要求登录，无参数，成功 data 为本人 `id/account/nickname/contact/createdAt`；createdAt 为带 `+08:00` 偏移的 ISO 8601 时间。联系方式仅供本人资料维护，不复用于公开接口。不接受任意目标用户查询，额外 userId 参数不会改变当前身份；未登录报 40100。
- `GET /user/products`、`/user/orders`、`/user/reviews`：要求登录，只接受单个 page、固定 12 条，拒绝身份或其他额外参数。A7 已提供 MemberActivityPage 接入，B 真实页面适配器未注册时继续显示待接入。`/user/favorites`、`/user/wanted` 已提供真实本人分页记录；未登录重定向 `/login?required=true`。
- `GET /api/session`：要求登录，无参数。成功 data 为 `{"id":1,"nickname":"同学","role":"USER"}`；失败 40100、50300。
- `GET /api/public/dictionaries`：无需登录，无参数。成功 data 包含 `categories`、`areas`，每项为 `{"id":1,"name":"教材书籍"}`，仅返回 enabled=true 项；失败 50300、50000。
- `/error`：容器错误分发入口，无需登录；根据原始错误返回 HTML 或 JSON，不作为业务接口调用。
- `/css/**`、`/js/**`、`/images/**`：公共静态资源。

## 已实现账号校验与隐私规则

- 账号为 4—40 位 ASCII 字母、数字或下划线，去除首尾空白后转为小写保存，大小写变体视为同一账号；数据库原有 `uk_users_account` 唯一约束继续兜底并发注册。
- 密码注册和登录采用同一规则：至少 8 个 Unicode 字符，UTF-8 编码不超过 72 字节，拒绝空密码、空字符及非法代理字符，不截断、不去除密码空白。confirmPassword 必须与 password 一致。BCrypt 使用库生成的随机盐。
- 昵称必填，不超过 40 个 Java 字符；联系方式选填，不超过 120 个 Java 字符；去除首尾空白，拒绝内部控制字符。HTML 输出按 Thymeleaf 默认规则转义。
- 账号、角色、启停状态和密码哈希不能通过个人资料修改；普通注册固定创建启用的 USER。客户端提供禁止绑定的字段将被拒绝。
- 账号写接口接收 `application/x-www-form-urlencoded`，成功采用页面重定向。错误在 `Accept: application/json` / Ajax 请求下采用统一 JSON；HTML 错误返回原表单并保留安全字段，密码不回填。
- 每次 Controller 请求重新校验账号启停与角色；停用或删除时原 Session 失效。默认会话超时 30 分钟，认证前的 CSRF 令牌在登录成功后失效。
- 联系方式仅在本人资料入口返回，公开页面与 `/api/session` 均不包含。订单模块接入前不提供他人联系方式接口；将来必须通过有效订单及参与关系核验后，才能对订单双方开放，不能新增按任意 userId 获取联系方式的公开接口。

## 商品检索与公告（已实现）

- `GET /product/list`：公开；categoryId、keyword、minPrice、maxPrice、areaId、courseName、major、edition、sort、page 可选。固定每页 12 件，仅返回审核通过且在售商品；表单、分类/排序切换和翻页均保留条件，重新筛选从第一页开始。
- `GET /product/detail/{id}`：公开；id 为正整数。不得泄露联系方式；不存在或无权公开报 40400。
- `GET /api/public/products`：公开；同列表筛选，返回 `ApiResponse<PageResult<PublicProduct>>`。sort 只允许 latest、popular，默认 latest。latest 按 publishedAt/id 倒序；popular 按 favoriteCount（去重收藏人数）、publishedAt/id 倒序。未提供 size 参数，固定 12 件。
- `GET /api/public/products/{id}`：公开，返回 `ApiResponse<PublicProduct>`，权限与 HTML 详情相同。非公开或不存在统一 40400；编号非正整数或格式错误 40000。
- `PublicProduct` 字段：id、title、categoryId、categoryName、areaId、areaName、price、conditionText、description、imageUrl、courseName、major、edition、isbn、sellerNickname、publishedAt、favoriteCount。无联系方式、卖家账号、角色、密码和内部状态/锁定字段。publishedAt 为带 `+08:00` 偏移的时间。
- keyword 最长 80 字符，匹配标题或描述；courseName/major 最长 80、edition 最长 40，均可独立或组合使用，空白值视为不筛选。LIKE 的 `%`、`_`、`!` 按字面搜索，SQL 值参数化。分类/区域编号须正整数；合法但无匹配记录返回空列表。
- minPrice/maxPrice 为 0—99999999.99、最多两位小数，含边界，最低价不得高于最高价；page 为正 int，超过末页返回空 items 和原 total，并提供返回第一页入口。非法筛选返回 40000，不能用传入 auditStatus/tradeStatus 等参数覆盖公开条件。
- imageUrl 只接受约定的同源图片路径；空/不安全路径直接返回统一占位，合法路径加载失败时浏览器回退占位。上传存储和资源路由由商品发布模块接入。
- `GET /announcement/list`、`GET /announcement/detail/{id}`：公开 HTML，仅显示 status=PUBLISHED 且发布时间不晚于当前时间的公告；草稿、撤回、未来发布时间或不存在的详情统一 40400。列表按 publishedAt/id 倒序，支持 page，固定 12 条。
- `GET /api/public/announcements`、`GET /api/public/announcements/{id}`：公开 JSON，分别返回 `ApiResponse<PageResult<PublicAnnouncement>>`、`ApiResponse<PublicAnnouncement>`；字段 id、title、content、publishedAt。正文按纯文本转义展示，不执行其中的 HTML/脚本。
- 上述接口均为 GET，无需登录和 CSRF；错误使用已有 40000、40400、50300、50000。数据库结构和待组员接入项见 `CATALOG_FEATURES.md`。

## 密码找回扩展（2026-10-13，A1-A6-v2）

- `GET /forgot-password`：公开表单。`POST /auth/reset-password`：公开但要求 CSRF，form-urlencoded 仅 account/recoveryCode/password/confirmPassword；成功 302 到 /login，当前会话销毁，全部旧会话按数据库凭据版本失效。
- `GET /user/security`：要求登录的账号安全页。`POST /user/security/recovery-code`：登录 + CSRF，仅 password（当前密码），成功原页面显示新恢复码一次；再次 GET 不显示。失败 40101，表单校验 40000，不接受任何目标用户或角色字段。
- 注册成功仍重定向 /login，并通过服务端 Flash 显示一次恢复码；有效 90 天，256 位随机数，43 位区分大小写，数据库仅存 SHA-256 摘要。不在 URL、日志、公开 JSON 或截图中携带码。
- 找回失败统一 40101：不存在、停用、码错误/过期/已使用或暂时锁定均相同提示。连续 5 次校验失败锁定找回与生成 15 分钟，计数入库；码与密码错误不回填。成功消费码、更新 BCrypt、增加 credential_version 在同一事务，行锁下并发最多一次成功。
- `/api/session` DTO 保持 id/nickname/role；SessionUser 的 credentialVersion 仅供内部检查并从 JSON 排除。不能在个人资料接口修改密码或恢复码字段。
- 本扩展不提供 JSON 专属找回地址；Ajax/Accept JSON 错误沿用统一返回，成功沿用原生页面流程。恢复码全部遗失且无法登录时需线下核验，当前没有管理员强制重置接口。

## 收藏与求购接口（A5 已实现）

- `POST /api/favorites/add`、`/remove`：登录、CSRF 必须，JSON `{productId}`，正 Long；仅本人操作，重复添加/取消幂等成功，返回 `{productId,favorited}`。添加时重新检查公开在售，否则 40400；取消不会删除他人记录。JSON 额外业务字段返回 40000。
- `GET /user/favorites`、`GET /api/user/favorites`：登录，page 可选正 int、每页 12，按收藏时间/编号倒序。OwnFavorite 字段 favoriteId/productId/available/unavailableReason/title/imageUrl/price/createdAt；失效商品仅保留编号、收藏时间和通用提示，商品内容置 null。
- `GET /wanted/list`、`/wanted/detail/{id}` 及 `GET /api/public/wanted`、`/api/public/wanted/{id}`：公开仅 OPEN。列表 keyword≤80、categoryId、areaId、minBudget、maxBudget、page 可选，固定 12、createdAt/id 倒序；预算规则同商品价格。PublicWanted 字段 id/title/categoryId/categoryName/budget/areaId/areaName/description/ownerNickname/createdAt，无账号或联系方式。
- `POST /api/wanted/create`、`/{id}/update`：登录、CSRF 必须，JSON title 1—120、categoryId 正整数、budget 0—99999999.99 最多两位小数、areaId 正整数、description 1—2000，全部必填，字典有效；严格 DTO 白名单。更新仅本人 OPEN，成功 `{wantedId,status}`。
- `POST /api/wanted/{id}/resolve`、`/close`：登录、CSRF 必须，无业务参数；仅本人 OPEN 可转终态，相同终态幂等成功，不同终态或终态修改报 40900。管理关闭后本人不能恢复，也不能用重复关闭覆盖管理原因。
- `GET /user/wanted`、`GET /api/user/wanted`：登录，page、status（OPEN/RESOLVED/CLOSED）可选，12 条分页。OwnWanted 为 `{post:PublicWanted,status,updatedAt,resolvedAt,closedAt,closeReason}`，只返回本人。
- `GET /wanted/new`、`/wanted/{id}/edit`：登录，编辑仅本人 OPEN。HTML POST `/wanted/create`、`/{id}/update`、`/{id}/resolve`、`/{id}/close`；表单写入成功重定向本人列表，字段错误保留安全输入并提示。
- `POST /api/admin/wanted/{id}/close`：已实现的共享管理入口，管理员 + CSRF，JSON `{reason}`（去空白后 1—300、无控制字符）。返回 `{wantedId,status,changed}`，重复关闭 changed=false 且保留原操作人/时间/原因。C 接页面或调用同一 WantedService，不另注册此路由。
- 以上写接口均不接收当前用户身份字段；错误沿用 40000、40100、40300、40301、40400、40900、50300。完整 HTML 路由、字段及联调说明见 FAVORITE_WANTED_FEATURES.md。

## 交易及后台交接约定

- `POST /api/orders/create`（拟定）：登录、CSRF 必须；JSON body 仅 productId 必填，预约另走变更确认。买家从 Session 获取，商品价格与卖家从数据库读取。成功返回 orderId/status；状态冲突报 40900，购买本人商品报 40300。
- 接受、拒绝、取消、完成、预约变更、评价及联系方式的拟定接口、参与者与状态前置条件已汇总至 DATA_STATE_CONTRACT.md，待 B1/C1 确认和真实模块实现；MySQL 原型检查不能代替接口验收。
- `/admin/**`、`/api/admin/**`：必须管理员。后台审核 / 强制下架调用共享业务 Service，不能另写交易状态 SQL。
- 当前热门商品已通过 favorites 表实时去重聚合，入口为 `/api/public/products?sort=popular`，聚合基准在 PublicProductRepository。卢深宝接入后台统计时复用相同收藏表与口径；若抽出共享统计 Service，保持该公共接口、公开条件及并列排序规则不变。ECharts 和后台统计页由后台模块继续实现。
- 其他模块不得擅自改变 Session 键名、错误码、响应结构或状态枚举。

## A7 购买与本人页面接入（2026-10-13，A7-A8-v1）

- `POST /product/{id}/purchase`：HTML 表单，登录 + CSRF，只允许 `_csrf`，不接受 buyerId、sellerId、productId、price 或跳转地址。购买人取数据库核验的 Session，商品取路径；A 复查公开状态与非本人商品，B 在真实订单事务内重复核验、锁定和保存。
- 真实 `ProductPurchase` Bean 未接入时没有购买按钮，合法 POST 返回 503/50301；自购 40300、非法编号 40000、不可见商品 40400、事务状态竞争 40900。成功要求正数真实订单回执，固定跳 `/user/orders` 并提示等待卖家确认。
- B 保留订单 JSON API 和订单/预约/评价业务；A 不提供替代的内存订单或联系人接口。测试替身只验证接入层。
- 本人三页面由 A 的现有路由调用 B 的 `MemberActivityPage`：section、render(SessionUser,PageRequest,Model)，每个 section 一个 Bean，模板与查询由 B 提供。个人中心可用标识取实际注册情况；重复注册拒绝启动，模板返回值不能是 redirect/forward。
- 接入与真实联调要求见 [A7_INTEGRATION.md](A7_INTEGRATION.md)。

## 错误码

- 40000 / HTTP 400：缺失参数、类型错误、字段校验失败、JSON 不合法。
- 40100 / HTTP 401：未登录或会话失效；普通 HTML 受保护入口重定向登录。
- 40101 / HTTP 401：账号或密码错误；不存在与停用账号采用相同提示。
- 40300 / HTTP 403：非管理员、非本人、无资源操作权限。
- 40301 / HTTP 403：CSRF 缺失或失效，刷新页面后重试。
- 40400 / HTTP 404：页面或记录不存在。
- 40500 / HTTP 405：HTTP 方法不支持。
- 40900 / HTTP 409：状态变化或唯一约束冲突。
- 41300 / HTTP 413：上传超过大小限制。
- 41500 / HTTP 415：提交的内容类型不支持。
- 50000 / HTTP 500：未预期异常，仅显示公共提示。
- 50300 / HTTP 503：数据库暂时不可用，不返回底层错误。
