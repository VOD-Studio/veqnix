import assert from 'node:assert/strict'
import { mkdir, writeFile } from 'node:fs/promises'
import { join } from 'node:path'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { adminRoutes, installAdminMotionFixtures } from './motion-regression-admin.mjs'
import { portalRoutes, installPortalMotionFixtures } from './motion-regression-portal.mjs'

const output = process.env.LXQ_PORCELAIN_SCREENSHOTS
assert.ok(output, 'Set LXQ_PORCELAIN_SCREENSHOTS to the screenshot output directory')
await mkdir(output, { recursive: true })

const extraPages = [
  ['/download', '.download-page', true],
  ['/chat?conversationId=101', '.chat-window__input'],
  ['/apply/success/1', '.apply-success'],
  ['/flow/1', '.screening-flow'],
  ['/progress', '.progress-query'],
  ['/forgot-password', '.auth-form', true],
  ['/me?tab=security', '#account-security-title'],
  ['/social/callback?error=cancelled', '.social-callback__state', true],
  ['/my-resumes', '.resumes-page'],
  ['/subscribe', '.subscribe'],
  ['/game/gomoku', '.game-hall'],
  ['/game/gomoku/room/43', '.game-room'],
  ['/game/ddz/room/44', '.ddz-room'],
  ['/game/nms/room/45', '.nms-room'],
  ['/game/gomoku/history', '.game-history'],
  ['/game/ddz/history', '.ddz-history'],
  ['/game/nms/history', '.nms-history'],
  ['/resume/share/xxx', '.share-sheet', true],
  ['/hr/login', '.hr-login', true],
  ['/hr', '.workbench'],
  ['/hr/positions', '.position-manage'],
  ['/hr/rules', '.rule-manage'],
  ['/hr/candidates', '.candidates'],
  ['/hr/flow/1', '.flow-result'],
  ['/lock', '.lock-container'],
  ['/401', '.errPage-container', true],
  ['/404', '.wscn-http404-container', true],
].map(([path, ready, guest]) => ({ path, ready, guest }))

