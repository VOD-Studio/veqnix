-- V076: 群聊虚拟 AI 机器人配置表（每群独立昵称、头像与启停状态；虚拟成员固定 user_id = -2）
CREATE TABLE IF NOT EXISTS im_group_bot (
  group_id BIGINT NOT NULL COMMENT '群ID',
  enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用（1启用 0停用）',
  bot_name VARCHAR(30) NOT NULL DEFAULT '云小助' COMMENT '机器人在本群的昵称',
  bot_avatar VARCHAR(190) NOT NULL DEFAULT '' COMMENT '机器人在本群的头像路径（/statics/...）',
  updated_by BIGINT DEFAULT NULL COMMENT '最后修改人用户ID',
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (group_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
