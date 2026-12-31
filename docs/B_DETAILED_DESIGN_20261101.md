# B部分详细设计

## 分层与调用

HTML与JSON Controller负责表单/请求字段校验、当前会话和响应。ProductPurchase、MemberActivityPage等适配器把A的页面入口接到真实交易服务。TradeStateService统一商品和订单写事务；OrderQueryService负责订单读取；OrderContactService控制交易联系人；ReviewService负责评价和管理屏蔽。Repository用参数化JdbcTemplate查询和更新，Thymeleaf输出转义内容。

同一写动作在事务内同时更新商品、订单、待处理申请和动作/管理日志。服务不信任客户端传来的买卖家、价格或用户编号，真实身份取Session并复查数据库enabled、角色及credential_version。

## 订单状态与操作

| 原状态 | 操作和操作者 | 新状态及商品结果 |
| --- | --- | --- |
| 无订单 | 买家申请购买通过审核且在售商品 | PENDING_CONFIRMATION；商品ORDERED并关联订单，保存名称/价格快照 |
| PENDING_CONFIRMATION | 卖家接受 | WAITING_HANDOVER；继续占用 |
| PENDING_CONFIRMATION | 卖家拒绝 / 买家取消 | REJECTED / CANCELLED；解除本单占用并恢复在售 |
| WAITING_HANDOVER | 任一参与者申请取消 | 订单保持不变；新增PENDING取消申请，不解锁商品 |
| WAITING_HANDOVER | 对方同意取消 | CANCELLED；解除占用，记录响应与动作 |
| WAITING_HANDOVER | 对方拒绝取消 | 订单保持待交接；本次申请REJECTED |
| WAITING_HANDOVER | 买家确认完成 | COMPLETED；商品SOLD，清current_order_id，写sold_at和completed_at，待处理申请VOIDED |
| 未完成有效订单 | 管理员填写原因强制下架 | ADMIN_CLOSED；商品BLOCKED/OFF_SHELF，申请VOIDED，审计落库 |
| COMPLETED | 管理员处置关联商品 | 成交事实和SOLD/sold_at保留；商品公开可见性受审核状态控制 |

重复已成功的接单、完成等请求沿用服务内既定幂等判断，不能凭一条旧取消请求解除后来订单的占用。终态订单不提供预约变更表单；例如用户已验收的8号订单完成后没有预约选择器是预期行为。

## 锁、事务与竞争

读取订单线索只是为了确定商品，授权不依赖这次无锁读取。正式处理按商品行→参与者按编号顺序→订单→变更申请/评价的顺序加锁，再检查状态、双方身份、商品关联和凭据。管理操作同样锁商品、复核当前管理员并走共享服务，避免第二套状态更新。

商品、订单、时间戳或日志任一步失败都回滚；数据库唯一约束处理最后的并发兜底。已有真实MySQL回归覆盖争抢商品、完成/管理竞争、凭据撤销等待、失败注入等，读取性能样本不替代这些事务验证。

## 预约与联系人

初次预约和改约均是APPOINTMENT申请，由另一位参与者接受或拒绝。时间必须带偏移且在未来，有效区域启用，楼栋非空时1—15；等待锁后重新验证时间。对方确认前保留上一份有效预约，拒绝不会抹去旧地点和时间。同一订单最多一条待处理申请，申请人不能批准自己。

联系方式只在有效WAITING_HANDOVER订单向当前有效参与者开放，商品须仍为审核通过且由该订单占用；返回对方昵称与contact，响应no-store。第三人、已撤销会话、停用账号、已完成或取消订单不能借历史订单取得联系方式。

## 评价、公开信誉与管理

买家仅可对COMPLETED订单评价一次，1—5分、正文1—300字。本人发出列表沿用/user/reviews；本人收到列表为/user/reviews/received，依据订单卖家身份查询，不能传sellerId代查他人。收到历史不因商品删除或管理封禁而丢失，屏蔽评价正文在SQL投影阶段返回NULL。

公开/seller/{id}/reviews使用有效卖家、完成订单、未屏蔽评价和商品审核规则；已售商品被卖家逻辑删除不影响公开评价与均分。管理员从个人中心进入评价管理查看证据并填写原因屏蔽，保留原文、首次操作者及原因。普通列表不泄露管理原因、密码、登录账号或联系方式。

交易处置/admin/trade/products支持商品编号、关键词、审核状态、交易状态筛选，显示占用订单并进入已有处置页。新入口复用TradeStateService.forceOffShelf；没有改写C的统计、举报或审核实现。

## 接口与失败规则

常用页面：/user/orders、/order/{id}、/user/reviews、/user/reviews/received、/seller/{id}/reviews、/admin/trade/products、/admin/trade/reviews。写接口只允许既定DTO字段，使用POST、登录校验与CSRF；订单JSON以/api/orders和/api/order-changes为入口。

JSON统一ApiResponse。40000参数错误、40100会话无效、40300越权、40301 CSRF失败、40400不可见/不存在、40900状态或唯一竞争、50300数据库失败。受保护HTML在会话失效时跳转登录。查询分页默认12条，固定排序加id避免同时间记录顺序不稳定。