const leaf = (name, path, component, title) => ({ name, path, component, meta: { title } })
const branch = (name, path, title, children) => ({
  ...leaf(name, path, path.startsWith('/') ? 'Layout' : 'ParentView', title), children,
})
const directory = (name, path, title, components) => branch(name, path, title, components.map(([view, label, component]) =>
  leaf('PorcelainQA-' + name + '-' + view, view, component ?? (path.replace(/^\//, '') + '/' + view + '/index'), label)))

const adminSections = [
  branch('System', '/system', '系统管理', [
    ...[['dept', '部门管理'], ['post', '岗位管理'], ['dict', '字典管理'], ['config', '参数设置'], ['notice', '通知公告']]
      .map(([name, title]) => leaf('PorcelainQA-System-' + name, name, 'system/' + name + '/index', title)),
    directory('Log', 'log', '日志管理', [['logininfor', '登录日志', 'system/logininfor/index']]),
  ]),
  directory('Monitor', '/monitor', '系统监控', [
    ['online', '在线用户'], ['cache', '缓存监控'], ['cacheList', '缓存列表', 'monitor/cache/list'], ['job', '定时任务'],
  ]),
  directory('Tool', '/tool', '系统工具', [['build', '表单构建'], ['gen', '代码生成']]),
  branch('Forum', '/forum', '门户管理', [
    leaf('PorcelainQA-Forum-Post', 'post', 'forum/post/index', '帖子管理'),
    directory('Ai', 'ai', 'AI助手', [
      ['chat', '智能问答'], ['overview', '用户总览'], ['dashboard', '统计看板'], ['skill', '技能管理'],
      ['sensitive', '敏感词管理'], ['mcp', 'MCP工具'], ['sqllog', 'SQL审计'], ['model', '模型配置'],
    ]),
    directory('Music', 'music', '音乐管理', [['library', '曲库检索'], ['account', '网易云绑定']]),
    directory('Im', 'im', '聊天管理', [['grouplog', '群聊记录'], ['title', '头衔管理']]),
    directory('Game', 'game', '游戏管理', [
      ['record', '对局记录'], ['stats', '战绩排行'], ['nmsrecord', '牛马杀记录'], ['quickmessage', '快捷消息'],
    ]),
    directory('Email', 'email', '邮件管理', [
      ['logs', '发送日志', 'email/logs'], ['recipients', '收件人管理', 'email/recipients'], ['send', '发送邮件', 'email/send'],
    ]),
    directory('Resume', 'resume', '简历管理', [
      ['ips', 'IP 管理', 'resume/admin/ips'], ['positions', '职位管理', 'resume/admin/positions'], ['rules', '规则管理', 'resume/admin/rules'],
    ]),
  ]),
]
function menuRoutes(node, prefix = '/admin') {
  const path = prefix + (node.path.startsWith('/') ? node.path : '/' + node.path)
  return node.children
    ? node.children.flatMap(child => menuRoutes(child, path))
    : [{ path, ready: '.app-main > *', admin: true }]
}
const journeys = [
  ...portalRoutes,
  ...extraPages,
  ...adminRoutes.map(route => ({ ...route, admin: true })),
  ...adminSections.flatMap(node => menuRoutes(node)),
  { path: '/admin/user/profile', ready: '.app-main > *', admin: true },
  { path: '/admin/resume/board', ready: '.resume-board', admin: true },
  { path: '/admin/monitor/job-log/index/1', ready: '.app-main > *', admin: true },
]

const date = '2026-12-01T09:10:00+08:00'
const candidate = {
  id: 1, candidateId: 1, flowId: 1, name: '林清', targetPosition: '交互设计师', email: 'qa@example.test',
  status: 'WAITING_HUMAN', workExperience: '参与门户和管理台的交互规范梳理与可访问性验收。',
  projectExperience: '设计内容检索工作台，覆盖筛选、结果阅读和键盘操作。', updatedAt: date,
}
const flow = {
  flow: { id: 1, status: 'WAITING_HUMAN', createdAt: date },
  candidate, nodes: [], scores: [], questions: [], hasResume: true,
}
const seats = [
  { seatNo: 0, userId: 501, nickName: '动效验收', owner: true },
  { seatNo: 1, userId: 701, nickName: '林清' },
]
const hallRoom = (roomId, playerMode) => ({
  roomId, roomNo: String(roomId), ownerId: 501, status: 'WAITING', mySeat: 0, playerMode, seats,
})

async function prepare(context, baseUrl, guest) {
  await installPortalMotionFixtures(context, { baseUrl, guest, richForumPost: true })
  if (!guest) await installAdminMotionFixtures(context, { extraSections: adminSections })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ contentType: 'text/css', body: '' }))
  await context.route(/\/screen-api\//, route => {
    const path = new URL(route.request().url()).pathname.slice('/screen-api'.length)
    const fixture = {
      '/auth/social/methods': { hasPassword: true, emailVerified: true, email: 'qa@example.test', qqBound: false, qqAvailable: true },
      '/resume/api/flow/1': flow,
      '/resume/api/candidates/flows': { records: [candidate], total: 1 },
      '/resume/api/candidates/mine': [candidate],
      '/resume/api/share/xxx': { resume: candidate, hasAttachment: false },
      '/api/game/rooms/43': { ...hallRoom(43, 2), blackUserId: 501, whiteUserId: 701 },
      '/api/game/ddz/rooms/44': hallRoom(44, 3),
      '/api/game/nms/rooms/45': hallRoom(45, 4),
      '/email/api/recipient/list': [{ id: 1, email: 'qa@example.test', enabled: true }],
    }
    if (path === '/resume/api/flow/1/events') return route.fulfill({ contentType: 'text/event-stream', body: ': ready\n\n' })
    if (!(path in fixture)) return route.fallback()
    const data = fixture[path]
    return route.fulfill({ json: path.startsWith('/resume/') ? data : { code: 200, data } })
  })
}

function installProbes(config) {
  if (config.appearance) localStorage.setItem('lxq-portal-appearance:v1', JSON.stringify(config.appearance))
  window.porcelainCheck = { firstPaint: null, shifts: [] }
  const observer = new MutationObserver(() => {
    const boot = document.querySelector('#lxq-boot')
    if (!boot) return
    const html = document.documentElement
    window.porcelainCheck.firstPaint = {
      theme: html.dataset.portalTheme || 'ink',
      mode: html.dataset.resolvedAppearance,
      appearance: html.dataset.appearance,
      color: getComputedStyle(boot).backgroundColor,
    }
    observer.disconnect()
  })
  observer.observe(document, { childList: true, subtree: true })
  new PerformanceObserver(list => {
    for (const entry of list.getEntries()) if (!entry.hadRecentInput) {
      window.porcelainCheck.shifts.push({ time: entry.startTime, value: entry.value })
    }
  }).observe({ type: 'layout-shift', buffered: true })
}

const representative = new Set(['/', '/login', '/jobs', '/chat', '/assistant', '/forum/91', '/music', '/hr', '/admin/index', '/admin/system/user'])
const largest = { width: 1440, height: 900 }
const profiles = [
  { name: 'porcelain-light', viewport: largest, colorScheme: 'dark', expected: ['porcelain', 'light', 'light'], all: true },
  { name: 'porcelain-light-1024', viewport: { width: 1024, height: 768 }, colorScheme: 'dark', expected: ['porcelain', 'light', 'light'], all: true },
  { name: 'porcelain-light-768', viewport: { width: 768, height: 1024 }, colorScheme: 'dark', expected: ['porcelain', 'light', 'light'], all: true },
  { name: 'porcelain-light-390', viewport: { width: 390, height: 844 }, colorScheme: 'dark', expected: ['porcelain', 'light', 'light'], all: true },
  { name: 'porcelain-light-320', viewport: { width: 320, height: 640 }, colorScheme: 'dark', expected: ['porcelain', 'light', 'light'], all: true },
  { name: 'porcelain-dark', viewport: largest, colorScheme: 'light', expected: ['porcelain', 'dark', 'dark'], all: true },
  { name: 'porcelain-dark-390', viewport: { width: 390, height: 844 }, colorScheme: 'light', expected: ['porcelain', 'dark', 'dark'] },
  { name: 'porcelain-system', viewport: { width: 1024, height: 768 }, colorScheme: 'dark', expected: ['porcelain', 'system', 'dark'] },
  { name: 'ink-light', viewport: largest, colorScheme: 'light', expected: ['ink', 'light', 'light'] },
  { name: 'ink-dark', viewport: largest, colorScheme: 'light', expected: ['ink', 'dark', 'dark'] },
  { name: 'tech', viewport: largest, colorScheme: 'light', expected: ['tech', 'light', 'dark'] },
]

const bootColors = {
  porcelain: { light: 'rgb(247, 247, 250)', dark: 'rgb(13, 13, 17)' },
  ink: { light: 'rgb(247, 243, 232)', dark: 'rgb(27, 24, 20)' },
  tech: { dark: 'rgb(8, 19, 30)' },
}
function measurePage() {
  const html = document.documentElement
  const outlet = document.querySelector('.app-main')
  const width = Math.max(html.scrollWidth, document.body.scrollWidth)
  const viewport = html.clientWidth
  const overflow = Math.max(width - viewport, outlet ? outlet.scrollWidth - outlet.clientWidth : 0)
  const spacing = []
  // Only compare standalone surfaces. Grouped rows and edge-to-edge images share a container.
  const panels = '.home-editorial__rows > a, .home-editorial__jobs .job-card, .resume-card, .job-detail__head, .job-detail__section, .job-detail__apply, .profile-panel, .app-card, .hr-card, .overview-card, .el-card, .monitor-panel, .agent-card'
  const siblings = new Map()
  for (const el of document.querySelectorAll(panels)) {
    const rect = el.getBoundingClientRect()
    if (!rect.width || !rect.height) continue
    const style = getComputedStyle(el)
    const label = el.className || el.parentElement.className
    if (html.dataset.portalTheme === 'porcelain' &&
        el.matches('.home-editorial__rows > a, .home-editorial__jobs .job-card, .resume-card, .job-detail__head, .job-detail__section') &&
        Math.min(parseFloat(style.paddingLeft), parseFloat(style.paddingRight)) < 12) {
      spacing.push([label, 'insufficient inset'])
    }
    if (!parseFloat(style.borderTopLeftRadius) || !parseFloat(style.borderBottomRightRadius)) continue
    const parent = el.parentElement.matches('.el-col') ? el.parentElement.parentElement : el.parentElement
    const group = siblings.get(parent) ?? []
    for (const other of group) {
      const dx = Math.max(rect.left - other.right, other.left - rect.right)
      const dy = Math.max(rect.top - other.bottom, other.top - rect.bottom)
      if (Math.max(dx, dy) < 7.5) spacing.push([label, 'card gap', dx, dy])
    }
    group.push(rect)
    siblings.set(parent, group)
  }
  for (const el of document.querySelectorAll('.candidates__actions, .app-main .el-form--inline, .kb-doc-admin__filters, .cache-panels .el-descriptions, .send-form .image-upload')) {
    if (el.scrollWidth > el.clientWidth + 1) spacing.push([el.className, 'content overflow', el.scrollWidth - el.clientWidth])
  }
  return {
    ...window.porcelainCheck,
    mounted: [html.dataset.portalTheme || 'ink', html.dataset.appearance, html.dataset.resolvedAppearance],
    scroll: [scrollX, scrollY], viewport, overflow, spacing,
    spilling: overflow > 1 ? [...document.querySelectorAll('#app *')]
      .filter(node => !node.closest('.el-table, .el-scrollbar__wrap') && node.getBoundingClientRect().right > viewport + 1)
      .slice(0, 6).map(node => [node.tagName, node.getAttribute('class')]) : [],
  }
}

async function visit(context, server, journey, profile) {
  const page = await context.newPage()
  const errors = []
  const report = { profile: profile.name, path: journey.path, errors }
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') errors.push(message.text()) })
  try {
    const [theme, appearance, mode] = profile.expected
    await page.goto(server.baseUrl + journey.path, { waitUntil: 'commit', timeout: 30_000 })
    const phone = profile.viewport.width < 768
    const ready = phone && journey.path === '/me' ? '.profile-tabs' : journey.ready
    await page.locator(ready).first().waitFor({ timeout: 14_000 })
    await page.locator('#lxq-boot').waitFor({ state: 'detached' })
    report.finalPath = new URL(page.url()).pathname
    assert.equal(report.finalPath, journey.path.split('?')[0])
    await page.evaluate(() => document.fonts.ready)
    report.measurements = await page.evaluate(measurePage)
    const filename = journey.path.slice(1).replace(/[/?=]/g, '-') || 'home'
    await page.screenshot({ path: join(output, profile.name + '--' + filename + '.png'), animations: 'disabled' })
    const { firstPaint, mounted, overflow, scroll, spilling } = report.measurements
    assert.deepEqual(firstPaint, { theme, appearance, mode, color: bootColors[theme][mode] }, 'boot appearance')
    assert.deepEqual(mounted, profile.expected, 'hydrated appearance')
    assert.deepEqual(scroll, [0, 0], 'initial scroll')
    assert.ok(overflow <= 1, 'horizontal overflow ' + overflow + 'px ' + JSON.stringify(spilling))
    assert.deepEqual(report.measurements.spacing, [], 'panel spacing and control bounds')
    if (journey.path === '/' && theme === 'porcelain') {
      if (phone) await page.getByRole('button', { name: '更多服务', exact: true }).press('Enter')
      const open = page.getByRole('button', { name: phone ? '小云悬浮助手' : /打开小云悬浮助手/ })
      const panel = page.getByRole('dialog', { name: '小云悬浮助手' })
      await open.press('Enter')
      await panel.waitFor()
      if (!phone) assert.equal(await open.getAttribute('aria-expanded'), 'true')
      const bounds = await panel.boundingBox()
      assert.ok(bounds.x >= 0 && bounds.x + bounds.width <= profile.viewport.width + 1, 'floating assistant fits viewport')
      await page.screenshot({ path: join(output, profile.name + '--assistant-panel.png'), animations: 'disabled' })
      await panel.getByRole('button', { name: '收起悬浮对话窗' }).press('Enter')
      await panel.waitFor({ state: 'hidden' })
      if (!phone) assert.equal(await open.getAttribute('aria-expanded'), 'false')
      report.floatingAssistant = 'keyboard open and close'
    }
    assert.deepEqual(errors, [], 'console errors')
  } catch (error) {
    report.failure = error.message
  } finally {
    await page.close()
  }
  return report
}

async function runProfile(server, profile) {
  const options = { viewport: profile.viewport, colorScheme: profile.colorScheme, reducedMotion: 'reduce' }
  const context = await server.browser.newContext(options)
  const guestContext = await server.browser.newContext(options)
  try {
    const [theme, appearance] = profile.expected
    const config = { appearance: profile.name.startsWith('porcelain-light') ? null : { theme, appearance } }
    await Promise.all([context, guestContext].map((browserContext, index) => Promise.all([
      prepare(browserContext, server.baseUrl, index === 1),
      browserContext.addInitScript(installProbes, config),
    ])))
    const selected = journeys.filter(journey => profile.all || representative.has(journey.path))
    const pathFilter = process.env.LXQ_PORCELAIN_PATH
    const queue = selected.filter(journey => !pathFilter || journey.path.match(new RegExp(pathFilter)))
    const results = []
    await Promise.all(Array.from({ length: 2 }, async () => {
      while (queue.length) {
        const journey = queue.shift()
        const result = await visit(journey.guest ? guestContext : context, server, journey, profile)
        console.log(result.profile + ' ' + result.path + ' ' + (result.failure ? result.failure.replace(/\n/g, ' ') : 'OK'))
        results.push(result)
      }
    }))
    return results
  } finally {
    await guestContext.close()
    await context.close()
  }
}

const filter = process.env.LXQ_PORCELAIN_PROFILE
const runName = [filter, process.env.LXQ_PORCELAIN_PATH].filter(Boolean)
  .join('-').replace(/[^a-z0-9-]/gi, '') || 'all'
const server = await startBrowserTestServer('porcelain-visual-check')
const results = []
try {
  for (const profile of profiles.filter(profile => !filter || profile.name.match(new RegExp(filter)))) {
    results.push(...await runProfile(server, profile))
    await writeFile(join(output, 'results-' + runName + '.json'), JSON.stringify(results, null, 2))
  }
  assert.ok(results.length, 'The profile and path filters selected no routes')
  const failed = results.filter(result => result.failure)
  console.log('Passed ' + (results.length - failed.length) + ' / ' + results.length)
  process.exitCode = failed.length ? 1 : 0
} finally {
  await server.browser.close()
  await server.server.close()
}
