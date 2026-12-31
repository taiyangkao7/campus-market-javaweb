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
