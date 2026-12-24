ALTER TABLE im_federation_reaction
    ADD COLUMN media_id VARCHAR(320) NULL,
    ADD COLUMN media_url VARCHAR(512) NULL,
    ADD COLUMN media_mime_type VARCHAR(100) NULL,
    ADD COLUMN media_alt VARCHAR(160) NULL,
    ADD COLUMN media_width INT NULL,
    ADD COLUMN media_height INT NULL,
    ADD KEY idx_im_fed_reaction_media_id (media_id);

ALTER TABLE im_federation_shadow_user
    ADD COLUMN avatar_media_id VARCHAR(320) NOT NULL DEFAULT '';
