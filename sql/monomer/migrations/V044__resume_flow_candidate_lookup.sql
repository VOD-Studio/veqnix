ALTER TABLE flow_instance
    ADD INDEX idx_flow_instance_candidate (candidate_id),
    ALGORITHM=INPLACE,
    LOCK=NONE;
