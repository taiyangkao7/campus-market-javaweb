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
