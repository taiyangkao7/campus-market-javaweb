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
