ALTER TABLE im_federation_preference ADD COLUMN share_presence BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE im_group_member ADD COLUMN federation_muted_until DATETIME(3) NULL;
