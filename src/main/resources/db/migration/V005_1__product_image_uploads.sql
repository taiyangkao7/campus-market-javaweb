-- B2 image ownership and retention. Existing migrations are not rewritten.
CREATE TABLE product_image_uploads (
    image_path VARCHAR(160) PRIMARY KEY,
    stored_name VARCHAR(40) NOT NULL UNIQUE,
    owner_id BIGINT NOT NULL,
    product_id BIGINT UNIQUE,
    content_type VARCHAR(32) NOT NULL,
    size_bytes INT NOT NULL CHECK (size_bytes BETWEEN 1 AND 5242880),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_product_image_owner FOREIGN KEY (owner_id) REFERENCES users(id),
    CONSTRAINT fk_product_image_product FOREIGN KEY (product_id) REFERENCES products(id),
    CONSTRAINT ck_product_image_type CHECK (content_type IN ('image/png','image/jpeg')),
    INDEX ix_product_image_expiry(product_id,expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
