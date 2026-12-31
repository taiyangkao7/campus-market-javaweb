-- ============================================================================
-- 校园二手交易平台（Campus Market）完整 MySQL 8.0 建库与建表脚本
-- 源码版本：TEAM-20261201-CACHE-FIX（对应 Flyway V001 ~ V017 共 19 条迁移）
-- 说明：1) 若使用 Spring Boot MySQL 模式启动，仅需执行 00-create-database.sql 建空库，
--          程序启动时 Flyway 会自动按序执行 V001~V017 并记录 flyway_schema_history；
--       2) 若需在 MySQL Workbench / 命令行中直接手动建库并查看全部 15 张表结构，
--          可直接执行本脚本（注意：手动执行后勿与 Flyway 自动迁移混用同一库）。
-- ============================================================================

CREATE DATABASE IF NOT EXISTS campus_market
    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE campus_market;

-- -------------------- V001__users_and_dictionaries.sql --------------------
CREATE TABLE users (
    id BIGINT NOT NULL AUTO_INCREMENT,
    account VARCHAR(40) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    nickname VARCHAR(40) NOT NULL,
    contact VARCHAR(120) NULL,
    role VARCHAR(16) NOT NULL DEFAULT 'USER',
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_users_account UNIQUE (account),
    CONSTRAINT ck_users_role CHECK (role IN ('USER', 'ADMIN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE categories (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(40) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uk_categories_name UNIQUE (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE meeting_areas (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(60) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uk_meeting_areas_name UNIQUE (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- -------------------- V002__initial_categories.sql --------------------
INSERT INTO categories (name) VALUES ('教材书籍'), ('数码产品'), ('生活用品'), ('体育用品');
-- 校园区域由后台成员按实际校区维护，不把演示地点写入正式数据库。

-- -------------------- V003__public_catalog_contract.sql --------------------
-- Shared query contract. Publishing/admin modules extend these tables in later migrations.
CREATE TABLE products (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    seller_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    category_id BIGINT NOT NULL,
    area_id BIGINT NOT NULL,
    price DECIMAL(10,2) NOT NULL,
    condition_text VARCHAR(40) NOT NULL DEFAULT '成色见描述',
    description TEXT NOT NULL,
    image_path VARCHAR(500) NULL,
    course_name VARCHAR(80) NULL,
    major VARCHAR(80) NULL,
    edition VARCHAR(40) NULL,
    isbn VARCHAR(20) NULL,
    audit_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    trade_status VARCHAR(16) NOT NULL DEFAULT 'ON_SALE',
    current_order_id BIGINT NULL,
    published_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_products_seller FOREIGN KEY (seller_id) REFERENCES users(id),
    CONSTRAINT fk_products_category FOREIGN KEY (category_id) REFERENCES categories(id),
    CONSTRAINT fk_products_area FOREIGN KEY (area_id) REFERENCES meeting_areas(id),
    CONSTRAINT ck_products_price CHECK (price >= 0),
    CONSTRAINT ck_products_audit CHECK (audit_status IN ('PENDING','APPROVED','REJECTED','BLOCKED')),
    CONSTRAINT ck_products_trade CHECK (trade_status IN ('ON_SALE','ORDERED','SOLD','OFF_SHELF')),
    INDEX ix_products_public (audit_status, trade_status, published_at, id),
    INDEX ix_products_seller (seller_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE favorites (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_favorites_user_product UNIQUE (user_id, product_id),
    CONSTRAINT fk_favorites_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_favorites_product FOREIGN KEY (product_id) REFERENCES products(id),
    INDEX ix_favorites_product_user (product_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE announcements (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(120) NOT NULL,
    content TEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT ck_announcements_status CHECK (status IN ('DRAFT','PUBLISHED')),
    CONSTRAINT ck_announcements_published CHECK (status <> 'PUBLISHED' OR published_at IS NOT NULL),
    INDEX ix_announcements_public (status, published_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- -------------------- V004__wanted_and_product_messages.sql --------------------
-- A-owned data contract; UI and write services will be implemented in A5.
CREATE TABLE wanted_posts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    category_id BIGINT NOT NULL,
    budget DECIMAL(10,2) NOT NULL,
    area_id BIGINT NOT NULL,
    description TEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    closed_by BIGINT NULL,
    close_reason VARCHAR(300) NULL,
    resolved_at TIMESTAMP NULL,
    closed_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_wanted_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_wanted_category FOREIGN KEY (category_id) REFERENCES categories(id),
    CONSTRAINT fk_wanted_area FOREIGN KEY (area_id) REFERENCES meeting_areas(id),
    CONSTRAINT fk_wanted_closed_by FOREIGN KEY (closed_by) REFERENCES users(id),
    CONSTRAINT ck_wanted_budget CHECK (budget >= 0),
    CONSTRAINT ck_wanted_title CHECK (CHAR_LENGTH(TRIM(title)) BETWEEN 1 AND 120),
    CONSTRAINT ck_wanted_description CHECK (CHAR_LENGTH(TRIM(description)) BETWEEN 1 AND 2000),
    CONSTRAINT ck_wanted_status CHECK (status IN ('OPEN','RESOLVED','CLOSED')),
    INDEX ix_wanted_public (status, created_at, id),
    INDEX ix_wanted_user (user_id, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE product_messages (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    parent_id BIGINT NULL,
    content VARCHAR(300) NOT NULL,
    hidden BOOLEAN NOT NULL DEFAULT FALSE,
    hidden_by BIGINT NULL,
    hidden_reason VARCHAR(300) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_messages_product FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT fk_messages_author FOREIGN KEY (author_id) REFERENCES users(id),
    CONSTRAINT fk_messages_parent FOREIGN KEY (parent_id) REFERENCES product_messages(id),
    CONSTRAINT fk_messages_hidden_by FOREIGN KEY (hidden_by) REFERENCES users(id),
    CONSTRAINT ck_messages_content CHECK (CHAR_LENGTH(TRIM(content)) BETWEEN 1 AND 300),
    INDEX ix_messages_product (product_id, hidden, created_at, id),
    INDEX ix_messages_parent (parent_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- -------------------- V004_1__account_recovery.sql --------------------
-- A2 extension; runs after V004 and before the reserved B V005 / C V006.
ALTER TABLE users
    ADD COLUMN credential_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN recovery_code_hash CHAR(64) NULL,
    ADD COLUMN recovery_code_expires_at TIMESTAMP NULL,
    ADD COLUMN recovery_failed_attempts INT NOT NULL DEFAULT 0,
    ADD COLUMN recovery_locked_until TIMESTAMP NULL,
    ADD CONSTRAINT ck_users_credential_version CHECK (credential_version >= 0),
    ADD CONSTRAINT ck_users_recovery_attempts CHECK (recovery_failed_attempts >= 0);

-- -------------------- V005__trade_foundation.sql --------------------
CREATE TABLE orders (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        product_id BIGINT NOT NULL,
                        buyer_id BIGINT NOT NULL,
                        seller_id BIGINT NOT NULL,
                        title_snapshot VARCHAR(120) NOT NULL,
                        price_snapshot DECIMAL(10,2) NOT NULL,
                        status VARCHAR(24) NOT NULL DEFAULT 'PENDING_CONFIRMATION',
                        meeting_area_id BIGINT NULL,
                        meeting_time DATETIME NULL,
                        completed_at DATETIME NULL,
                        ended_at DATETIME NULL,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                        active_product_id BIGINT GENERATED ALWAYS AS
                            (CASE WHEN status IN ('PENDING_CONFIRMATION','WAITING_HANDOVER') THEN product_id ELSE NULL END) STORED,
                        CONSTRAINT fk_orders_product FOREIGN KEY (product_id) REFERENCES products(id),
                        CONSTRAINT fk_orders_buyer FOREIGN KEY (buyer_id) REFERENCES users(id),
                        CONSTRAINT fk_orders_seller FOREIGN KEY (seller_id) REFERENCES users(id),
                        CONSTRAINT fk_orders_area FOREIGN KEY (meeting_area_id) REFERENCES meeting_areas(id),
                        CONSTRAINT ck_orders_parties CHECK (buyer_id <> seller_id),
                        CONSTRAINT ck_orders_price CHECK (price_snapshot >= 0),
                        CONSTRAINT ck_orders_status CHECK (status IN
                                                           ('PENDING_CONFIRMATION','WAITING_HANDOVER','COMPLETED','CANCELLED','REJECTED','ADMIN_CLOSED')),
                        CONSTRAINT ck_orders_completed CHECK (status <> 'COMPLETED' OR completed_at IS NOT NULL),
                        CONSTRAINT ck_orders_meeting CHECK ((meeting_area_id IS NULL) = (meeting_time IS NULL)),
                        CONSTRAINT uk_orders_active_product UNIQUE (active_product_id),
                        INDEX ix_orders_buyer (buyer_id, created_at, id),
                        INDEX ix_orders_seller (seller_id, created_at, id),
                        INDEX ix_orders_completed (status, completed_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
ALTER TABLE products ADD CONSTRAINT fk_products_current_order FOREIGN KEY (current_order_id) REFERENCES orders(id);

CREATE TABLE order_action_logs (
                                   id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                                   order_id BIGINT NOT NULL,
                                   actor_id BIGINT NOT NULL,
                                   action VARCHAR(40) NOT NULL,
                                   from_status VARCHAR(24) NULL,
                                   to_status VARCHAR(24) NOT NULL,
                                   reason VARCHAR(300) NULL,
                                   created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                                   FOREIGN KEY (order_id) REFERENCES orders(id),
                                   FOREIGN KEY (actor_id) REFERENCES users(id),
                                   INDEX ix_order_logs_order (order_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE order_change_requests (
                                       id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                                       order_id BIGINT NOT NULL,
                                       requester_id BIGINT NOT NULL,
                                       kind VARCHAR(16) NOT NULL,
                                       status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
                                       reason VARCHAR(300) NULL,
                                       proposed_area_id BIGINT NULL,
                                       proposed_time DATETIME NULL,
                                       responded_by BIGINT NULL,
                                       responded_at DATETIME NULL,
                                       created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                                       pending_order_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='PENDING' THEN order_id ELSE NULL END) STORED,
                                       FOREIGN KEY (order_id) REFERENCES orders(id),
                                       FOREIGN KEY (requester_id) REFERENCES users(id),
                                       FOREIGN KEY (responded_by) REFERENCES users(id),
                                       FOREIGN KEY (proposed_area_id) REFERENCES meeting_areas(id),
                                       CONSTRAINT ck_changes_kind CHECK (kind IN ('CANCELLATION','APPOINTMENT')),
                                       CONSTRAINT ck_changes_status CHECK (status IN ('PENDING','ACCEPTED','REJECTED','VOIDED')),
                                       CONSTRAINT ck_changes_values CHECK (
                                           (kind='CANCELLATION' AND proposed_area_id IS NULL AND proposed_time IS NULL) OR
                                           (kind='APPOINTMENT' AND proposed_area_id IS NOT NULL AND proposed_time IS NOT NULL)),
                                       CONSTRAINT uk_changes_pending UNIQUE (pending_order_id),
                                       INDEX ix_changes_order (order_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE reviews (
                         id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                         order_id BIGINT NOT NULL,
                         author_id BIGINT NOT NULL,
                         score TINYINT NOT NULL,
                         content VARCHAR(300) NOT NULL,
                         hidden BOOLEAN NOT NULL DEFAULT FALSE,
                         hidden_by BIGINT NULL,
                         hidden_reason VARCHAR(300) NULL,
                         created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                         FOREIGN KEY (order_id) REFERENCES orders(id),
                         FOREIGN KEY (author_id) REFERENCES users(id),
                         FOREIGN KEY (hidden_by) REFERENCES users(id),
                         CONSTRAINT uk_reviews_order UNIQUE (order_id),
                         CONSTRAINT ck_reviews_score CHECK (score BETWEEN 1 AND 5),
                         CONSTRAINT ck_reviews_content CHECK (CHAR_LENGTH(TRIM(content)) BETWEEN 1 AND 300),
                         INDEX ix_reviews_author (author_id, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- -------------------- V005_1__product_image_uploads.sql --------------------
-- B2 image ownership and retention. Existing migrations are not rewritten.
CREATE TABLE product_image_uploads (
    image_path VARCHAR(160) PRIMARY KEY,
    stored_name VARCHAR(40) NOT NULL UNIQUE,
    owner_id BIGINT NOT NULL,
    product_id BIGINT UNIQUE,
    content_type VARCHAR(32) NOT NULL,
    size_bytes INT NOT NULL CHECK (size_bytes BETWEEN 1 AND 5242880),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_product_image_owner FOREIGN KEY (owner_id) REFERENCES users(id),
    CONSTRAINT fk_product_image_product FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT ck_product_image_type CHECK (content_type IN ('image/png','image/jpeg')),
    INDEX ix_product_image_expiry(product_id,expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- -------------------- V005_2__product_gallery_and_owner_management.sql --------------------
-- B's incremental migration after V005_1. Register 5.2 with A before merging.
-- No executed migration is modified, and no product/order/image is deleted.
ALTER TABLE products ADD COLUMN deleted_at TIMESTAMP NULL DEFAULT NULL;
ALTER TABLE product_image_uploads ADD COLUMN sort_order TINYINT NULL;
-- MySQL names the inline UNIQUE(product_id) in V005_1 "product_id".
-- ix_product_image_expiry still supplies the product_id FK index.
ALTER TABLE product_image_uploads DROP INDEX product_id;
UPDATE product_image_uploads SET sort_order=1 WHERE product_id IS NOT NULL;
ALTER TABLE product_image_uploads
    ADD CONSTRAINT uk_product_image_position UNIQUE(product_id,sort_order),
    ADD CONSTRAINT ck_product_image_position CHECK(
        (product_id IS NULL AND sort_order IS NULL) OR
        (product_id IS NOT NULL AND sort_order IS NOT NULL AND sort_order BETWEEN 1 AND 5));
CREATE INDEX ix_products_owner_active ON products(seller_id,deleted_at,created_at,id);

-- -------------------- V007__auditor_and_audit_columns.sql --------------------
-- 成员 C：商品审核留痕。审核权限归管理员，不新增独立角色。
ALTER TABLE products
    ADD COLUMN audited_by BIGINT NULL,
    ADD COLUMN audited_at TIMESTAMP NULL,
    ADD COLUMN audit_note VARCHAR(300) NULL,
    ADD CONSTRAINT fk_products_audited_by FOREIGN KEY (audited_by) REFERENCES users(id);

-- -------------------- V008__statistics_exclude.sql --------------------
-- 成员 C：统计数据开关。
-- excluded_from_stats = TRUE 的商品仍可正常浏览，但不计入统计口径；
-- 另有一张 statistics_reset 表记录"统计清零时间"，清零前创建的记录不再计入统计。
ALTER TABLE products ADD COLUMN excluded_from_stats BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE statistics_reset (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    reset_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reset_by BIGINT NULL,
    CONSTRAINT fk_statistics_reset_user FOREIGN KEY (reset_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- -------------------- V009__sold_at_for_statistics.sql --------------------
-- 成员 C：统计口径修正（组长 2026-10-19 验收反馈 #6）。
-- 成交统计需要「售出时间」：清空统计后，旧商品的新成交必须计入，日成交按售出时间归类，
-- 不再按商品创建时间过滤与归类。
-- 订单模块落地时，写 trade_status = 'SOLD' 的路径必须同步写 sold_at；
-- 未写 sold_at 时统计回退用 created_at 作为售出时间。
ALTER TABLE products ADD COLUMN sold_at TIMESTAMP NULL;

-- -------------------- V010__statistics_timestamp_precision.sql --------------------
-- Preserve V008/V009 checksums; distinguish events within the reset second.
ALTER TABLE products
    MODIFY COLUMN created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    MODIFY COLUMN sold_at TIMESTAMP(6) NULL DEFAULT NULL;
ALTER TABLE statistics_reset
    MODIFY COLUMN reset_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);

-- -------------------- V011__b_trade_moderation_audit.sql --------------------
-- B4/B6管理处置审计。与商品、订单、评价变更使用同一事务。
CREATE TABLE trade_moderation_logs (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NOT NULL,
    order_id BIGINT NULL,
    review_id BIGINT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(32) NOT NULL,
    reason VARCHAR(300) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_trade_moderation_product FOREIGN KEY(product_id) REFERENCES products(id),
    CONSTRAINT fk_trade_moderation_order FOREIGN KEY(order_id) REFERENCES orders(id),
    CONSTRAINT fk_trade_moderation_review FOREIGN KEY(review_id) REFERENCES reviews(id),
    CONSTRAINT fk_trade_moderation_actor FOREIGN KEY(actor_id) REFERENCES users(id),
    CONSTRAINT ck_trade_moderation_action CHECK(action IN ('FORCE_OFF_SHELF','HIDE_REVIEW')),
    CONSTRAINT ck_trade_moderation_reason CHECK(CHAR_LENGTH(TRIM(reason)) BETWEEN 1 AND 300),
    INDEX ix_trade_moderation_product(product_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- -------------------- V012__appointment_building.sql --------------------
-- 旧预约保留空楼栋；新增预约可随区域和时间一起协商楼栋。
ALTER TABLE orders
    ADD COLUMN meeting_building TINYINT NULL AFTER meeting_area_id,
    ADD CONSTRAINT ck_orders_building CHECK (
        meeting_building IS NULL OR
        (meeting_building BETWEEN 1 AND 15 AND meeting_area_id IS NOT NULL AND meeting_time IS NOT NULL)
    );

ALTER TABLE order_change_requests
    ADD COLUMN proposed_building TINYINT NULL AFTER proposed_area_id,
    ADD CONSTRAINT ck_changes_building CHECK (
        proposed_building IS NULL OR (kind='APPOINTMENT' AND proposed_building BETWEEN 1 AND 15)
    );

-- -------------------- V013__product_building.sql --------------------
-- 旧商品未填写的楼栋保留为空，不推测历史地点。
ALTER TABLE products
    ADD COLUMN building_number TINYINT NULL AFTER area_id,
    ADD CONSTRAINT ck_products_building CHECK (building_number IS NULL OR building_number BETWEEN 1 AND 15);

-- -------------------- V014__product_reports.sql --------------------
-- C 举报受理（T5）：举报人 / 商品 / 原因 / 处理状态与处理留痕。
-- 同一人对同一商品同时只能有一条待处理举报：pending_flag 生成列 + 唯一约束，由数据库兜底并发。
CREATE TABLE product_reports (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    reporter_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    reason VARCHAR(300) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    handler_id BIGINT NULL,
    handled_at TIMESTAMP NULL DEFAULT NULL,
    handle_note VARCHAR(300) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    pending_flag TINYINT GENERATED ALWAYS AS (CASE WHEN status = 'PENDING' THEN 1 ELSE NULL END) STORED,
    CONSTRAINT fk_product_reports_reporter FOREIGN KEY (reporter_id) REFERENCES users(id),
    CONSTRAINT fk_product_reports_product FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT fk_product_reports_handler FOREIGN KEY (handler_id) REFERENCES users(id),
    CONSTRAINT ck_product_reports_status CHECK (status IN ('PENDING','PROCESSED','DISMISSED')),
    CONSTRAINT ck_product_reports_reason CHECK (CHAR_LENGTH(TRIM(reason)) BETWEEN 1 AND 300),
    CONSTRAINT uk_product_reports_pending UNIQUE (reporter_id, product_id, pending_flag),
    INDEX ix_product_reports_status (status, created_at, id),
    INDEX ix_product_reports_product (product_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- -------------------- V015__report_categories.sql --------------------
-- 举报分类：举报人提交时必须选择「危险商品」或「污秽商品」，商品详情页按此打红标。
ALTER TABLE product_reports
    ADD COLUMN category VARCHAR(16) NOT NULL DEFAULT 'DANGEROUS';

ALTER TABLE product_reports
    ADD CONSTRAINT ck_product_reports_category CHECK (category IN ('DANGEROUS','OBSCENE'));

-- -------------------- V016__message_reports.sql --------------------
-- 第三类举报「伪劣物品」(QUALITY)；举报对象从商品扩展到商品留言。
ALTER TABLE product_reports DROP CHECK ck_product_reports_category;
ALTER TABLE product_reports
    ADD CONSTRAINT ck_product_reports_category CHECK (category IN ('DANGEROUS','OBSCENE','QUALITY'));

ALTER TABLE product_reports ADD COLUMN target_type VARCHAR(16) NOT NULL DEFAULT 'PRODUCT';
ALTER TABLE product_reports ADD COLUMN message_id BIGINT NULL;
ALTER TABLE product_reports MODIFY COLUMN product_id BIGINT NULL;
ALTER TABLE product_reports
    ADD CONSTRAINT fk_product_reports_message FOREIGN KEY (message_id) REFERENCES product_messages(id);
ALTER TABLE product_reports
    ADD CONSTRAINT ck_product_reports_target CHECK (
        (target_type = 'PRODUCT' AND product_id IS NOT NULL AND message_id IS NULL)
        OR (target_type = 'MESSAGE' AND message_id IS NOT NULL AND product_id IS NULL));

-- 同人同对象只能有一条待处理举报：改用生成的 pending_key（商品/留言都覆盖，NULL 不再是漏洞）
-- 先补 reporter_id 的独立索引：uk_product_reports_pending 是表上唯一以 reporter_id 打头的索引，
-- 外键 fk_product_reports_reporter 靠它支撑；不先补就 DROP，MySQL 8 报 1553 并中断升级。
ALTER TABLE product_reports ADD INDEX ix_product_reports_reporter (reporter_id);
ALTER TABLE product_reports DROP INDEX uk_product_reports_pending;
ALTER TABLE product_reports ADD COLUMN pending_key VARCHAR(96) GENERATED ALWAYS AS (
    CASE WHEN status = 'PENDING'
         THEN CONCAT(reporter_id, '-', target_type, '-', COALESCE(product_id, 0), '-', COALESCE(message_id, 0))
    END) STORED;
ALTER TABLE product_reports
    ADD CONSTRAINT uk_product_reports_pending_key UNIQUE (pending_key);

-- -------------------- V017__announcement_dismissals.sql --------------------
CREATE TABLE announcement_dismissals (
    user_id BIGINT NOT NULL,
    announcement_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, announcement_id),
    CONSTRAINT fk_announcement_dismissals_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_announcement_dismissals_notice FOREIGN KEY (announcement_id) REFERENCES announcements(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
