-- ============================================================
-- V063__im_chat_appearance.sql
-- 适用：monomer-lxq-cloud 单库（MySQL 8.4）。
-- 执行：使用发布迁移入口 deploy/lxq-dt/migrate-db.sh --sql-dir sql/monomer，
-- 或用 bin/dbcli/DbCli.java 执行此文件。
-- 幂等：建表 IF NOT EXISTS，预置头衔 INSERT IGNORE，保留已编辑或删除的编码。
-- 回滚：回退应用后可保留数据；如确认不再需要外观及授予记录，
-- DROP TABLE `monomer-lxq-cloud`.`im_user_appearance`,
--            `monomer-lxq-cloud`.`im_user_title`, `monomer-lxq-cloud`.`im_title`;
-- ============================================================

CREATE TABLE IF NOT EXISTS `monomer-lxq-cloud`.`im_title` (
  `title_code` varchar(32) NOT NULL COMMENT '永久保留的头衔编码',
  `title_name` varchar(20) NOT NULL COMMENT '头衔名称',
  `color_key` varchar(16) NOT NULL DEFAULT 'gold' COMMENT '配色键',
  `icon_key` varchar(24) NOT NULL DEFAULT 'star' COMMENT '图标键',
  `description` varchar(120) NOT NULL DEFAULT '' COMMENT '说明',
  `sort_no` int NOT NULL DEFAULT 0 COMMENT '目录排序',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '0启用 1停用',
  `del_flag` char(1) NOT NULL DEFAULT '0' COMMENT '0存在 2删除',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`title_code`),
  KEY `idx_im_title_query` (`del_flag`,`status`,`sort_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 头衔目录';

CREATE TABLE IF NOT EXISTS `monomer-lxq-cloud`.`im_user_title` (
  `user_id` bigint NOT NULL COMMENT '持有人',
  `title_code` varchar(32) NOT NULL COMMENT '头衔编码',
  `awarded_by` bigint DEFAULT NULL COMMENT '授予人',
  `awarded_at` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '授予时间',
  PRIMARY KEY (`user_id`,`title_code`),
  KEY `idx_im_user_title_code` (`title_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 头衔授予记录';

CREATE TABLE IF NOT EXISTS `monomer-lxq-cloud`.`im_user_appearance` (
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `avatar_frame_id` varchar(32) NOT NULL DEFAULT '' COMMENT '个人头像框，空为默认',
  `bubble_theme_id` varchar(32) NOT NULL DEFAULT '' COMMENT '个人气泡主题，空为默认',
  `title_codes` varchar(255) NOT NULL DEFAULT '[]' COMMENT '按佩戴顺序存储的 JSON 数组',
  `revision` bigint NOT NULL DEFAULT 1 COMMENT '乐观锁版本',
  `create_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `update_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 个人聊天外观';

INSERT IGNORE INTO `monomer-lxq-cloud`.`im_title`
  (`title_code`, `title_name`, `color_key`, `icon_key`, `sort_no`, `status`, `del_flag`)
VALUES
  ('founder', '创始人', 'gold', 'star', 10, 0, '0'),
  ('core', '核心成员', 'violet', 'sparkles', 20, 0, '0'),
  ('contributor', '贡献者', 'cyan', 'edit', 30, 0, '0'),
  ('mentor', '导师', 'green', 'users', 40, 0, '0'),
  ('night-owl', '夜猫子', 'slate', 'moon', 50, 0, '0'),
  ('gamer', '游戏搭子', 'violet', 'gamepad', 60, 0, '0'),
  ('music-lover', '音乐同好', 'rose', 'music', 70, 0, '0'),
  ('helper', '热心助人', 'green', 'heart', 80, 0, '0'),
  ('veteran', '老兵', 'gold', 'shield', 90, 0, '0'),
  ('newcomer', '新人', 'cyan', 'sparkles', 100, 0, '0'),
  ('chat-master', '水群王', 'rose', 'message', 110, 0, '0'),
  ('bug-hunter', '捉虫达人', 'green', 'shield', 120, 0, '0');
