CREATE TABLE IF NOT EXISTS im_federation_announcement_call (
    call_id VARCHAR(320) PRIMARY KEY,
    bot_federation_id VARCHAR(320) NOT NULL,
    actor_id BIGINT NOT NULL,
    group_id BIGINT NOT NULL,
    content VARCHAR(2000) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
