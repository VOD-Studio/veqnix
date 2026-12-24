ALTER TABLE email_send_log
    ADD INDEX idx_email_send_log_recipient (recipient_id),
    ALGORITHM=INPLACE,
    LOCK=NONE;
