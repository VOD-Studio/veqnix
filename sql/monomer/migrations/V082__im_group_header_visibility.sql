-- 只影响本人聊天窗口的顶部展示，保留公告已读状态及群置顶内容。
ALTER TABLE im_group_member
    ADD COLUMN announcement_hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '本人隐藏本群公告栏',
    ADD COLUMN pins_hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '本人隐藏本群置顶栏';
