ALTER TABLE im_message
    ADD COLUMN receiver_hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '接收者是否从个人视图删除';

CREATE TABLE im_group_message_hidden (
    message_id BIGINT NOT NULL COMMENT '群聊消息ID',
    user_id BIGINT NOT NULL COMMENT '仅隐藏此成员的个人视图',
    PRIMARY KEY (message_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='群聊消息接收者个人删除记录';
