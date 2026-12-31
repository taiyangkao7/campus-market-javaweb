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
