-- 原图始终保存在 file.path 内，索引只存相对路径，大小写按文件系统区分。
CREATE TABLE IF NOT EXISTS sys_image_resource (
    source_path VARCHAR(768) COLLATE utf8mb4_bin NOT NULL PRIMARY KEY,
    source_version VARCHAR(96),
    compress_version INT NOT NULL DEFAULT 2,
    retry_count INT NOT NULL DEFAULT 0,
    source_absent BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    original_bytes BIGINT NOT NULL DEFAULT 0,
    original_width INT,
    original_height INT,
    s_bytes BIGINT NOT NULL DEFAULT 0,
    m_bytes BIGINT NOT NULL DEFAULT 0,
    l_bytes BIGINT NOT NULL DEFAULT 0,
    last_error VARCHAR(256),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    pending TINYINT NOT NULL DEFAULT 1 COMMENT '0 已处理 1 检查补齐 2 强制重建',
    KEY idx_file_image_pending (pending)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 菜单编号由数据库分配，不覆盖站点自定义编号。只给管理员角色追加授权。
START TRANSACTION;

-- 站点可能已占用默认路径或路由名。重跑时按组件和权限复用原菜单，保留已选路径。
SET @images_path = (SELECT CASE
    WHEN NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=1 AND path='images') THEN 'images'
    WHEN NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=1 AND path='image-resources') THEN 'image-resources'
    ELSE CONCAT('image-resources-', UUID()) END);
SET @images_route = (SELECT CASE WHEN EXISTS (SELECT 1 FROM sys_menu WHERE route_name='SystemImages')
    THEN CONCAT('SystemImages', REPLACE(UUID(), '-', '')) ELSE 'SystemImages' END);

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, query, route_name, is_frame, is_cache,
     menu_type, visible, status, perms, icon, create_by, create_time, remark)
SELECT '图片资源管理', 1, 20, @images_path, 'system/images/index', NULL, @images_route, 1, 0,
       'C', '0', '0', 'system:images:list', 'monitor', 'admin', NOW(), '查看图片索引、存储用量和缩略图进度'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=1
    AND component='system/images/index' AND menu_type='C' AND perms='system:images:list');

SET @images_menu = (SELECT MIN(menu_id) FROM sys_menu WHERE parent_id=1
    AND component='system/images/index' AND menu_type='C' AND perms='system:images:list');

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, query, route_name, is_frame, is_cache,
     menu_type, visible, status, perms, icon, create_by, create_time, remark)
SELECT '管理缩略图', @images_menu, 1, '', NULL, NULL, '', 1, 0,
       'F', '0', '0', 'system:images:manage', '#', 'admin', NOW(), '扫描、重建、重试、暂停或恢复缩略图任务'
WHERE @images_menu IS NOT NULL AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=@images_menu
    AND menu_type='F' AND perms='system:images:manage');

SET @images_manage = (SELECT MIN(menu_id) FROM sys_menu WHERE parent_id=@images_menu
    AND menu_type='F' AND perms='system:images:manage');

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT 1, menu_id FROM sys_menu WHERE menu_id IN (@images_menu, @images_manage)
ON DUPLICATE KEY UPDATE role_id=1;
COMMIT;
