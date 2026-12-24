ALTER TABLE score_record
    ADD INDEX idx_score_record_flow (flow_id),
    ALGORITHM=INPLACE,
    LOCK=NONE;
