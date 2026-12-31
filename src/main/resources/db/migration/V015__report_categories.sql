-- 举报分类：举报人提交时必须选择「危险商品」或「污秽商品」，商品详情页按此打红标。
ALTER TABLE product_reports
    ADD COLUMN category VARCHAR(16) NOT NULL DEFAULT 'DANGEROUS';

ALTER TABLE product_reports
    ADD CONSTRAINT ck_product_reports_category CHECK (category IN ('DANGEROUS','OBSCENE'));
