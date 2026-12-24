ALTER TABLE flow_node_record
    ADD INDEX idx_flow_node_record_flow (flow_id),
    ALGORITHM=INPLACE,
    LOCK=NONE;
