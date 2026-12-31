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
