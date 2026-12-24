CREATE TABLE IF NOT EXISTS sys_user_social (
    provider VARCHAR(32) COLLATE utf8mb4_bin NOT NULL COMMENT '登录提供方',
    client_id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL COMMENT '提供方应用标识',
    subject VARCHAR(191) COLLATE utf8mb4_bin NOT NULL COMMENT '应用范围内的用户标识',
    user_id BIGINT NOT NULL COMMENT '平台用户 ID',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (provider, client_id, subject),
    KEY idx_user_social_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='第三方登录身份';

ALTER TABLE sys_user MODIFY COLUMN avatar VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin
    DEFAULT '' COMMENT '头像地址';
