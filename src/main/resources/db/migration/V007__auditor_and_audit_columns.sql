-- 成员 C：商品审核留痕。审核权限归管理员，不新增独立角色。
ALTER TABLE products
    ADD COLUMN audited_by BIGINT NULL,
    ADD COLUMN audited_at TIMESTAMP NULL,
    ADD COLUMN audit_note VARCHAR(300) NULL,
    ADD CONSTRAINT fk_products_audited_by FOREIGN KEY (audited_by) REFERENCES users(id);
