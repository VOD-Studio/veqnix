-- 保留多媒体联邦事件中的全部有界条目及签名播放地址，收藏继续保存完整快照。
ALTER TABLE im_group_message
    MODIFY COLUMN content TEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL
    COMMENT '消息内容（按消息类型存储正文或媒体 JSON）';

ALTER TABLE im_message_favorite
    MODIFY COLUMN content TEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT ('')
    COMMENT '收藏时的消息内容快照';
