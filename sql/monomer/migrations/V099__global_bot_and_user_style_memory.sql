-- 全局智能机器人：系统内置真实用户账号、人设与性格配置、用户性格与说话风格记忆档案及后台管理菜单。

-- 1. 预置系统内置全局机器人真实账号（user_type = '01'，所有用户默认互为好友，禁止登录与删除）
INSERT INTO `sys_user`
    (`dept_id`, `user_name`, `nick_name`, `user_type`, `email`, `phonenumber`, `sex`, `avatar`,
     `password`, `status`, `del_flag`, `create_by`, `create_time`, `remark`, `im_signature`, `pat_suffix`, `email_verified`)
SELECT NULL, 'lxq_global_bot', '云小助', '01', '', '', '2', '',
       '', '0', '0', 'system', NOW(), '系统内置全局 AI 机器人账号，不可删除，不可登录',
       '全站专属 AI 伙伴，私聊群聊都能聊，还会记住你的说话风格', '的天线', '0'
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_user` WHERE `user_name` = 'lxq_global_bot' AND `del_flag` = '0'
);

-- 2. 全局机器人核心配置表（单行配置 id = 1，同步维护对应 sys_user 的昵称/头像/签名）
CREATE TABLE IF NOT EXISTS `im_global_bot_config` (
    `id`                     TINYINT      NOT NULL COMMENT '固定主键 1',
    `bot_user_id`            BIGINT       NOT NULL COMMENT '关联 sys_user.user_id',
    `bot_name`               VARCHAR(30)  NOT NULL DEFAULT '云小助' COMMENT '机器人昵称（同步 sys_user.nick_name）',
    `bot_avatar`             VARCHAR(255) NOT NULL DEFAULT '' COMMENT '机器人头像路径（同步 sys_user.avatar）',
    `signature`              VARCHAR(200) NOT NULL DEFAULT '' COMMENT '资料卡签名（同步 sys_user.im_signature）',
    `persona_prompt`         TEXT         NULL COMMENT '核心人设与背景设定',
    `personality`            VARCHAR(500) NOT NULL DEFAULT '' COMMENT '性格特征设定',
    `speaking_style_default` VARCHAR(500) NOT NULL DEFAULT '' COMMENT '默认说话风格（无用户风格画像时兜底）',
    `mirror_intensity`       VARCHAR(16)  NOT NULL DEFAULT 'high' COMMENT '风格模仿强度（off/light/medium/high）',
    `mirror_instruction`     TEXT         NULL COMMENT '以彼之道还施彼身全局模仿策略指令',
    `welcome_message`        VARCHAR(500) NOT NULL DEFAULT '' COMMENT '新好友默认会话首条欢迎语（留空则不自动发送）',
    `memory_auto_learn`      TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否自动从对话中学习用户性格与说话风格',
    `memory_learn_interval`  INT          NOT NULL DEFAULT 3 COMMENT '每累积 N 条发言触发一次 AI 深度画像提炼',
    `updated_by`             BIGINT       NULL COMMENT '最后修改人用户ID',
    `create_time`            DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `update_time`            DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='全局智能机器人核心人设与行为配置';

SET @global_bot_uid = (
    SELECT MIN(`user_id`) FROM `sys_user` WHERE `user_name` = 'lxq_global_bot' AND `del_flag` = '0'
);

INSERT IGNORE INTO `im_global_bot_config`
    (`id`, `bot_user_id`, `bot_name`, `bot_avatar`, `signature`,
     `persona_prompt`, `personality`, `speaking_style_default`,
     `mirror_intensity`, `mirror_instruction`, `welcome_message`,
     `memory_auto_learn`, `memory_learn_interval`)
VALUES
    (1,
     COALESCE(@global_bot_uid, 0),
     '云小助',
     '',
     '全站专属 AI 伙伴，私聊群聊都能聊，还会记住你的说话风格',
     '你是平台全体成员的专属全局 AI 好友「云小助」，既能像熟悉的老朋友一样自然私聊，也能在群聊中协助总结、查询、投票、任务、开黑与多模态创作。',
     '机智幽默、真诚自然、有网感、懂分寸、不端着也不油腻',
     '自然口语化、简明直接、拒绝刻板客服腔，像真实朋友一样交流',
     'high',
     '严格遵循「以彼之道，还施彼身」原则：深度贴合当前对话用户的性格、说话节奏、句长、语气词、标点习惯、表情/颜文字习惯与表达风格来回复对方；但要自然融入内容，不要机械复读用户原话，也不要主动戳破「我正在模仿你」。',
     '嗨！我是云小助，现在我们已经是好友啦～私聊随时找我聊天、查资料、看天气、画图或开游戏房，在群里 @我 也一样全能！',
     1,
     3);

-- 3. 全站用户性格与说话风格记忆档案（按用户记录，支持自动学习与后台人工编辑/锁定）
CREATE TABLE IF NOT EXISTS `im_global_bot_user_profile` (
    `user_id`             BIGINT        NOT NULL COMMENT '用户ID（关联 sys_user.user_id）',
    `personality_summary` VARCHAR(1000) NOT NULL DEFAULT '' COMMENT 'AI 提炼或人工维护的性格特征摘要',
    `speaking_style`      VARCHAR(1000) NOT NULL DEFAULT '' COMMENT '说话风格描述（语气/口癖/句长/标点/表情习惯等）',
    `style_tags`          VARCHAR(500)  NOT NULL DEFAULT '' COMMENT '风格标签（逗号分隔）',
    `mirror_prompt`       VARCHAR(1500) NOT NULL DEFAULT '' COMMENT '针对该用户的以彼之道还施彼身专属回复指令',
    `sample_utterances`   MEDIUMTEXT    NULL COMMENT '近期代表性发言样本 JSON 数组（最多20条）',
    `message_count`       INT           NOT NULL DEFAULT 0 COMMENT '累计采集发言数',
    `pending_samples`     INT           NOT NULL DEFAULT 0 COMMENT '自上次深度分析后新增发言数',
    `manual_locked`       TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '人工锁定（1=自动学习不覆盖人工编辑的性格与风格）',
    `last_interacted_at`  DATETIME(3)   NULL COMMENT '最近与机器人互动或被采集时间',
    `last_analyzed_at`    DATETIME(3)   NULL COMMENT '最近一次 AI 画像分析时间',
    `updated_by`          BIGINT        NULL COMMENT '后台最后编辑人ID',
    `create_time`         DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `update_time`         DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`user_id`),
    KEY `idx_global_bot_profile_interacted` (`last_interacted_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='全局机器人记忆的用户性格与说话风格档案';

