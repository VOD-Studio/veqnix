-- 文件消息类型 9，附件引用保存在消息的 content 字段。
ALTER TABLE im_message
    DROP CHECK im_message_chk_2,
    ADD CONSTRAINT im_message_chk_2 CHECK (msg_type IN (1,2,3,4,5,6,7,8,9));

ALTER TABLE im_group_message
    DROP CHECK chk_im_group_message_type,
    ADD CONSTRAINT chk_im_group_message_type CHECK (msg_type IN (1,2,3,4,5,6,7,8,9));
