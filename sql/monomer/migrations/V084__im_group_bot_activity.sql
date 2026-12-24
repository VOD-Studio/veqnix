-- 群主动行为仅在管理员显式开启后生效。时间为站点当地时间。
CREATE TABLE IF NOT EXISTS im_group_bot_activity (
    group_id BIGINT NOT NULL PRIMARY KEY,
    editor_id BIGINT NOT NULL,
    welcome BOOLEAN NOT NULL DEFAULT FALSE,
    review_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    proactive BOOLEAN NOT NULL DEFAULT FALSE,
    summary_time VARCHAR(5) NOT NULL DEFAULT '',
    reminder_time VARCHAR(5) NOT NULL DEFAULT '',
    reminder_text VARCHAR(300) NOT NULL DEFAULT '',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_bot_summary (summary_time),
    KEY idx_bot_reminder (reminder_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS im_group_bot_preference (
    group_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    preference VARCHAR(300) NOT NULL,
    PRIMARY KEY (group_id,user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
