-- 站点与外部集成动态配置表（敏感项经服务端 AES-256-GCM 加密后以 v1: 前缀密文存储）。
CREATE TABLE IF NOT EXISTS sys_integration_config (
    config_key   VARCHAR(100) COLLATE utf8mb4_bin NOT NULL PRIMARY KEY COMMENT '配置键',
    group_code   VARCHAR(32)  NOT NULL COMMENT '分组编码: site/mail/weather/group_bot',
    config_value TEXT         NULL COMMENT '配置值（敏感项存 AES-256-GCM 密文 v1:...）',
    is_secret    TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否敏感密文: 0否 1是',
    update_by    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '更新人',
    update_time  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
    KEY idx_integration_group (group_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站点与外部集成动态配置';

-- 菜单编号由数据库动态分配，仅授予超级管理员角色（role_id=1）。
START TRANSACTION;

SET @integration_path = (SELECT CASE
    WHEN NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=1 AND path='integration') THEN 'integration'
    WHEN NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=1 AND path='site-integration') THEN 'site-integration'
    ELSE CONCAT('site-integration-', UUID()) END);
SET @integration_route = (SELECT CASE WHEN EXISTS (SELECT 1 FROM sys_menu WHERE route_name='SystemIntegration')
    THEN CONCAT('SystemIntegration', REPLACE(UUID(), '-', '')) ELSE 'SystemIntegration' END);

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, query, route_name, is_frame, is_cache,
     menu_type, visible, status, perms, icon, create_by, create_time, remark)
SELECT '站点与集成配置', 1, 21, @integration_path, 'system/integration/index', NULL, @integration_route, 1, 0,
       'C', '0', '0', 'system:integration:query', 'system', 'admin', NOW(), '管理站点公开信息、SMTP邮件、和风天气与群机器人外部集成'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=1
    AND component='system/integration/index' AND menu_type='C' AND perms='system:integration:query');

SET @integration_menu = (SELECT MIN(menu_id) FROM sys_menu WHERE parent_id=1
    AND component='system/integration/index' AND menu_type='C' AND perms='system:integration:query');

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, query, route_name, is_frame, is_cache,
     menu_type, visible, status, perms, icon, create_by, create_time, remark)
SELECT '修改集成配置', @integration_menu, 1, '', NULL, NULL, '', 1, 0,
       'F', '0', '0', 'system:integration:edit', '#', 'admin', NOW(), '保存站点信息及加密存储第三方集成凭据'
WHERE @integration_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=@integration_menu
    AND menu_type='F' AND perms='system:integration:edit');

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, query, route_name, is_frame, is_cache,
     menu_type, visible, status, perms, icon, create_by, create_time, remark)
SELECT '集成连通性测试', @integration_menu, 2, '', NULL, NULL, '', 1, 0,
       'F', '0', '0', 'system:integration:test', '#', 'admin', NOW(), '发送测试邮件或验证和风天气配置'
WHERE @integration_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=@integration_menu
    AND menu_type='F' AND perms='system:integration:test');

SET @integration_edit = (SELECT MIN(menu_id) FROM sys_menu WHERE parent_id=@integration_menu
    AND menu_type='F' AND perms='system:integration:edit');
SET @integration_test = (SELECT MIN(menu_id) FROM sys_menu WHERE parent_id=@integration_menu
    AND menu_type='F' AND perms='system:integration:test');

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT 1, menu_id FROM sys_menu WHERE menu_id IN (@integration_menu, @integration_edit, @integration_test)
ON DUPLICATE KEY UPDATE role_id=1;

COMMIT;
