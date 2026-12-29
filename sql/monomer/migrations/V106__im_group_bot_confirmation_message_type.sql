-- 群机器人待确认操作卡片（msg_type = 13），保留原有群消息类型。
ALTER TABLE `monomer-lxq-cloud`.`im_group_message`
    DROP CHECK chk_im_group_message_type,
    ADD CONSTRAINT chk_im_group_message_type CHECK (msg_type IN (1,2,3,4,5,6,7,8,9,10,11,12,13));
