-- 按自然周累计的战绩，周一为一周的第一天。本表从上线后的对局开始累计，不回填历史。
CREATE TABLE game_user_stat_week (
    week_start DATE NOT NULL COMMENT '所在周的周一',
    game_type VARCHAR(32) NOT NULL COMMENT '游戏类型编码',
    user_id BIGINT NOT NULL COMMENT '用户ID',
    total_games INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '场次，平局只计场次',
    win_games INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '胜场数',
    lose_games INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '负场数',
    spring_games INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '春天胜局数，斗地主专用',
    PRIMARY KEY (week_start, game_type, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='游戏每周战绩';
