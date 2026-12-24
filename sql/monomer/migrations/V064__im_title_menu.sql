-- 适用：monomer-lxq-cloud 单库。通过 deploy/lxq-dt/migrate-db.sh 执行。
-- 先清理再写入。重跑会将五项菜单的角色授权恢复为初始状态（仅超级管理员可见）。
-- 回滚：从 sys_role_menu、sys_menu 依次删除 menu_id 为 2150 至 2154 的记录。

START TRANSACTION;

DELETE FROM `monomer-lxq-cloud`.`sys_role_menu` WHERE menu_id IN (2150, 2151, 2152, 2153, 2154);
DELETE FROM `monomer-lxq-cloud`.`sys_menu` WHERE menu_id IN (2150, 2151, 2152, 2153, 2154);

INSERT INTO `monomer-lxq-cloud`.`sys_menu`
    (menu_id, menu_name, parent_id, order_num, path, component, query, route_name, is_frame, is_cache,
     menu_type, visible, status, perms, icon, create_by, create_time, remark)
VALUES
    (2150, '头衔管理', 2114, 3, 'title', 'im/title/index', NULL, '', 1, 0, 'C', '0', '0', 'im:title:list', 'star', 'admin', NOW(), '管理聊天头衔及授予记录'),
    (2151, '新增头衔', 2150, 1, '', NULL, NULL, '', 1, 0, 'F', '0', '0', 'im:title:add', '#', 'admin', NOW(), ''),
    (2152, '修改头衔', 2150, 2, '', NULL, NULL, '', 1, 0, 'F', '0', '0', 'im:title:edit', '#', 'admin', NOW(), ''),
    (2153, '删除头衔', 2150, 3, '', NULL, NULL, '', 1, 0, 'F', '0', '0', 'im:title:remove', '#', 'admin', NOW(), ''),
    (2154, '授予/撤销', 2150, 4, '', NULL, NULL, '', 1, 0, 'F', '0', '0', 'im:title:grant', '#', 'admin', NOW(), '');

COMMIT;
