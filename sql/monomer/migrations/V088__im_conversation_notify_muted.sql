-- 本人的会话免打扰。只影响自己的提醒，与群内禁言 im_group_member.muted 无关。
ALTER TABLE im_conversation
    ADD COLUMN user_a_notify_muted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '用户A是否开启免打扰',
    ADD COLUMN user_b_notify_muted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '用户B是否开启免打扰';

ALTER TABLE im_group_member
    ADD COLUMN notify_muted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '本人是否对该群开启免打扰';
