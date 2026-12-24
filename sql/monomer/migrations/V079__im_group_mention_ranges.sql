-- 一条消息可以多次提及同一个成员，保存每处提及的正文区间。
ALTER TABLE im_group_message
    MODIFY COLUMN mention_json MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT ('')
    COMMENT '@提及快照及正文区间，userId=-1 为 @所有人，空串表示无提及';
