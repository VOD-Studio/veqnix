ALTER TABLE im_message
    ADD COLUMN sender_hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '发送者是否从个人视图删除';

ALTER TABLE im_group_message
    ADD COLUMN sender_hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '发送者是否从个人视图删除';

ALTER TABLE im_conversation
    ADD COLUMN user_a_hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '用户A是否从会话列表移除',
    ADD COLUMN user_b_hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '用户B是否从会话列表移除';

ALTER TABLE im_group_member
    ADD COLUMN conversation_hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '本人是否从会话列表移除群聊';
