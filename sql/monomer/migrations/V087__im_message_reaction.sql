-- 单聊和普通群消息的表情回应。跨站群消息仍使用 im_federation_reaction。
-- 每人对同一条消息的同一个表情只有一行，取消回应即删行。
CREATE TABLE IF NOT EXISTS im_message_reaction (
  id BIGINT NOT NULL AUTO_INCREMENT,
  source_type TINYINT UNSIGNED NOT NULL COMMENT '1单聊 2群聊',
  message_id BIGINT NOT NULL COMMENT '单聊为 im_message.id，群聊为 im_group_message.id',
  user_id BIGINT NOT NULL COMMENT '回应人用户ID',
  emoji VARCHAR(64) NOT NULL COMMENT '表情字符',
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_im_message_reaction (source_type, message_id, user_id, emoji),
  CONSTRAINT chk_im_message_reaction_source CHECK (source_type IN (1,2))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 消息表情回应';
