-- 将已有 AI 后台操作加入角色的菜单权限树，现有角色授权保持原样。
INSERT INTO `sys_menu`
    (menu_name, parent_id, order_num, menu_type, perms, create_by, create_time)
SELECT action.menu_name, parent.menu_id, action.order_num, 'F', action.perms, 'admin', NOW()
FROM (
    SELECT 'ai/skill/index' AS component, 1 AS order_num, '新增和修改技能' AS menu_name, 'ai:skill:edit' AS perms
    UNION ALL SELECT 'ai/skill/index', 2, '删除技能', 'ai:skill:remove'
    UNION ALL SELECT 'ai/skill/index', 3, '启停技能', 'ai:skill:status'
    UNION ALL SELECT 'ai/sensitive/index', 1, '新增敏感词', 'ai:sensitive:add'
    UNION ALL SELECT 'ai/sensitive/index', 2, '修改敏感词', 'ai:sensitive:edit'
    UNION ALL SELECT 'ai/sensitive/index', 3, '删除敏感词', 'ai:sensitive:remove'
    UNION ALL SELECT 'ai/mcp/index', 1, '新增工具', 'ai:mcp:add'
    UNION ALL SELECT 'ai/mcp/index', 2, '修改工具', 'ai:mcp:edit'
    UNION ALL SELECT 'ai/mcp/index', 3, '删除工具', 'ai:mcp:remove'
    UNION ALL SELECT 'ai/mcp/index', 4, '启停工具', 'ai:mcp:status'
) AS action
JOIN `sys_menu` AS parent ON parent.component = action.component AND parent.menu_type = 'C'
LEFT JOIN `sys_menu` AS existing
    ON existing.parent_id = parent.menu_id AND existing.menu_type = 'F' AND existing.perms = action.perms
WHERE existing.menu_id IS NULL;
