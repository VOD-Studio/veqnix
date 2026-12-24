-- 多人房间的加入方式。旧房间和不指定时都是所有人可加入。
ALTER TABLE game_ddz_room
    ADD COLUMN access_mode VARCHAR(8) NOT NULL DEFAULT 'PUBLIC' COMMENT '谁能加入：PUBLIC所有人/FRIEND好友/CODE凭房间号';
ALTER TABLE game_mahjong_room
    ADD COLUMN access_mode VARCHAR(8) NOT NULL DEFAULT 'PUBLIC' COMMENT '谁能加入：PUBLIC所有人/FRIEND好友/CODE凭房间号';
ALTER TABLE game_nms_room
    ADD COLUMN access_mode VARCHAR(8) NOT NULL DEFAULT 'PUBLIC' COMMENT '谁能加入：PUBLIC所有人/FRIEND好友/CODE凭房间号';
ALTER TABLE game_werewolf_room
    ADD COLUMN access_mode VARCHAR(8) NOT NULL DEFAULT 'PUBLIC' COMMENT '谁能加入：PUBLIC所有人/FRIEND好友/CODE凭房间号';
