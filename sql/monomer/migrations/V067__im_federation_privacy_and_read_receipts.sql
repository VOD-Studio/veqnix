CREATE TABLE IF NOT EXISTS im_federation_preference (
    user_id BIGINT PRIMARY KEY,
    allow_federated_dm BOOLEAN NOT NULL DEFAULT FALSE,
    share_read_receipts BOOLEAN NOT NULL DEFAULT FALSE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS im_federation_read_receipt (
    group_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    last_read_seq BIGINT NOT NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (group_id, user_id)
) ENGINE=InnoDB;
