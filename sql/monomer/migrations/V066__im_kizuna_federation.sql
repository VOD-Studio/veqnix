CREATE TABLE IF NOT EXISTS im_federation_room (
    group_id BIGINT PRIMARY KEY,
    federation_room_id VARCHAR(320) NOT NULL,
    owner_domain VARCHAR(255) NOT NULL,
    role VARCHAR(12) NOT NULL,
    archived BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_im_fed_room_address (federation_room_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

-- 影子身份从独立号段分配，永远不写入登录账号表 sys_user。
CREATE TABLE IF NOT EXISTS im_federation_shadow_user (
    user_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    federation_id VARCHAR(320) NOT NULL,
    display_name VARCHAR(160) NOT NULL,
    avatar_url VARCHAR(2048) NOT NULL DEFAULT '',
    bio VARCHAR(500) NOT NULL DEFAULT '',
    anonymized BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_im_fed_shadow_address (federation_id)
) ENGINE=InnoDB AUTO_INCREMENT=8000000000000000 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS im_federation_message (
    message_id BIGINT PRIMARY KEY,
    group_id BIGINT NOT NULL,
    federation_id VARCHAR(320) NULL,
    seq BIGINT NULL,
    txn_id VARCHAR(128) NULL,
    event_type VARCHAR(120) NOT NULL,
    payload JSON NOT NULL,
    fallback_text VARCHAR(2000) NOT NULL,
    reply_to VARCHAR(320) NOT NULL DEFAULT '',
    UNIQUE KEY uk_im_fed_message_address (federation_id),
    UNIQUE KEY uk_im_fed_message_seq (group_id, seq),
    UNIQUE KEY uk_im_fed_message_txn (group_id, txn_id),
    KEY idx_im_fed_message_group (group_id, message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS im_federation_member_seq (
    group_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    seq BIGINT NOT NULL,
    PRIMARY KEY (group_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

-- 按提交顺序分配游标，避免并发事务先提交大游标而跳过稍后提交的小游标。
CREATE TABLE IF NOT EXISTS im_federation_cursor (
    id TINYINT PRIMARY KEY,
    last_cursor BIGINT NOT NULL
) ENGINE=InnoDB;
INSERT IGNORE INTO im_federation_cursor (id, last_cursor) VALUES (1, 0);

CREATE TABLE IF NOT EXISTS im_federation_outbox (
    cursor_id BIGINT PRIMARY KEY,
    event_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(120) NOT NULL,
    group_id BIGINT NOT NULL,
    federation_room_id VARCHAR(320) NOT NULL,
    actor_id BIGINT NOT NULL,
    txn_id VARCHAR(128) NULL,
    payload JSON NOT NULL,
    fallback_text VARCHAR(2000) NOT NULL,
    occurred_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_im_fed_outbox_event (event_id),
    UNIQUE KEY uk_im_fed_outbox_txn (group_id, event_type, txn_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
