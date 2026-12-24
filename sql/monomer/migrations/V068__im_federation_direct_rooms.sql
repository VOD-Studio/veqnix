ALTER TABLE im_federation_room
    ADD COLUMN kind VARCHAR(12) NOT NULL DEFAULT 'group',
    ADD COLUMN direct_initiator_id BIGINT NULL,
    ADD COLUMN direct_target VARCHAR(320) NULL,
    ADD UNIQUE KEY uk_im_fed_direct_owner (direct_initiator_id, direct_target);
