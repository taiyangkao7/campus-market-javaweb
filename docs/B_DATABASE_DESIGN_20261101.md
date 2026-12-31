# B部分数据库设计（与本版源码对应）

本章可供大作业报告整理。实现采用Spring JDBC/JdbcTemplate、MySQL 8 InnoDB、Flyway，不应写成MyBatis或JPA。15条历史迁移，最高V013，本轮没有新迁移。表的完整DDL以src/main/resources/db/migration为准，本文说明B负责的结构及跨模块边界。

## 主要实体与关系

| 表 | 用途与主要字段 | 关系和约束 |
| --- | --- | --- |
| users（A维护） | account、password_hash、nickname、enabled、credential_version、contact | 卖家、买家、申请人、管理员均引用用户编号；密码不进入交易响应 |
| categories、meeting_areas | 启用状态、显示名称 | 商品引用类别和区域，预约引用区域；写入时检查启用状态 |
| products | seller_id、title、price、area_id、building_number、audit_status、trade_status、current_order_id、sold_at、deleted_at | seller_id引用users；current_order_id引用orders；审核状态与交易状态分离 |
| product_image_uploads | 上传归属、图片元数据、使用状态和sort_order | V005_1建表，V005_2增加商品内图片位置唯一约束，已使用位置范围1—5；主图路径保存在products.image_path |
| orders | product_id、buyer_id、seller_id、title_snapshot、price_snapshot、status、meeting_area_id、meeting_building、meeting_time、completed_at、ended_at | 一件商品可产生多条历史订单；同一商品最多一条有效订单；买卖双方不能相同 |
| order_action_logs | order_id、actor_id、action、from_status、to_status、reason、created_at | 订单动作审计，与对应业务动作同一事务提交 |
| order_change_requests | order_id、requester_id、kind、status、proposed_area_id、proposed_building、proposed_time、responded_by、responded_at | kind区分取消和预约；同一订单最多一条PENDING申请 |
| reviews | order_id、author_id、score、content、hidden、hidden_by、hidden_reason | 一个订单最多一条评价；评分1—5；正文去空白后长度1—300 |
| trade_moderation_logs | product_id、order_id、review_id、actor_id、action、reason、created_at | 管理下架与屏蔽评价记录；保留原因和操作者，不向普通公开列表返回 |

products与orders存在双向引用：orders.product_id保留历史商品关联，products.current_order_id只指向当前占用订单。历史订单保留名称和价格快照，商品后续修改不会重写交易凭证。

## 唯一性与索引

orders.active_product_id为生成列，仅在PENDING_CONFIRMATION和WAITING_HANDOVER时等于product_id，其他状态为NULL；唯一约束uk_orders_active_product在数据库层阻止同一商品出现两条有效订单。服务层仍先锁商品，唯一约束用于兜底竞争。

order_change_requests.pending_order_id同样采用生成列，只有PENDING时指向订单，uk_changes_pending防止同时存在两条待处理申请。reviews.uk_reviews_order防止并发重复评价。不能仅依赖页面隐藏按钮实现这些约束。

| 查询 | 已有索引与说明 |
| --- | --- |
| 商品公开列表 | ix_products_public(audit_status,trade_status,published_at,id) |
| 本人商品 | ix_products_owner_active(seller_id,deleted_at,created_at,id) |
| 买入/卖出订单 | ix_orders_buyer(buyer_id,created_at,id)、ix_orders_seller(seller_id,created_at,id) |
| 完成订单 | ix_orders_completed(status,completed_at,id) |
| 订单动作/申请 | ix_order_logs_order(order_id,id)、ix_changes_order(order_id,id) |
| 本人发出评价 | ix_reviews_author(author_id,created_at,id) |
| 管理审计 | ix_trade_moderation_product(product_id,id) |

收到评价通过orders.seller_id关联reviews.order_id和users昵称，限定订单完成、评价作者为订单买家。本轮测量现有实现，没有因100件小样本增加索引，也没有宣称大规模查询性能已经验收。

## 楼栋、时间与删除

商品building_number、有效预约meeting_building、变更申请proposed_building均可为空；非空时限定1—15。HTML新发布和预约按页面要求填写；历史空值保留，不推测补写。预约区域和时间需成对存在，待处理申请的区域、楼栋、时间一起确认后才替换有效预约。

V009/V010将统计所需sold_at落库并处理精度；完成订单沿用现有统计写入器，与订单完成在同一事务。统计口径与图表业务由C维护，本轮未修改。

卖家删除已售商品采用deleted_at逻辑删除，公开商品详情不可访问，订单和评价证据保留。公开卖家评价不因卖家删除商品而减少；管理员屏蔽评价后不再公开正文或纳入公开均分。管理屏蔽商品仍遵循原审核可见性规则。

## 迁移与复现

使用全新独立数据库和mysql配置启动，Flyway自动按历史顺序升级。不要手动重建已执行SQL、修改checksum或重复创建V012/V013。H2预览结构供页面和常规回归使用，MySQL生成列、锁与并发以真实MySQL测试为准。组内三机仍需用同一候选包分别复现并记录结果。
