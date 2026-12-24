-- 群内置顶消息，独立于个人会话置顶。
CREATE TABLE IF NOT EXISTS im_group_pinned_message (
  id BIGINT NOT NULL AUTO_INCREMENT,
  group_id BIGINT NOT NULL,
  message_id BIGINT NOT NULL,
  pinned_by BIGINT NOT NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_im_group_pin_message (group_id, message_id),
  KEY idx_im_group_pin_group_time (group_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='群内置顶消息';
