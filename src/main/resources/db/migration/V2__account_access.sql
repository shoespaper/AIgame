-- 密码修改或重置后递增版本，使所有设备上的旧会话失效。
ALTER TABLE player_account
    ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN terms_accepted_at DATETIME(6) NULL;

-- 每种用途只保留最后发出的一条凭据。消费和密码更新在同一事务完成。
CREATE TABLE account_link (
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    purpose VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    token_hash BINARY(32) NOT NULL,
    issued_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, purpose),
    UNIQUE KEY uk_account_link_token (token_hash),
    CONSTRAINT fk_account_link_user FOREIGN KEY (user_id) REFERENCES player_account(user_id) ON DELETE CASCADE,
    CONSTRAINT ck_account_link_purpose CHECK (purpose IN ('verify', 'reset'))
) ENGINE=InnoDB;
