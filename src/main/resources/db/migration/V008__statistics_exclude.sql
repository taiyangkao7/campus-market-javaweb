-- 成员 C：统计数据开关。
-- excluded_from_stats = TRUE 的商品仍可正常浏览，但不计入统计口径；
-- 另有一张 statistics_reset 表记录"统计清零时间"，清零前创建的记录不再计入统计。
ALTER TABLE products ADD COLUMN excluded_from_stats BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE statistics_reset (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    reset_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reset_by BIGINT NULL,
    CONSTRAINT fk_statistics_reset_user FOREIGN KEY (reset_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
