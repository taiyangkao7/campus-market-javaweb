-- Only used by smoke-mysql.ps1 against its newly created disposable database.
USE campus_market;
INSERT INTO users(id,account,password_hash,nickname,contact,enabled) VALUES
(700001,'catalog_fixture_seller','fixture-only-disabled','测试卖家','never-public-contact',FALSE),
(700002,'catalog_fixture_buyer_a','fixture-only-disabled','测试买家甲',NULL,FALSE),
(700003,'catalog_fixture_buyer_b','fixture-only-disabled','测试买家乙',NULL,FALSE);
INSERT INTO meeting_areas(id,name) VALUES(2,'第二验证区域');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(1,700001,'高数教材 1',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(2,700001,'高数教材 2',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(3,700001,'高数教材 3',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(4,700001,'高数教材 4',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(5,700001,'高数教材 5',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(6,700001,'高数教材 6',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(7,700001,'高数教材 7',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(8,700001,'高数教材 8',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(9,700001,'高数教材 9',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(10,700001,'高数教材 10',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(11,700001,'高数教材 11',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(12,700001,'高数教材 12',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,published_at) VALUES(13,700001,'高数教材 13',1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,published_at) VALUES(14,700001,'键盘',2,2,80,'无线连接','APPROVED','2026-01-01 12:00:00'),(15,700001,'100%_! 配套练习',1,1,25,'练习册','APPROVED','2026-01-01 12:00:00');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status) VALUES(20,700001,'隐藏商品',1,1,18,'不可公开','PENDING','ON_SALE');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status) VALUES(21,700001,'隐藏商品',1,1,18,'不可公开','REJECTED','ON_SALE');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status) VALUES(22,700001,'隐藏商品',1,1,18,'不可公开','BLOCKED','ON_SALE');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status) VALUES(23,700001,'隐藏商品',1,1,18,'不可公开','APPROVED','ORDERED');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status) VALUES(24,700001,'隐藏商品',1,1,18,'不可公开','APPROVED','SOLD');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status) VALUES(25,700001,'隐藏商品',1,1,18,'不可公开','APPROVED','OFF_SHELF');
INSERT INTO favorites(user_id,product_id) VALUES(700002,1),(700003,1),(700002,2),(700003,2),(700002,20),(700003,20);
INSERT INTO announcements(id,title,content,status,published_at) VALUES(1,'已发布公告','公告正文','PUBLISHED','2026-01-01 12:00:00'),(2,'草稿秘密','不能公开','DRAFT',NULL),(3,'未来公告','不能提前公开','PUBLISHED',DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 1 DAY));
