-- 帖子点赞。点赞数冗余在帖子上，与点赞记录在同一事务内增减。
CREATE TABLE forum_post_like (
    post_id BIGINT NOT NULL COMMENT '帖子ID',
    user_id BIGINT NOT NULL COMMENT '点赞用户ID（不建外键）',
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '点赞时间',
    PRIMARY KEY (post_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='论坛帖子点赞';

ALTER TABLE forum_post
    ADD COLUMN like_count INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '点赞数';
