-- 麻将和斗地主可以约定连打几局。一局仍是一个房间，同一桌的各局用 match_id（首局房间ID）串起来。
-- 旧房间和不约定局数的房间，三列都是空。
ALTER TABLE game_mahjong_room
    ADD COLUMN match_id BIGINT DEFAULT NULL COMMENT '多局标识，取首局房间ID；单局为空',
    ADD COLUMN match_rounds TINYINT UNSIGNED DEFAULT NULL COMMENT '约定总局数；单局为空',
    ADD COLUMN match_round TINYINT UNSIGNED DEFAULT NULL COMMENT '当前第几局，从1开始；单局为空',
    ADD UNIQUE KEY uk_game_mahjong_room_match (match_id, match_round);
ALTER TABLE game_ddz_room
    ADD COLUMN match_id BIGINT DEFAULT NULL COMMENT '多局标识，取首局房间ID；单局为空',
    ADD COLUMN match_rounds TINYINT UNSIGNED DEFAULT NULL COMMENT '约定总局数；单局为空',
    ADD COLUMN match_round TINYINT UNSIGNED DEFAULT NULL COMMENT '当前第几局，从1开始；单局为空',
    ADD UNIQUE KEY uk_game_ddz_room_match (match_id, match_round);
ALTER TABLE game_ddz_seat
    ADD COLUMN score INT DEFAULT NULL COMMENT '本局得分，正赢负输；结算时写入，旧对局为空';
