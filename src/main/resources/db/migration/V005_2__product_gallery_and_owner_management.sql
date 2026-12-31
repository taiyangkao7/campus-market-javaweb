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
