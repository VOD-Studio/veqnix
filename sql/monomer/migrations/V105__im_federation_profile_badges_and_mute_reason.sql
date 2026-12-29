-- 跨站用户来源站点自定义身份徽标与群成员禁言原因（配合 Kizuna 0.4.0）。
-- 回滚：ALTER TABLE im_federation_shadow_user DROP COLUMN site_badges; ALTER TABLE im_group_member DROP COLUMN mute_reason;

ALTER TABLE im_federation_shadow_user
    ADD COLUMN site_badges TEXT NULL COMMENT '来源站点自定义身份徽标 JSON 数组';

ALTER TABLE im_group_member
    ADD COLUMN mute_reason VARCHAR(200) NULL COMMENT '禁言原因（本地或跨站同步）';
