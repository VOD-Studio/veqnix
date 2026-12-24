CREATE TABLE IF NOT EXISTS im_attachment (
    id                CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    owner_id          BIGINT        NOT NULL,
    file_name         VARCHAR(160)  NOT NULL,
    size_bytes        BIGINT        NOT NULL,
    media_type        VARCHAR(160)  NOT NULL,
    direct_message_id BIGINT        DEFAULT NULL,
    group_message_id  BIGINT        DEFAULT NULL,
    created_at        DATETIME(3)   NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_attachment_direct_message (direct_message_id),
    UNIQUE KEY uk_im_attachment_group_message (group_message_id),
    KEY idx_im_attachment_unbound (direct_message_id, group_message_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天文件附件';
