-- 其他站点的机器人账号。历史影子身份在边车下次同步资料时更新。
ALTER TABLE im_federation_shadow_user
    ADD COLUMN is_bot BOOLEAN NOT NULL DEFAULT FALSE;
