-- A2 extension; runs after V004 and before the reserved B V005 / C V006.
ALTER TABLE users
    ADD COLUMN credential_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN recovery_code_hash CHAR(64) NULL,
    ADD COLUMN recovery_code_expires_at TIMESTAMP NULL,
    ADD COLUMN recovery_failed_attempts INT NOT NULL DEFAULT 0,
    ADD COLUMN recovery_locked_until TIMESTAMP NULL,
    ADD CONSTRAINT ck_users_credential_version CHECK (credential_version >= 0),
    ADD CONSTRAINT ck_users_recovery_attempts CHECK (recovery_failed_attempts >= 0);
