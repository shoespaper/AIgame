-- 归属始终与业务标识组合。内置世界书不需要玩家记录，删书也不级联删档。
CREATE TABLE player_worldbook (
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    book_id VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    document JSON NOT NULL,
    PRIMARY KEY (user_id, book_id),
    FOREIGN KEY (user_id) REFERENCES player_account(user_id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE game_save (
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    game_id VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision BIGINT NOT NULL,
    snapshot JSON NOT NULL,
    timeline JSON NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id, game_id),
    KEY ix_saved_recent (user_id, updated_at DESC, game_id),
    FOREIGN KEY (user_id) REFERENCES player_account(user_id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- 每次结算只追加一条，普通读档和历史列表均无需加载全部回合前快照。
CREATE TABLE game_turn (
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    game_id VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision BIGINT NOT NULL,
    turn_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    before_state JSON NOT NULL,
    turn_entry JSON NOT NULL,
    PRIMARY KEY (user_id, game_id, revision),
    UNIQUE KEY uk_game_turn (user_id, game_id, turn_id),
    FOREIGN KEY (user_id, game_id) REFERENCES game_save(user_id, game_id) ON DELETE CASCADE
) ENGINE=InnoDB;
