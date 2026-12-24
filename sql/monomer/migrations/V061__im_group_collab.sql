-- ============================================================
-- V061__im_group_collab.sql
-- （原编号 V058，因远程已发布 V058__im_group_announcement 群公告脚本，顺延为 V061）
-- IM 群协作（2026-12-09）：群成员自定义身份 + 群任务 + 群投票
--   im_group_member 加列     group_nickname 我的群昵称（空串=跟随平台昵称），
--                            avatar_frame 头像挂件编码（空串=无挂件，编码白名单见 AvatarPendant）
--   im_group_task            群任务主表（remind_time 到点由定时器推提醒，remind_sent 防重发）
--   im_group_task_confirm    任务确认表（建任务时按当期在群成员快照预插行，
--                            已确认/未确认名单直接按 confirmed 查询）
--   im_group_vote            群投票主表（mode 1单选 2多选，status 0投票中 1已截止）
--   im_group_vote_option     投票选项（sort_no 展示顺序）
--   im_group_vote_ballot     票据（唯一键 vote_id+option_id+user_id 支持多选各投一票；
--                            改票=整删重插，单选约束在服务层校验）
--   im_group_message         msg_type 扩展 10=任务卡片 11=投票卡片（聊天流内展示）
-- 适用：monomer-lxq-cloud 单库
-- 幂等性：加列前查 information_schema，建表 IF NOT EXISTS，可重复执行
-- 执行方式：cd bin/dbcli && java -cp "<m2>/mysql-connector-j-9.6.0.jar" DbCli.java "@<仓库根>/sql/monomer/migrations/V061__im_group_collab.sql"
-- ============================================================

-- 群成员自定义身份（我的群昵称 + 头像挂件）
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE table_schema='monomer-lxq-cloud' AND table_name='im_group_member' AND column_name='group_nickname');
SET @sql := IF(@col=0,
    'ALTER TABLE `monomer-lxq-cloud`.`im_group_member` ADD COLUMN `group_nickname` varchar(30) COLLATE utf8mb4_bin NOT NULL DEFAULT '''' COMMENT ''我在本群的昵称（空串为未设置，展示回退好友备注或平台昵称）'' AFTER `unread_count`',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE table_schema='monomer-lxq-cloud' AND table_name='im_group_member' AND column_name='avatar_frame');
SET @sql := IF(@col=0,
    'ALTER TABLE `monomer-lxq-cloud`.`im_group_member` ADD COLUMN `avatar_frame` varchar(20) COLLATE utf8mb4_bin NOT NULL DEFAULT '''' COMMENT ''头像挂件编码（空串为无挂件，取值见前端 pendantStyles 白名单）'' AFTER `group_nickname`',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS `monomer-lxq-cloud`.`im_group_task` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '任务ID',
  `group_id` bigint NOT NULL COMMENT '所属群ID',
  `creator_id` bigint NOT NULL COMMENT '创建者用户ID',
  `title` varchar(60) COLLATE utf8mb4_bin NOT NULL COMMENT '任务标题（1~60字符）',
  `description` varchar(500) COLLATE utf8mb4_bin NOT NULL DEFAULT '' COMMENT '任务说明（可空）',
  `remind_time` datetime(3) DEFAULT NULL COMMENT '提醒时间（空为不提醒）',
  `remind_sent` tinyint(1) NOT NULL DEFAULT 0 COMMENT '提醒是否已发送（到点推送后置1防重发）',
  `status` tinyint unsigned NOT NULL DEFAULT 0 COMMENT '任务状态（0进行中 1已完结 2已取消）',
  `del_flag` char(1) COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_im_group_task_group` (`group_id`,`status`),
  KEY `idx_im_group_task_remind` (`remind_sent`,`remind_time`),
  CONSTRAINT `chk_im_group_task_status` CHECK (`status` IN (0,1,2))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 群任务表';

CREATE TABLE IF NOT EXISTS `monomer-lxq-cloud`.`im_group_task_confirm` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '确认记录ID',
  `task_id` bigint NOT NULL COMMENT '任务ID',
  `user_id` bigint NOT NULL COMMENT '成员用户ID',
  `confirmed` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否已确认（0待确认 1已确认）',
  `confirm_time` datetime(3) DEFAULT NULL COMMENT '确认时间',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_im_group_task_confirm` (`task_id`,`user_id`),
  KEY `idx_im_group_task_confirm_user` (`user_id`),
  CONSTRAINT `chk_im_group_task_confirm_state` CHECK (`confirmed` IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 群任务确认表';

CREATE TABLE IF NOT EXISTS `monomer-lxq-cloud`.`im_group_vote` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '投票ID',
  `group_id` bigint NOT NULL COMMENT '所属群ID',
  `creator_id` bigint NOT NULL COMMENT '发起人用户ID',
  `title` varchar(60) COLLATE utf8mb4_bin NOT NULL COMMENT '投票标题（1~60字符）',
  `mode` tinyint unsigned NOT NULL DEFAULT 1 COMMENT '投票模式（1单选 2多选）',
  `status` tinyint unsigned NOT NULL DEFAULT 0 COMMENT '投票状态（0投票中 1已截止）',
  `end_time` datetime(3) DEFAULT NULL COMMENT '截止时间（空为手动截止）',
  `del_flag` char(1) COLLATE utf8mb4_bin NOT NULL DEFAULT '0' COMMENT '删除标志（0存在 2删除）',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_im_group_vote_group` (`group_id`,`status`),
  KEY `idx_im_group_vote_end` (`status`,`end_time`),
  CONSTRAINT `chk_im_group_vote_mode` CHECK (`mode` IN (1,2)),
  CONSTRAINT `chk_im_group_vote_status` CHECK (`status` IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 群投票表';

CREATE TABLE IF NOT EXISTS `monomer-lxq-cloud`.`im_group_vote_option` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '选项ID',
  `vote_id` bigint NOT NULL COMMENT '所属投票ID',
  `content` varchar(60) COLLATE utf8mb4_bin NOT NULL COMMENT '选项内容（1~60字符）',
  `sort_no` tinyint unsigned NOT NULL DEFAULT 0 COMMENT '展示顺序（从0起）',
  PRIMARY KEY (`id`),
  KEY `idx_im_group_vote_option_vote` (`vote_id`,`sort_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 群投票选项表';

CREATE TABLE IF NOT EXISTS `monomer-lxq-cloud`.`im_group_vote_ballot` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '票据ID',
  `vote_id` bigint NOT NULL COMMENT '所属投票ID',
  `option_id` bigint NOT NULL COMMENT '所选选项ID',
  `user_id` bigint NOT NULL COMMENT '投票人用户ID',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '投票时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_im_group_vote_ballot` (`vote_id`,`option_id`,`user_id`),
  KEY `idx_im_group_vote_ballot_user` (`vote_id`,`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 群投票票据表';

-- 群消息类型扩展：10=任务卡片 11=投票卡片（与单聊无关，只改群消息约束）
ALTER TABLE `monomer-lxq-cloud`.`im_group_message`
    DROP CHECK chk_im_group_message_type,
    ADD CONSTRAINT chk_im_group_message_type CHECK (msg_type IN (1,2,3,4,5,6,7,8,9,10,11));

-- 复核：
-- SHOW TABLES FROM `monomer-lxq-cloud` LIKE 'im_group_%';
