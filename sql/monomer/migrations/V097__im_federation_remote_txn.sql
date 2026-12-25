-- 其他站点消息的事务 ID，与生成过程中的草稿对应。txn_id 只用于本站消息的确认。
ALTER TABLE im_federation_message
    ADD COLUMN remote_txn_id VARCHAR(128) NULL,
    ADD KEY idx_im_fed_message_remote_txn (group_id, remote_txn_id);
