-- ============================================================
-- V073__im_group_notice_message_type.sql
-- IM 群聊动态系统提醒（msg_type = 12）：持久化记录群公告修改、
-- 群昵称变更、入退群、移除成员、禁言/解禁、管理员变更、群名/头像修改、
-- 群主转让与跨站群聊开关等动态，供聊天时间线与群聊「历史动态」面板共用。
-- ============================================================

ALTER TABLE `monomer-lxq-cloud`.`im_group_message`
    DROP CHECK chk_im_group_message_type,
    ADD CONSTRAINT chk_im_group_message_type CHECK (msg_type IN (1,2,3,4,5,6,7,8,9,10,11,12));
