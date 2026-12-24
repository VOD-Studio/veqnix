ALTER TABLE question
    ADD INDEX idx_question_flow (flow_id),
    ALGORITHM=INPLACE,
    LOCK=NONE;
