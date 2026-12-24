ALTER TABLE sys_job_log
    ADD INDEX idx_sys_job_log_create_time (create_time),
    ALGORITHM=INPLACE,
    LOCK=NONE;
