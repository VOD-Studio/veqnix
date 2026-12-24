-- ============================================================
-- V062__release_notes.sql
-- 版本更新公告已读记录：每个用户、每个版本保留一次确认时间。
-- 执行：bash deploy/lxq-dt/migrate-db.sh --sql-dir sql/monomer
-- 幂等：CREATE TABLE IF NOT EXISTS，可重复执行。
-- 回滚旧版应用时保留本表；确认不再需要已读记录后可单独
-- 执行 DROP TABLE `monomer-lxq-cloud`.`sys_release_note_read`。
-- ============================================================

CREATE TABLE IF NOT EXISTS `monomer-lxq-cloud`.`sys_release_note_read` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `version` varchar(32) COLLATE utf8mb4_bin NOT NULL COMMENT '已读版本号（SemVer，无 v 前缀）',
  `read_time` datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '确认已读时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sys_release_note_read_user_version` (`user_id`,`version`),
  KEY `idx_sys_release_note_read_user_time` (`user_id`,`read_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='版本更新公告已读记录';
