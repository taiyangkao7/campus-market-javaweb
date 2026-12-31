# A7 交易入口与个人中心接入

2026-10-13，A7-A8-v1。A 的接入代码已提供；用户确认 B/C 业务代码尚未交到本机，因此真实交易、本人商品/订单/评价及后台联调待代码交付。

## 购买入口

- A 保留商品详情公开条件，增加 POST `/product/{id}/purchase`，要求登录及 CSRF，Content-Type 为 application/x-www-form-urlencoded。除 `_csrf` 外不接受任何表单或查询参数；商品来自路径，买家来自验证后的 Session。
- 没有真实 ProductPurchase Bean 时，页面显示“购买功能暂未开放”，合法直接 POST 为 503/50301。只有真实服务接入后显示申请购买按钮；本人商品不显示按钮，后端也拒绝自购。
- B 提供一个实现 `com.campus.market.module.trade.integration.ProductPurchase` 的 Spring Bean，在 `create(SessionUser actor, long productId)` 内调用真实订单事务，提交成功后返回 `new Receipt(真实订单编号)`。
- B 必须在事务锁内重新核验 ActorAccess.active、商品所有者、APPROVED + ON_SALE 状态与有效订单唯一关系，从数据库读取卖家和价格；按统一顺序写订单、商品锁定关系及日志，失败全部回滚。
- A 的页面查询和 POST 前检查不能代替 B 的事务检查。A 已复查不可见商品时返回 404；并发在 B 事务内冲突返回 BusinessException(STATE_CONFLICT)，HTTP 409。自购为 403，账号失效为 401，非法编号为 400。
- 合法成功回执跳转固定 `/user/orders`，显示订单编号及等待卖家确认。null/非正数回执视为服务异常，不显示成功。B 的订单 API 仍归 B，不能再声明相同的 HTML POST。
- 本接口没有预约、接受、取消、确认完成或联系人读取能力；这些必须由 B 的真实页面与 Service 实现。

## 三个本人页面

A 保留 `/user/products`、`/user/orders`、`/user/reviews` 路由外壳。B 编写本人查询、业务页面和操作，按页面各提供一个 MemberActivityPage Bean，无需复制 Controller 路由。

```java
@Component
class OwnOrdersPage implements MemberActivityPage {
    private final OrderService orders;
    OwnOrdersPage(OrderService orders) { this.orders=orders; }
    public MemberSection section() { return MemberSection.ORDERS; }
    public String render(SessionUser actor, PageRequest page, Model model) {
        // OrderService 再核验启用身份，以 buyer_id/seller_id 过滤；不得取客户端 userId。
        model.addAttribute("orders", orders.listOwn(actor,page));
        return "order/mine"; // B 实际提供的模板，继承公共布局。
    }
}
```

上例是 B 的接入示意，OrderService 和 order/mine 尚未交付；不会编译进项目。

- MemberActivityPage 位于 module/user/integration，section 只允许 PRODUCTS / ORDERS / REVIEWS。每个 section 最多一个 Bean；重复或错误注册时启动失败，避免悄悄选择其中一个实现。
- 路由只接受单个 page，固定每页 12 条，拒绝 userId、buyerId、size、returnUrl 等额外参数；未登录、停用或旧凭据版本均不能进入适配器。
- A 将数据库核验后的 SessionUser 和 PageRequest 交给适配器，统一补 pageTitle / activeNav / currentUser / section / memberSections / memberAvailability。
- B 返回本地模板名称，不返回 redirect、forward 或客户端 URL；本人数据归属仍由 B 的 Service/SQL 保证。模板中的业务数据使用 th:text 等转义。
- 个人中心“可以使用”标识由实际适配器是否注册决定。未提供的页面继续显示正在接入，不展示虚构空记录或数量。收藏与求购继续由原 Controller 提供。
- 如果 B 已写好三个同路径 Controller，交代码后统一选择接入方式：优先把其查询及模板接到上述适配器；或在同次合并中移除 A 的对应映射并同步可用性。不能同时保留重复路由。

## 教材与热门

课程、专业、版本、ISBN 详情及课程/专业/版本组合筛选、翻页保留条件已经实现。B 使用 V003 的现有字段写入教材；重要字段修改后重审，前台持续只读审核通过且在售商品。

热门入口继续为 `/product/list?sort=popular` 及 `/api/public/products?sort=popular`。从真实 favorites 表按去重收藏人数降序，再按 published_at/id 倒序；C 后台统计复用相同表与口径。日期范围统计不改变公开热门的当前总收藏口径，不增加另一份热门数据。

## 验证边界与下一次联调

TradeEntryIntegrationTest 使用仅存在于测试的订单接口替身和本人页面适配器，验证入口安全、按钮、回执、错误与路由交接；PublicCatalogIntegrationTest 验证生产缺失订单服务时禁止提交。它们不证明真实订单持久化、事务或本人查询权限。

收到 B/C 代码后的次序：B 发布 → C 审核 → A 详情申请 → B 卖家确认 → 交接/完成 → 评价；同时检查本人页、旧详情竞争、取消恢复、收藏失效、联系人白名单、教材重审和热门统计。按 FINAL_ACCEPTANCE.md 留真实证据。
