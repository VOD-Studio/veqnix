-- 只保存按日汇总，不存用户、密钥、提示词或回复。
CREATE TABLE IF NOT EXISTS ai_model_usage_daily (
    usage_day DATE NOT NULL,
    provider VARCHAR(24) NOT NULL,
    model_code VARCHAR(255) NOT NULL,
    calls BIGINT NOT NULL DEFAULT 0,
    input_tokens BIGINT NOT NULL DEFAULT 0,
    output_tokens BIGINT NOT NULL DEFAULT 0,
    cached_tokens BIGINT NOT NULL DEFAULT 0,
    total_tokens BIGINT NOT NULL DEFAULT 0,
    estimated_cost DECIMAL(26,10) NULL,
    PRIMARY KEY (usage_day, provider, model_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS ai_usage_settings (
    id INT PRIMARY KEY,
    since_time DATETIME NOT NULL,
    low_cny DECIMAL(12,2) NOT NULL DEFAULT 2,
    budget_cny DECIMAL(12,2) NOT NULL DEFAULT 0,
    budget_usd DECIMAL(12,2) NOT NULL DEFAULT 0,
    notified_on DATE NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT IGNORE INTO ai_usage_settings(id, since_time) VALUES(1, NOW());
INSERT INTO ai_model_usage_daily(usage_day, provider, model_code, calls, total_tokens)
SELECT DATE(create_time), 'legacy', '历史未归属', COUNT(*), SUM(token_usage)
FROM ai_message
WHERE role='assistant' AND token_usage>0 AND create_time < (SELECT since_time FROM ai_usage_settings WHERE id=1)
GROUP BY DATE(create_time)
ON DUPLICATE KEY UPDATE total_tokens=VALUES(total_tokens), calls=VALUES(calls);
