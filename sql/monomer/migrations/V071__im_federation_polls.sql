CREATE TABLE IF NOT EXISTS im_federation_poll (
    vote_id BIGINT PRIMARY KEY,
    message_id BIGINT NOT NULL UNIQUE,
    last_result_seq BIGINT NOT NULL DEFAULT 0,
    total_voters INT NOT NULL DEFAULT 0,
    tally JSON NOT NULL
) ENGINE=InnoDB;

ALTER TABLE im_group_vote_option ADD COLUMN federation_option_id VARCHAR(128) NULL;
