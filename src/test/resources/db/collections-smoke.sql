-- Disposable smoke-mysql instance only. No default login credentials.
USE campus_market;
INSERT INTO users(id,account,password_hash,nickname,enabled)
 VALUES(720001,'collections_fixture_seller','unusable-disabled-fixture','收藏测试卖家',0);
INSERT INTO meeting_areas(id,name) VALUES(720001,'收藏求购验收区域');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status)
 VALUES(720001,720001,'收藏接口真实测试商品',1,720001,18,'收藏求购测试用合成内容','APPROVED'),
       (720002,720001,'并发收藏测试商品',1,720001,28,'收藏求购测试用合成内容','APPROVED');
