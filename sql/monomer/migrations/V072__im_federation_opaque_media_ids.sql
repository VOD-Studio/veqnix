ALTER TABLE im_federation_message
    ADD COLUMN media_id VARCHAR(64) NULL,
    ADD UNIQUE KEY uk_im_fed_media_id (media_id);
