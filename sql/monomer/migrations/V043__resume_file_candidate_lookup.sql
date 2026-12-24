ALTER TABLE resume_file
    ADD INDEX idx_resume_file_candidate (candidate_id),
    ALGORITHM=INPLACE,
    LOCK=NONE;
