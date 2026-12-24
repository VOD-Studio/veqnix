-- V075: 简历分享链接密码错误尝试计数与阶梯冷却锁定（每输错5次冷却递进5/10/15分钟，分享者可手动解除）
ALTER TABLE resume_share
  ADD COLUMN failed_attempts INT NOT NULL DEFAULT 0 COMMENT '连续输错密码次数' AFTER view_count,
  ADD COLUMN cooldown_level INT NOT NULL DEFAULT 0 COMMENT '阶梯冷却档位（1=5分钟,2=10分钟...）' AFTER failed_attempts,
  ADD COLUMN cooldown_until DATETIME(3) DEFAULT NULL COMMENT '冷却截止时间（为空或早于当前时间表示未锁定）' AFTER cooldown_level;
