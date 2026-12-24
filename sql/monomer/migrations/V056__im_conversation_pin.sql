ALTER TABLE im_conversation
    ADD COLUMN user_a_pinned_at DATETIME(3) DEFAULT NULL COMMENT '用户A的会话置顶时间',
    ADD COLUMN user_b_pinned_at DATETIME(3) DEFAULT NULL COMMENT '用户B的会话置顶时间';

ALTER TABLE im_group_member
    ADD COLUMN pinned_at DATETIME(3) DEFAULT NULL COMMENT '本人的群会话置顶时间';
