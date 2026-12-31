CREATE TABLE IF NOT EXISTS users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    account VARCHAR(40) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    nickname VARCHAR(40) NOT NULL,
    contact VARCHAR(120),
    role VARCHAR(16) NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    credential_version BIGINT NOT NULL DEFAULT 0 CHECK (credential_version >= 0),
    recovery_code_hash CHAR(64),
    recovery_code_expires_at TIMESTAMP,
    recovery_failed_attempts INT NOT NULL DEFAULT 0 CHECK (recovery_failed_attempts >= 0),
    recovery_locked_until TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS categories (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(40) NOT NULL UNIQUE,
    enabled BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE IF NOT EXISTS meeting_areas (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(60) NOT NULL UNIQUE,
    enabled BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE IF NOT EXISTS products (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    seller_id BIGINT NOT NULL REFERENCES users(id),
    title VARCHAR(120) NOT NULL,
    category_id BIGINT NOT NULL REFERENCES categories(id),
    area_id BIGINT NOT NULL REFERENCES meeting_areas(id),
    price DECIMAL(10,2) NOT NULL CHECK (price >= 0),
    building_number TINYINT CHECK (building_number IS NULL OR building_number BETWEEN 1 AND 15),
    condition_text VARCHAR(40) NOT NULL DEFAULT '成色见描述',
    description TEXT NOT NULL,
    image_path VARCHAR(500),
    deleted_at TIMESTAMP,
    course_name VARCHAR(80),
    major VARCHAR(80),
    edition VARCHAR(40),
    isbn VARCHAR(20),
    audit_status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (audit_status IN ('PENDING','APPROVED','REJECTED','BLOCKED')),
    trade_status VARCHAR(16) NOT NULL DEFAULT 'ON_SALE' CHECK (trade_status IN ('ON_SALE','ORDERED','SOLD','OFF_SHELF')),
    current_order_id BIGINT,
    sold_at TIMESTAMP(6),
    excluded_from_stats BOOLEAN NOT NULL DEFAULT FALSE,
    audited_by BIGINT REFERENCES users(id),
    audited_at TIMESTAMP,
    audit_note VARCHAR(300),
    published_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS ix_products_public ON products(audit_status, trade_status, published_at, id);
CREATE TABLE IF NOT EXISTS statistics_reset (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reset_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reset_by BIGINT REFERENCES users(id)
);
CREATE TABLE IF NOT EXISTS favorites (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    product_id BIGINT NOT NULL REFERENCES products(id),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_favorites_user_product UNIQUE(user_id, product_id)
);
CREATE INDEX IF NOT EXISTS ix_favorites_product_user ON favorites(product_id, user_id);
CREATE TABLE IF NOT EXISTS announcements (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(120) NOT NULL,
    content TEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','PUBLISHED')),
    published_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_announcements_published CHECK(status <> 'PUBLISHED' OR published_at IS NOT NULL)
);
CREATE INDEX IF NOT EXISTS ix_announcements_public ON announcements(status, published_at, id);
CREATE TABLE IF NOT EXISTS announcement_dismissals (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    announcement_id BIGINT NOT NULL REFERENCES announcements(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, announcement_id)
);

CREATE TABLE IF NOT EXISTS wanted_posts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    title VARCHAR(120) NOT NULL CHECK (CHAR_LENGTH(TRIM(title)) BETWEEN 1 AND 120),
    category_id BIGINT NOT NULL REFERENCES categories(id),
    budget DECIMAL(10,2) NOT NULL CHECK (budget >= 0),
    area_id BIGINT NOT NULL REFERENCES meeting_areas(id),
    description TEXT NOT NULL CHECK (CHAR_LENGTH(TRIM(description)) BETWEEN 1 AND 2000),
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','RESOLVED','CLOSED')),
    closed_by BIGINT REFERENCES users(id),
    close_reason VARCHAR(300),
    resolved_at TIMESTAMP,
    closed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS ix_wanted_public ON wanted_posts(status, created_at, id);
CREATE INDEX IF NOT EXISTS ix_wanted_user ON wanted_posts(user_id, created_at, id);
CREATE TABLE IF NOT EXISTS product_messages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NOT NULL REFERENCES products(id),
    author_id BIGINT NOT NULL REFERENCES users(id),
    parent_id BIGINT REFERENCES product_messages(id),
    content VARCHAR(300) NOT NULL CHECK (CHAR_LENGTH(TRIM(content)) BETWEEN 1 AND 300),
    hidden BOOLEAN NOT NULL DEFAULT FALSE,
    hidden_by BIGINT REFERENCES users(id),
    hidden_reason VARCHAR(300),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS ix_messages_product ON product_messages(product_id, hidden, created_at, id);
CREATE INDEX IF NOT EXISTS ix_messages_parent ON product_messages(parent_id, id);

-- B1：交易基础表，供preview和H2测试使用
CREATE TABLE IF NOT EXISTS orders (
                                      id BIGINT AUTO_INCREMENT PRIMARY KEY,
                                      product_id BIGINT NOT NULL REFERENCES products(id),
    buyer_id BIGINT NOT NULL REFERENCES users(id),
    seller_id BIGINT NOT NULL REFERENCES users(id),
    title_snapshot VARCHAR(120) NOT NULL,
    price_snapshot DECIMAL(10,2) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING_CONFIRMATION',
    meeting_area_id BIGINT REFERENCES meeting_areas(id),
    meeting_building TINYINT,
    meeting_time TIMESTAMP,
    completed_at TIMESTAMP,
    ended_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
    ON UPDATE CURRENT_TIMESTAMP,
    active_product_id BIGINT GENERATED ALWAYS AS (
                                                     CASE
                                                     WHEN status IN ('PENDING_CONFIRMATION', 'WAITING_HANDOVER')
    THEN product_id
    ELSE NULL
    END
    ),
    CONSTRAINT ck_orders_parties CHECK (buyer_id <> seller_id),
    CONSTRAINT ck_orders_price CHECK (price_snapshot >= 0),
    CONSTRAINT ck_orders_status CHECK (
                                          status IN (
                                          'PENDING_CONFIRMATION', 'WAITING_HANDOVER',
                                          'COMPLETED', 'CANCELLED', 'REJECTED', 'ADMIN_CLOSED'
                                                    )
    ),
    CONSTRAINT ck_orders_completed CHECK (
                                             status <> 'COMPLETED' OR completed_at IS NOT NULL
                                         ),
    CONSTRAINT ck_orders_meeting CHECK (
(meeting_area_id IS NULL) = (meeting_time IS NULL)
    ),
    CONSTRAINT ck_orders_building CHECK (
        meeting_building IS NULL OR
        (meeting_building BETWEEN 1 AND 15 AND meeting_area_id IS NOT NULL AND meeting_time IS NOT NULL)
    ),
    CONSTRAINT uk_orders_active_product UNIQUE (active_product_id)
    );

CREATE INDEX IF NOT EXISTS ix_orders_buyer
    ON orders(buyer_id, created_at, id);
CREATE INDEX IF NOT EXISTS ix_orders_seller
    ON orders(seller_id, created_at, id);
CREATE INDEX IF NOT EXISTS ix_orders_completed
    ON orders(status, completed_at, id);

ALTER TABLE products
    ADD CONSTRAINT IF NOT EXISTS fk_products_current_order
    FOREIGN KEY (current_order_id) REFERENCES orders(id);

CREATE TABLE IF NOT EXISTS order_action_logs (
                                                 id BIGINT AUTO_INCREMENT PRIMARY KEY,
                                                 order_id BIGINT NOT NULL REFERENCES orders(id),
    actor_id BIGINT NOT NULL REFERENCES users(id),
    action VARCHAR(40) NOT NULL,
    from_status VARCHAR(24),
    to_status VARCHAR(24) NOT NULL,
    reason VARCHAR(300),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
    );

CREATE INDEX IF NOT EXISTS ix_order_logs_order
    ON order_action_logs(order_id, id);

CREATE TABLE IF NOT EXISTS order_change_requests (
                                                     id BIGINT AUTO_INCREMENT PRIMARY KEY,
                                                     order_id BIGINT NOT NULL REFERENCES orders(id),
    requester_id BIGINT NOT NULL REFERENCES users(id),
    kind VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    reason VARCHAR(300),
    proposed_area_id BIGINT REFERENCES meeting_areas(id),
    proposed_building TINYINT,
    proposed_time TIMESTAMP,
    responded_by BIGINT REFERENCES users(id),
    responded_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    pending_order_id BIGINT GENERATED ALWAYS AS (
                                                    CASE WHEN status = 'PENDING' THEN order_id ELSE NULL END
                                                ),
    CONSTRAINT ck_changes_kind CHECK (
                                         kind IN ('CANCELLATION', 'APPOINTMENT')
    ),
    CONSTRAINT ck_changes_status CHECK (
                                           status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'VOIDED')
    ),
    CONSTRAINT ck_changes_values CHECK (
(
                                           kind = 'CANCELLATION'
                                           AND proposed_area_id IS NULL
                                           AND proposed_time IS NULL
)
    OR
(
    kind = 'APPOINTMENT'
    AND proposed_area_id IS NOT NULL
    AND proposed_time IS NOT NULL
)
    ),
    CONSTRAINT ck_changes_building CHECK (
        proposed_building IS NULL OR (kind='APPOINTMENT' AND proposed_building BETWEEN 1 AND 15)
    ),
    CONSTRAINT uk_changes_pending UNIQUE (pending_order_id)
    );

CREATE INDEX IF NOT EXISTS ix_changes_order
    ON order_change_requests(order_id, id);

CREATE TABLE IF NOT EXISTS reviews (
                                       id BIGINT AUTO_INCREMENT PRIMARY KEY,
                                       order_id BIGINT NOT NULL REFERENCES orders(id),
    author_id BIGINT NOT NULL REFERENCES users(id),
    score TINYINT NOT NULL,
    content VARCHAR(300) NOT NULL,
    hidden BOOLEAN NOT NULL DEFAULT FALSE,
    hidden_by BIGINT REFERENCES users(id),
    hidden_reason VARCHAR(300),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_reviews_order UNIQUE (order_id),
    CONSTRAINT ck_reviews_score CHECK (score BETWEEN 1 AND 5),
    CONSTRAINT ck_reviews_content CHECK (
                                            CHAR_LENGTH(TRIM(content)) BETWEEN 1 AND 300
    )
    );

CREATE INDEX IF NOT EXISTS ix_reviews_author
    ON reviews(author_id, created_at, id);


-- BEGIN B2 PRODUCT IMAGE UPLOADS PREVIEW 5.1 + 5.2
CREATE TABLE IF NOT EXISTS product_image_uploads (
    image_path VARCHAR(160) PRIMARY KEY,
    stored_name VARCHAR(40) NOT NULL UNIQUE,
    owner_id BIGINT NOT NULL REFERENCES users(id),
    product_id BIGINT REFERENCES products(id),
    sort_order TINYINT,
    content_type VARCHAR(32) NOT NULL CHECK(content_type IN ('image/png','image/jpeg')),
    size_bytes INT NOT NULL CHECK(size_bytes BETWEEN 1 AND 5242880),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_product_image_position UNIQUE(product_id,sort_order),
    CONSTRAINT ck_product_image_position CHECK(
        (product_id IS NULL AND sort_order IS NULL) OR
        (product_id IS NOT NULL AND sort_order IS NOT NULL AND sort_order BETWEEN 1 AND 5))
);
CREATE INDEX IF NOT EXISTS ix_product_image_expiry ON product_image_uploads(product_id,expires_at);
-- END B2 PRODUCT IMAGE UPLOADS PREVIEW 5.1 + 5.2

CREATE INDEX IF NOT EXISTS ix_products_owner_active ON products(seller_id,deleted_at,created_at,id);

CREATE TABLE IF NOT EXISTS trade_moderation_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NOT NULL REFERENCES products(id),
    order_id BIGINT REFERENCES orders(id),
    review_id BIGINT REFERENCES reviews(id),
    actor_id BIGINT NOT NULL REFERENCES users(id),
    action VARCHAR(32) NOT NULL CHECK(action IN ('FORCE_OFF_SHELF','HIDE_REVIEW')),
    reason VARCHAR(300) NOT NULL CHECK(CHAR_LENGTH(TRIM(reason)) BETWEEN 1 AND 300),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);
CREATE INDEX IF NOT EXISTS ix_trade_moderation_product ON trade_moderation_logs(product_id,id);

-- BEGIN C PRODUCT REPORTS PREVIEW (V014–V016)
CREATE TABLE IF NOT EXISTS product_reports (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reporter_id BIGINT NOT NULL REFERENCES users(id),
    product_id BIGINT REFERENCES products(id),
    message_id BIGINT REFERENCES product_messages(id),
    target_type VARCHAR(16) NOT NULL DEFAULT 'PRODUCT',
    reason VARCHAR(300) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    category VARCHAR(16) NOT NULL DEFAULT 'DANGEROUS',
    handler_id BIGINT REFERENCES users(id),
    handled_at TIMESTAMP,
    handle_note VARCHAR(300),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    pending_key VARCHAR(96) GENERATED ALWAYS AS (
        CASE WHEN status = 'PENDING'
             THEN CONCAT(reporter_id, '-', target_type, '-', COALESCE(product_id, 0), '-', COALESCE(message_id, 0))
        END),
    CONSTRAINT ck_product_reports_status CHECK (status IN ('PENDING','PROCESSED','DISMISSED')),
    CONSTRAINT ck_product_reports_category CHECK (category IN ('DANGEROUS','OBSCENE','QUALITY')),
    CONSTRAINT ck_product_reports_target CHECK (
        (target_type = 'PRODUCT' AND product_id IS NOT NULL AND message_id IS NULL)
        OR (target_type = 'MESSAGE' AND message_id IS NOT NULL AND product_id IS NULL)),
    CONSTRAINT uk_product_reports_pending_key UNIQUE (pending_key)
);
CREATE INDEX IF NOT EXISTS ix_product_reports_status ON product_reports(status, created_at, id);
-- END C PRODUCT REPORTS PREVIEW (V014–V016)
