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
