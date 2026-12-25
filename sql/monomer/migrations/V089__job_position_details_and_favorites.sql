-- 职位补充公司资料，均可为空，旧职位保持原样。
ALTER TABLE job_position
    ADD COLUMN company VARCHAR(64) DEFAULT NULL COMMENT '公司名称',
    ADD COLUMN company_size VARCHAR(32) DEFAULT NULL COMMENT '公司人数规模，如 100-499 人',
    ADD COLUMN city VARCHAR(32) DEFAULT NULL COMMENT '工作城市',
    ADD COLUMN work_mode VARCHAR(16) DEFAULT NULL COMMENT '办公方式：ONSITE/HYBRID/REMOTE';

CREATE TABLE job_position_favorite (
    user_id BIGINT NOT NULL COMMENT '收藏人，对应 sys_user.user_id',
    position_id BIGINT NOT NULL COMMENT '职位 id',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id, position_id),
    KEY idx_job_position_favorite_position (position_id),
    CONSTRAINT fk_job_position_favorite_position FOREIGN KEY (position_id) REFERENCES job_position (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='职位收藏';
