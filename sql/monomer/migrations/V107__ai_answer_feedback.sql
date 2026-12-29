-- One editable response per answer. Do not duplicate conversation text or attachments.
CREATE TABLE IF NOT EXISTS ai_answer_feedback (
  message_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  reason VARCHAR(32) NOT NULL,
  detail VARCHAR(500) NOT NULL DEFAULT '',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (message_id,user_id),
  KEY idx_answer_feedback_time (updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