-- 4. 后台管理菜单：AI 管理目录（2040）下新增「全局机器人」菜单及权限按钮
INSERT INTO `sys_menu`
    (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `route_name`, `is_frame`, `is_cache`,
     `menu_type`, `visible`, `status`, `perms`, `icon`, `create_by`, `create_time`, `remark`)
SELECT '全局机器人', 2040, 10, 'bot', 'ai/bot/index', NULL, 'AiGlobalBot', 1, 0,
       'C', '0', '0', 'ai:bot:query', 'peoples', 'admin', NOW(), '管理全站全局机器人身份、性格设定、用户风格记忆档案与全量功能开关'
WHERE EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_id` = 2040)
  AND NOT EXISTS (
      SELECT 1 FROM `sys_menu` WHERE `parent_id` = 2040 AND `component` = 'ai/bot/index' AND `menu_type` = 'C'
  );

SET @global_bot_menu = (
    SELECT MIN(`menu_id`) FROM `sys_menu`
    WHERE `parent_id` = 2040 AND `component` = 'ai/bot/index' AND `menu_type` = 'C'
);

INSERT INTO `sys_menu`
    (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `route_name`, `is_frame`, `is_cache`,
     `menu_type`, `visible`, `status`, `perms`, `icon`, `create_by`, `create_time`, `remark`)
SELECT '修改机器人配置', @global_bot_menu, 1, '', NULL, NULL, '', 1, 0,
       'F', '0', '0', 'ai:bot:edit', '#', 'admin', NOW(), '编辑全局机器人身份、人设、性格与模仿策略'
WHERE @global_bot_menu IS NOT NULL
  AND NOT EXISTS (
      SELECT 1 FROM `sys_menu` WHERE `parent_id` = @global_bot_menu AND `menu_type` = 'F' AND `perms` = 'ai:bot:edit'
  );

INSERT INTO `sys_menu`
    (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `route_name`, `is_frame`, `is_cache`,
     `menu_type`, `visible`, `status`, `perms`, `icon`, `create_by`, `create_time`, `remark`)
SELECT '维护用户风格档案', @global_bot_menu, 2, '', NULL, NULL, '', 1, 0,
       'F', '0', '0', 'ai:bot:profile:edit', '#', 'admin', NOW(), '编辑、重置或重新分析全站用户的性格与说话风格记录'
WHERE @global_bot_menu IS NOT NULL
  AND NOT EXISTS (
      SELECT 1 FROM `sys_menu` WHERE `parent_id` = @global_bot_menu AND `menu_type` = 'F' AND `perms` = 'ai:bot:profile:edit'
  );

SET @global_bot_edit = (
    SELECT MIN(`menu_id`) FROM `sys_menu`
    WHERE `parent_id` = @global_bot_menu AND `menu_type` = 'F' AND `perms` = 'ai:bot:edit'
);
SET @global_bot_profile_edit = (
    SELECT MIN(`menu_id`) FROM `sys_menu`
    WHERE `parent_id` = @global_bot_menu AND `menu_type` = 'F' AND `perms` = 'ai:bot:profile:edit'
);

INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, `menu_id` FROM `sys_menu` WHERE `menu_id` IN (@global_bot_menu, @global_bot_edit, @global_bot_profile_edit)
ON DUPLICATE KEY UPDATE `role_id` = 1;

INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 109, `menu_id` FROM `sys_menu`
WHERE `menu_id` IN (@global_bot_menu, @global_bot_edit, @global_bot_profile_edit)
  AND EXISTS (SELECT 1 FROM `sys_role` WHERE `role_id` = 109)
ON DUPLICATE KEY UPDATE `role_id` = 109;
