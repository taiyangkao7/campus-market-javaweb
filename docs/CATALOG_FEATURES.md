# 第三阶段：商品检索与前台展示

实现与验收日期：2026-10-12。

## 本次实现

- [x] 首页和商品列表查询真实数据库；商品详情是独立页面。
- [x] 所有公开入口固定要求审核 APPROVED、交易 ON_SALE；其他状态直接详情访问也返回 404。
- [x] 关键词、分类、价格区间、校园区域组合筛选；价格含边界，LIKE 特殊符号按字面搜索。
- [x] 固定每页 12 件；默认发布时间和商品编号倒序；翻页保留全部筛选和排序条件。
- [x] 无匹配结果、无在售商品、超出末页分别提示；支持清除筛选和返回第一页。
- [x] 图片为空或路径不安全时返回占位；图片请求失败时浏览器自动回退。
- [x] 热门入口按去重收藏人数排序；同数时按发布时间和编号倒序，仅统计结果中展示公开在售商品。
- [x] 教材课程、专业、版本筛选和详情字段已在基础查询完成后接入。
- [x] 公告列表、详情及首页最近公告；仅展示已发布且发布时间已到的内容；纯文本转义显示正文。

以上是查询侧完成情况。A5 已接通收藏写入和求购，见 FAVORITE_WANTED_FEATURES.md。刘镇强的商品发布/审核状态服务和教材录入、卢深宝的公告管理/后台统计仍待接入。MySQL 空库不会自动出现商品或公告；preview 示例用于实际查询功能验收。

## 页面体验

按 README 启动 preview，打开：

- `/`：保留清新校园横幅，直接筛选、翻页和进入商品详情。
- `/product/list`：完整商品列表，默认 12 件；“下一页”显示余下示例。
- `/product/list?sort=popular`：热门排序；排序依据页面明示为收藏人数。
- `/product/detail/1`：示例教材详情，含课程、专业和版本。
- `/product/list?keyword=不存在的商品`：无结果及清除筛选。
- `/announcement/list`、`/announcement/detail/1`：公告列表和正文。
- `/product/detail/19`、`/announcement/detail/3`：非公开商品和草稿的 404。

preview 数据由仅在 preview profile 生效的 PreviewCatalogData 初始化：18 件公开商品、6 件非公开商品、2 条公开公告和 1 条草稿，以及收藏样本。示例用户为停用账号，使用不可知的随机 BCrypt 密码，不提供演示登录后门。用户自行注册后可以继续体验已经完成的账号功能。

停止 preview 后内存数据清空。MySQL profile 从 Flyway 建立结构，不加载这些示例，也不使用浏览器本地数据模拟查询。

## V003 共享数据结构

新增迁移 `V003__public_catalog_contract.sql`。V001/V002 保持不变；已经应用 V003 的机器继续追加迁移，不能改写历史脚本。

### products：由刘镇强后续接入发布与交易写入

- 标识和关系：id、seller_id、category_id、area_id 均 BIGINT；后三项引用现有 users、categories、meeting_areas。
- 展示：title（120）、price（DECIMAL(10,2) 非负）、condition_text（40）、description（TEXT）、image_path（500，可空）。
- 教材：course_name（80）、major（80）、edition（40）、isbn（20），均可空。前台只读，录入和修改由发布模块负责。
- 状态：audit_status 默认 PENDING；trade_status 默认 ON_SALE；取值遵守公共枚举。公开查询必须同时满足 APPROVED 和 ON_SALE。
- 锁定：current_order_id 已预留可空 BIGINT；订单表尚未建立，所以当前没有订单外键。交易模块追加迁移和事务约束，不在查询模块中更新它。
- 时间：published_at、created_at、updated_at。默认按 published_at/id 倒序，发布或重发时如何维护 published_at 由发布/审核规则统一，不能改成查询时临时取当前时间。
- 图片：同源 `/images/...`（项目静态图）及 `/uploads/...`（后续上传的 PNG/JPEG/WEBP/GIF）路径。远程地址、协议、参数和目录穿越不进入公开 DTO；外部上传 SVG 不接受。真实上传资源的校验、存储和访问路由仍由刘镇强实现。
- 查询索引：ix_products_public(audit_status,trade_status,published_at,id)；seller 索引供本人管理继续接入。增加筛选索引应依据数据量和实际执行计划。

