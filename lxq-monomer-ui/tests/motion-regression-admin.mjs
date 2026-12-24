const populatedTable = '.app-main .admin-table-state[data-state="ready"] .el-table__body .el-table__row:first-child'

export const adminRoutes = [
  { path: '/admin/index', ready: '.app-main .admin-overview-number[data-value="42"]' },
  { path: '/admin/system/user', ready: populatedTable },
  { path: '/admin/system/role', ready: populatedTable },
  { path: '/admin/system/menu', ready: populatedTable },
  { path: '/admin/system/log/operlog', ready: populatedTable },
  { path: '/admin/monitor/server', ready: '.server-monitor .sample-state[data-state="ready"]' },
  { path: '/admin/forum/ai/knowledge', ready: '.kb-doc-admin .kb-doc-admin__title' },
  { path: '/admin/forum/music/playlist', ready: '.music-playlist-admin .music-playlist-admin__name' },
  { path: '/admin/forum/im/chatlog', ready: '.im-chatlog .user-card' },
]

const leaf = (name, path, component, title) => ({ name, path, component, meta: { title } })
const branch = (name, path, component, title, children) => ({ ...leaf(name, path, component, title), children })

// Keep paths and menu nesting aligned with the seeded backend menu. The app installs these routes itself.
const menu = [
  branch('System', '/system', 'Layout', '系统管理', [
    leaf('User', 'user', 'system/user/index', '用户管理'),
    leaf('Role', 'role', 'system/role/index', '角色管理'),
    leaf('Menu', 'menu', 'system/menu/index', '菜单管理'),
    branch('Log', 'log', 'ParentView', '日志管理', [leaf('Operlog', 'operlog', 'system/operlog/index', '操作日志')]),
  ]),
  branch('Monitor', '/monitor', 'Layout', '系统监控', [
    leaf('ServerMonitor', 'server', 'monitor/server/index', '服务监控'),
  ]),
  branch('Forum', '/forum', 'Layout', '门户管理', [
    branch('Ai', 'ai', 'ParentView', 'AI助手', [leaf('KbDoc', 'knowledge', 'kb/doc/index', '知识库管理')]),
    branch('Music', 'music', 'ParentView', '音乐管理', [leaf('MusicSitePlaylist', 'playlist', 'music/playlist/index', '站点歌单')]),
    branch('Im', 'im', 'ParentView', '聊天管理', [leaf('ImChatlog', 'chatlog', 'im/chatlog/index', '聊天记录')]),
  ]),
]

const date = '2026-12-01 11:30:00'
const user = { userId: 501, userName: 'motion-fixture', nickName: '验收账号', emailVerified: '1' }
const identity = { user, roles: ['admin'], permissions: ['*:*:*'] }
const server = {
  cpu: { cpuNum: 8, used: 19, sys: 13, wait: 4, free: 64, total: 36 },
  mem: { total: 32, used: 12.5, free: 19.5, usage: 39.06 },
  jvm: { total: 1024, used: 376, free: 648, usage: 36.72, version: '21', home: 'C:/Java/jdk-21' },
  sys: { computerName: '验收主机', osName: 'Windows 11', osArch: 'amd64', computerIp: '192.0.2.41', userDir: 'C:/service/cloud-portal' },
  diskInfos: [{ dirName: 'C:/', sysTypeName: 'NTFS', total: '470 GB', used: '120 GB', free: '350 GB', usage: 25.53 }],
}

const listOf = (row) => ({ rows: [row], total: 1 })
const recordsOf = (row) => ({ data: { records: [row], total: 1 } })
const responses = {
  '/system/user/getInfo': identity,
  '/system/menu/getRouters': { data: menu },
  '/system/user/list': listOf({ ...user, status: '0', createTime: date, dept: { deptName: '验收部门' } }),
  '/system/role/list': listOf({ roleId: 54, roleName: '验收角色', roleKey: 'motion_qa', roleSort: 1, status: '0', createTime: date }),
  '/system/menu/list': { data: [{ menuId: 81, parentId: 0, menuName: '验收菜单', menuType: 'M', path: 'system', orderNum: 1, status: '0' }] },
  '/system/operlog/list': listOf({ operId: 31, title: '验收操作', operName: user.userName, operIp: '192.0.2.41', operTime: date, status: 0, businessType: 1, costTime: 15 }),
  '/system/monitor/server': { data: server },
  '/ai/knowledge/admin/documents': listOf({ id: 42, title: '验收文档', fileName: 'motion-fixture.md', status: 'READY', enabled: 1, chunkCount: 3, charCount: 240, createTime: date }),
  '/ai/knowledge/admin/stats': { data: { documentCount: 42, readyCount: 40, failedCount: 2 } },
  '/ai/knowledge/admin/chunk-strategies': { data: { strategies: [{ code: 'PARAGRAPH', label: '段落合并', defaults: { chunkSize: 600, overlap: 100 } }], minSize: 100, maxSize: 1800, maxOverlap: 300 } },
  '/api/music/admin/playlists': recordsOf({ id: 29, provider: 'netease', playlistId: '103', name: '验收歌单', trackCount: 8, enabled: 1, sort: 1 }),
  '/api/music/admin/status': { data: { enabled: true, providers: [], quality: 'standard', enabledPlaylists: 1, boundAccounts: 0, expiredAccounts: 0, credentialKeyConfigured: true } },
  '/api/im/monitor/users': recordsOf({ ...user, conversationCount: 2, messageCount: 8, online: false, lastActiveTime: date }),
  '/api/im/monitor/conversations': { data: { records: [], total: 0 } },
  '/api/im/monitor/messages': { data: { records: [], total: 0 } },
  '/resume/api/admin/ips': { records: [{ ip: '192.0.2.41', submitCount: 1, candidateNames: ['林清'], candidateCount: 1, lastSeenAt: date }], total: 1 },
}

function mergeMenu(original, additions) {
  return additions.reduce((merged, section) => {
    const existing = merged.find(item => item.name === section.name)
    if (!existing) return [...merged, section]
    return merged.map(item => item === existing ? {
      ...item, children: mergeMenu(item.children ?? [], section.children ?? []),
    } : item)
  }, original)
}

export async function installAdminMotionFixtures(context, { extraSections = [] } = {}) {
  const extendedMenu = mergeMenu(menu, extraSections)
  await Promise.all([
    context.addCookies([{ domain: '127.0.0.1', path: '/', name: 'Admin-Token', value: 'motion-admin-fixture' }]),
    context.route((url) => url.pathname.startsWith('/dev-api/'), (route) => {
      const path = new URL(route.request().url()).pathname.slice('/dev-api'.length)
      const payload = path === '/system/menu/getRouters' ? { data: extendedMenu } : responses[path] ?? { data: [], rows: [], total: 0 }
      return route.fulfill({ json: { code: 200, ...payload } })
    }),
  ])
}
