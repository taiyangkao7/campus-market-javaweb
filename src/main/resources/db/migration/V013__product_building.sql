-- 旧商品未填写的楼栋保留为空，不推测历史地点。
ALTER TABLE products
    ADD COLUMN building_number TINYINT NULL AFTER area_id,
    ADD CONSTRAINT ck_products_building CHECK (building_number IS NULL OR building_number BETWEEN 1 AND 15);
