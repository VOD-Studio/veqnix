ALTER TABLE im_federation_message
    ADD COLUMN edited BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN edit_seq BIGINT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS im_federation_reaction (
    message_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    emoji VARCHAR(64) NOT NULL,
    active BOOLEAN NOT NULL,
    seq BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (message_id, user_id, emoji),
    KEY idx_im_fed_reaction_active (message_id, active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
