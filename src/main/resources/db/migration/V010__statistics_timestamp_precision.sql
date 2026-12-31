-- Preserve V008/V009 checksums; distinguish events within the reset second.
ALTER TABLE products
    MODIFY COLUMN created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    MODIFY COLUMN sold_at TIMESTAMP(6) NULL DEFAULT NULL;
ALTER TABLE statistics_reset
    MODIFY COLUMN reset_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);
