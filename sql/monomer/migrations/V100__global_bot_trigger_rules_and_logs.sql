-- 全局机器人群聊触发规则、关键词分组、群级例外、频控（支持无限制）及实际回复/配置变更日志。

-- 1. 扩展 im_global_bot_config：增加群聊触发策略、防刷屏频控与免打扰配置
ALTER TABLE `im_global_bot_config`
    ADD COLUMN `trigger_mode`             VARCHAR(24) NOT NULL DEFAULT 'ai_proactive' COMMENT '群聊接话模式（explicit/ai_proactive/active）' AFTER `memory_learn_interval`,
    ADD COLUMN `cover_all_groups`         TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '是否默认覆盖全部群聊（新群自动启用）' AFTER `trigger_mode`,
    ADD COLUMN `allow_ai_opinion`         TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '提到AI但无提问时是否允许主动发表观点' AFTER `cover_all_groups`,
    ADD COLUMN `reply_to_bot_enabled`     TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '是否响应引用/回复机器人消息的上下文延续' AFTER `allow_ai_opinion`,
    ADD COLUMN `auto_summary_enabled`     TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '是否允许主动总结群聊（默认关闭，仅被明确请求时总结）' AFTER `reply_to_bot_enabled`,
    ADD COLUMN `reply_style_mode`         VARCHAR(24) NOT NULL DEFAULT 'adaptive' COMMENT '回复详略策略（adaptive/concise/detailed）' AFTER `auto_summary_enabled`,
    ADD COLUMN `group_cooldown_seconds`   INT         NOT NULL DEFAULT 30 COMMENT '单群回复冷却秒数（0 表示无限制）' AFTER `reply_style_mode`,
    ADD COLUMN `group_window_max_replies` INT         NOT NULL DEFAULT 5 COMMENT '单群10分钟最大回复次数（0 表示无限制）' AFTER `group_cooldown_seconds`,
    ADD COLUMN `quiet_hours_enabled`      TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '是否启用免打扰时段（直接@仍可响应）' AFTER `group_window_max_replies`,
    ADD COLUMN `quiet_hours_start`        VARCHAR(5)  NOT NULL DEFAULT '23:00' COMMENT '免打扰开始时间 HH:mm' AFTER `quiet_hours_enabled`,
    ADD COLUMN `quiet_hours_end`          VARCHAR(5)  NOT NULL DEFAULT '07:00' COMMENT '免打扰结束时间 HH:mm' AFTER `quiet_hours_start`;

-- 2. 关键词与语义触发分组表（支持中文、英文、缩写、同义词与分组响应策略）
CREATE TABLE IF NOT EXISTS `im_global_bot_keyword_group` (
    `id`              BIGINT      NOT NULL AUTO_INCREMENT,
    `group_code`      VARCHAR(48) NOT NULL COMMENT '词组唯一编码',
    `group_name`      VARCHAR(60) NOT NULL COMMENT '词组显示名称',
    `response_policy` VARCHAR(24) NOT NULL DEFAULT 'question_or_discuss' COMMENT '策略：opinion/question_or_discuss/high_priority/direct_judge',
    `keywords_json`   TEXT        NOT NULL COMMENT '关键词与中英同义词 JSON 数组',
    `enabled`         TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '是否启用',
    `sort_order`      INT         NOT NULL DEFAULT 10 COMMENT '排序号',
    `updated_by`      BIGINT      NULL COMMENT '最后修改人',
    `create_time`     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `update_time`     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_global_bot_kw_code` (`group_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='全局机器人关键词触发分组';

INSERT IGNORE INTO `im_global_bot_keyword_group`
    (`group_code`, `group_name`, `response_policy`, `keywords_json`, `enabled`, `sort_order`)
VALUES
    ('ai_base', 'AI 基础话题', 'opinion',
     '["AI","人工智能","大模型","LLM","模型","Prompt","提示词","多模态"]', 1, 10),
    ('ai_arch', '应用与架构', 'question_or_discuss',
     '["RAG","知识库","Agent","智能体","Embedding","向量","微调","训练","推理","Token","上下文","API","MCP"]', 1, 20),
    ('ai_risk', '故障与风险', 'high_priority',
     '["幻觉","答错","模型异常","AI安全","AI 安全","权限","部署","故障","报错","泄露"]', 1, 30),
    ('platform_invoke', '平台与调用词', 'direct_judge',
     '["机器人","小爱同学","云小助","Veqnix","帮我分析","请分析","总结一下","解释一下","怎么排查"]', 1, 40);

-- 3. 群级例外配置表（禁用群 / 降频群，不改变默认覆盖全部群的总策略）
CREATE TABLE IF NOT EXISTS `im_global_bot_group_override` (
    `group_id`      BIGINT       NOT NULL COMMENT '群ID（关联 im_group.id）',
    `override_mode` VARCHAR(24)  NOT NULL DEFAULT 'disabled' COMMENT 'disabled=禁用 / explicit_only=降频仅响应直@',
    `remark`        VARCHAR(200) NOT NULL DEFAULT '' COMMENT '备注说明',
    `updated_by`    BIGINT       NULL COMMENT '最后修改人',
    `create_time`   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `update_time`   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`group_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='全局机器人群级例外（禁用或降频）';

-- 4. 实际回复与配置变更日志表（按产品规则：绝不记录未触发的静默消息）
CREATE TABLE IF NOT EXISTS `im_global_bot_reply_log` (
    `id`               BIGINT       NOT NULL AUTO_INCREMENT,
    `log_type`         VARCHAR(16)  NOT NULL DEFAULT 'reply' COMMENT 'reply=实际回复 / config=配置变更',
    `group_id`         BIGINT       NULL COMMENT '群ID（配置变更可为空）',
    `group_name`       VARCHAR(100) NOT NULL DEFAULT '' COMMENT '群名称快照',
    `trigger_type`     VARCHAR(32)  NOT NULL DEFAULT '' COMMENT 'mention/reply_to_bot/ai_proactive/risk_alert/config_update',
    `matched_keywords` VARCHAR(300) NOT NULL DEFAULT '' COMMENT '命中关键词或词组',
    `trigger_excerpt`  VARCHAR(400) NOT NULL DEFAULT '' COMMENT '触发消息摘要或变更说明',
    `reply_excerpt`    VARCHAR(600) NOT NULL DEFAULT '' COMMENT '实际回复内容摘要',
    `operator_id`      BIGINT       NULL COMMENT '触发用户ID或操作管理员ID',
    `operator_name`    VARCHAR(60)  NOT NULL DEFAULT '' COMMENT '触发用户或管理员名称',
    `feedback`         VARCHAR(16)  NOT NULL DEFAULT '' COMMENT '反馈：helpful/unwanted/空',
    `create_time`      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    KEY `idx_global_bot_log_type_time` (`log_type`, `create_time`),
    KEY `idx_global_bot_log_group_time` (`group_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='全局机器人实际回复与管理员配置变更日志';
