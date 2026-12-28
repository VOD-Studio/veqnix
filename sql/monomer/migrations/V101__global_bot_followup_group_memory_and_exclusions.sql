-- 全局机器人增强：回复后自动监听后续消息、群聊长期记忆库、全局排除学习行为配置及群白名单注释扩展。

-- 1. 扩展 im_global_bot_config：回复后延续监听 + 群记忆提炼间隔 + 全局排除学习的用户行为
ALTER TABLE `im_global_bot_config`
    ADD COLUMN `followup_listen_messages`      INT           NOT NULL DEFAULT 3   COMMENT '触发回复后自动监听后续群消息条数（0=关闭，范围 0~20）' AFTER `quiet_hours_end`,
    ADD COLUMN `followup_listen_ttl_seconds`   INT           NOT NULL DEFAULT 180 COMMENT '回复后监听窗口最长有效秒数（默认 180 秒，范围 30~1800）' AFTER `followup_listen_messages`,
    ADD COLUMN `group_memory_learn_interval`   INT           NOT NULL DEFAULT 10  COMMENT '群记忆每累积 N 条有效群消息自动提炼一次（范围 3~100）' AFTER `followup_listen_ttl_seconds`,
    ADD COLUMN `style_learn_exclusions`        TEXT          NULL                 COMMENT '全局排除学习的用户行为编码 JSON 数组（默认 ["short_reply"]）' AFTER `group_memory_learn_interval`,
    ADD COLUMN `style_learn_custom_exclusions` VARCHAR(1000) NOT NULL DEFAULT ''  COMMENT '全局自定义排除学习的用户行为补充说明' AFTER `style_learn_exclusions`;

UPDATE `im_global_bot_config`
   SET `style_learn_exclusions` = '["short_reply"]'
 WHERE `id` = 1
   AND (`style_learn_exclusions` IS NULL OR TRIM(`style_learn_exclusions`) = '');

-- 2. 新增全站群聊长期记忆表（按 group_id 严格隔离：群定位、群规注意事项、关键信息与长期约定）
CREATE TABLE IF NOT EXISTS `im_global_bot_group_memory` (
    `group_id`           BIGINT        NOT NULL COMMENT '群ID（关联 im_group.id）',
    `group_summary`      VARCHAR(1000) NOT NULL DEFAULT '' COMMENT '群定位、背景与日常氛围摘要',
    `group_rules`        VARCHAR(1500) NOT NULL DEFAULT '' COMMENT '群规、禁忌与机器人发言注意事项',
    `key_facts`          VARCHAR(2000) NOT NULL DEFAULT '' COMMENT '群内关键信息、长期约定、黑话/项目背景与重要结论',
    `memory_tags`        VARCHAR(500)  NOT NULL DEFAULT '' COMMENT '群特征标签（英文逗号分隔）',
    `sample_messages`    MEDIUMTEXT    NULL                 COMMENT '近期代表性群聊片段 JSON 数组（最多 30 条）',
    `message_count`      INT           NOT NULL DEFAULT 0   COMMENT '累计采集群消息数',
    `pending_samples`    INT           NOT NULL DEFAULT 0   COMMENT '自上次自动提炼后新增群消息数',
    `manual_locked`      TINYINT(1)    NOT NULL DEFAULT 0   COMMENT '人工锁定（0=允许自动学习，1=锁定防覆盖）',
    `last_interacted_at` DATETIME(3)   NULL                 COMMENT '最近群内采集时间',
    `last_analyzed_at`   DATETIME(3)   NULL                 COMMENT '最近一次 AI 提炼群记忆时间',
    `updated_by`         BIGINT        NULL                 COMMENT '最后编辑人ID',
    `create_time`        DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `update_time`        DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`group_id`),
    KEY `idx_global_bot_group_memory_interacted` (`last_interacted_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='全局机器人群聊长期记忆（群规、注意事项与关键信息）';

-- 3. 扩展群级例外表注释：支持 enabled（白名单启用）/ explicit_only（降频仅直@）/ disabled（禁用）
ALTER TABLE `im_global_bot_group_override`
    MODIFY COLUMN `override_mode` VARCHAR(24) NOT NULL DEFAULT 'disabled'
    COMMENT 'enabled=白名单启用 / explicit_only=降频仅响应直@ / disabled=禁用';
