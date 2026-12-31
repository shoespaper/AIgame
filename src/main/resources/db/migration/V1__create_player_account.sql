-- 服务端分配稳定 UUID。邮箱按统一规则规范化后写入，改邮箱不改变归属。
CREATE TABLE player_account (
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    email_normalized VARCHAR(254) COLLATE utf8mb4_0900_as_ci NOT NULL,
    password_hash VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING_VERIFICATION',
    email_verified_at DATETIME(6) NULL DEFAULT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id),
    UNIQUE KEY uk_player_account_email (email_normalized),
    CONSTRAINT ck_player_account_status CHECK (status IN ('PENDING_VERIFICATION', 'ACTIVE', 'DISABLED')),
    CONSTRAINT ck_player_account_verified CHECK (status <> 'ACTIVE' OR email_verified_at IS NOT NULL),
    CONSTRAINT ck_player_account_email CHECK (CHAR_LENGTH(TRIM(email_normalized)) > 0),
    CONSTRAINT ck_player_account_password CHECK (CHAR_LENGTH(TRIM(password_hash)) > 0)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_cs;