### favorites：组长已在 A5 接通收藏写入

- id、user_id、product_id、created_at。
- `(user_id,product_id)` 唯一约束；商品侧索引 `(product_id,user_id)`。
- 当前查询按 `COUNT(DISTINCT user_id)` 计算 favoriteCount，未收藏商品计 0；没有独立可漂移的“热门分数”字段。
- 收藏添加/取消的 Session、CSRF、权限和幂等写入已在 A5 完成，商品详情提供真实收藏表单；购买入口仍待 B 的交易模块。

### announcements：由卢深宝接入公告管理

- id、title（120）、content（TEXT）、status（DRAFT/PUBLISHED）、published_at、created_at、updated_at。
- 新建默认 DRAFT；发布必须有 published_at，前台仅查询 `status='PUBLISHED' AND published_at <= CURRENT_TIMESTAMP`。
- 撤回改为 DRAFT 后，列表、首页和直接详情立即不再公开；不在前台绕过状态查询。
- 公告正文使用纯文本和换行。后台若需要富文本，须先共同确定清洗规则，不直接改为不转义输出。
- 管理员编号、编辑历史等需要的字段由后台用新迁移添加，不重复建立公告表。

## 与组员交接

1. 刘镇强：从 V003 的 products 扩展发布和图片管理，按公共状态写入；`title`、`condition_text`、教材字段和路径名称以本结构为准。如自己的分支已有不同商品表，先对照字段做迁移适配，不直接复制第二份 CREATE TABLE。
2. 卢深宝：公告管理写同一 announcements；后台热门统计复用 favorites 去重口径。当前聚合 SQL 在 PublicProductRepository；后续可抽成共同查询组件，保持 `/api/public/products?sort=popular` 的返回和排序不变。
3. 组长 A5 已复用 favorites 完成收藏与求购；本人商品/订单/评价入口等待 B 的真实查询接管。
4. 三人一起调：发布待审 → 审核通过 → 前台出现；修改重审/锁定/下架 → 公开列表与详情消失；收藏增减 → 热门次序变化；公告发布/撤回 → 首页与详情同步。

## 参数、安全与边界

完整参数和返回见 API_CONTRACT.md。筛选值均通过 JdbcTemplate 参数绑定，排序仅 latest/popular 白名单；`auditStatus`、`tradeStatus`、sellerId 等额外参数不能覆盖 SQL 中的可见性条件。

公开 DTO 明确列举字段，不查询用户联系方式、账号和密码哈希；商品及公告的标题、描述、正文在模板中转义输出。本人资料接口和订单联系方式授权规则保持原有边界。

页面超出末页时返回空内容、正确总数及返回第一页链接，不报系统错误；分页 offset 使用 long。商品数量查询无需联接收藏聚合，列表统计不会因多条收藏把商品重复计数。

## 验收与复测

- `mvnw verify`：共 44 项测试通过，包含原有 31 项和新增 13 项检索/公告测试。
- 独立 MySQL 8.0.46：本阶段初验 3 个迁移通过；A1—A3 补充交付后复测 V001—V004 四条迁移通过。2 项空库、32 项查询、5 项撤回后访问检查，共 39 项 HTTP 检查通过；另验证收藏唯一约束。测试仅在脚本新建的临时 MySQL 中执行。
- MySQL EXPLAIN：基础公开列表按发布时间/id 排序使用 ix_products_public，结果显示 Backward index scan; Using index。小样本结果不代替大数据量性能压测。
- 浏览器：23 项通过，包含真实表单提交、翻页、组合筛选、详情、清除条件、图片失败回退、草稿/待审直接访问，以及 1440/390/320 像素布局检查，无 JavaScript 异常。
- 图片与报告：`output/catalog-preview`；源码包不包含临时数据库、凭据和运行日志。

```powershell
.\mvnw.cmd verify
.\scripts\smoke-mysql.ps1 -CheckCatalog
```

MySQL 脚本需 PowerShell 7、MySQL Server 8.0 和 Node.js 24。浏览器脚本 `scripts/verify-catalog-ui.mjs` 接收应用网址及本机 Chromium 调试网址两个参数，在含默认示例数据的 preview 实例运行。它不负责启动浏览器，也不向正式数据库写入数据。

本次还修复 Maven Wrapper 在 Windows 目录 Target 属性为空时的启动异常；启动命令不变。
