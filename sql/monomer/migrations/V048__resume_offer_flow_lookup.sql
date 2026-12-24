ALTER TABLE offer_info
    ADD INDEX idx_offer_info_flow (flow_id),
    ALGORITHM=INPLACE,
    LOCK=NONE;
