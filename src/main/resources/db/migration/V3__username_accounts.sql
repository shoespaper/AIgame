-- 旧练习账号保留 UUID 和密码，将 UUID 十六进制数字一一映射到 g 至 p。
ALTER TABLE player_account ADD COLUMN username VARCHAR(64) CHARACTER SET ascii COLLATE ascii_general_ci;
UPDATE player_account
SET username = CONCAT('legacy_', REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(user_id, '-', ''), '0', 'g'), '1', 'h'), '2', 'i'), '3', 'j'), '4', 'k'), '5', 'l'), '6', 'm'), '7', 'n'), '8', 'o'), '9', 'p')),
    status = IF(status = 'PENDING_VERIFICATION', 'DISABLED', status),
    session_version = session_version + 1;

ALTER TABLE player_account DROP CHECK ck_player_account_verified,
    DROP CHECK ck_player_account_email, DROP CHECK ck_player_account_status;
ALTER TABLE player_account MODIFY username VARCHAR(64) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL,
    ADD UNIQUE KEY uk_player_username (username),
    ALTER COLUMN status SET DEFAULT 'ACTIVE',
    ADD CONSTRAINT ck_player_status CHECK (status IN ('ACTIVE', 'DISABLED')),
    ADD CONSTRAINT ck_player_name CHECK (CHAR_LENGTH(username) > 0 AND NOT REGEXP_LIKE(username, '[^A-Za-z_]', 'c')),
    DROP INDEX uk_player_account_email, DROP COLUMN email_normalized, DROP COLUMN email_verified_at;
DROP TABLE account_link;
