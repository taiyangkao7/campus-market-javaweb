-- 成员 C：统计口径修正（组长 2026-10-19 验收反馈 #6）。
-- 成交统计需要「售出时间」：清空统计后，旧商品的新成交必须计入，日成交按售出时间归类，
-- 不再按商品创建时间过滤与归类。
-- 订单模块落地时，写 trade_status = 'SOLD' 的路径必须同步写 sold_at；
-- 未写 sold_at 时统计回退用 created_at 作为售出时间。
ALTER TABLE products ADD COLUMN sold_at TIMESTAMP NULL;
