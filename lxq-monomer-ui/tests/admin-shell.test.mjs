import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const menu = [{
  name: 'System', path: '/system', component: 'Layout', meta: { title: '系统管理', icon: 'system' }, children: [
    { name: 'User', path: 'user', component: 'system/user/index', meta: { title: '用户管理', icon: 'user' } },
    { name: 'Config', path: 'config', component: 'system/config/index', meta: { title: '刷新配置', icon: 'edit' } },
    { name: 'HiddenAudit', path: 'audit-internal', component: 'system/config/index', hidden: true, meta: { title: '内部巡检' } },
    { name: 'Log', path: 'log', component: 'ParentView', meta: { title: '运维审计', icon: 'log' }, children: [
      { name: 'Operlog', path: 'operlog', component: 'system/operlog/index', meta: { title: '操作日志', icon: 'log' } },
    ] },
  ],
}, {
  name: 'Forum', path: '/forum', component: 'Layout', meta: { title: '门户管理', icon: 'documentation' }, children: [
    { name: 'Ai', path: 'ai', component: 'ParentView', meta: { title: '智能助手', icon: 'documentation' }, children: [
      { name: 'Knowledge', path: 'knowledge', component: 'kb/doc/index', meta: { title: '知识库', icon: 'documentation' } },
    ] },
  ],
}]

const user = { userId: 501, userName: 'shell-qa', nickName: '后台壳测试账号', emailVerified: '1' }
const privileged = { user, roles: ['admin'], permissions: ['*:*:*'] }
const restricted = { user, roles: ['common'], permissions: ['system:user:list'] }
const restrictedMenu = [{ ...menu[0], children: [menu[0].children[0], menu[0].children[2]] }]
const rows = Array.from({ length: 24 }, (_, index) => ({
  userId: index + 1, userName: `staff-${index + 1}`, nickName: `测试成员 ${index + 1}`, status: '0',
  phonenumber: '13800001111', dept: { deptName: '验收部门' }, createTime: '2026-12-01 11:30:00',
}))
const logs = rows.map(({ userId, userName }) => ({
  operId: userId, title: `测试操作 ${userId}`, operName: userName, status: 0, businessType: 1,
  operIp: '192.0.2.1', operTime: '2026-12-01 11:30:00', costTime: 14,
}))
const documents = rows.map(({ userId }) => ({
  id: userId, title: `测试文档 ${userId}`, fileName: `fixture-${userId}.md`, chunkCount: 3,
  charCount: 240, status: 'READY', enabled: 1, fileSize: 400, createTime: '2026-12-01 11:30:00',
}))
const now = new Date()
const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(now)
const notices = [{ noticeId: 41, noticeTitle: '验收公告', noticeType: '2', isRead: false, createTime: today }]

let run
before(async () => { run = await startBrowserTestServer('admin-shell') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function probe({ theme, appearance, history, tagsView }) {
  const marker = 'admin-shell-test-ready'
  if (!sessionStorage.getItem(marker)) {
    localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme, appearance }))
    localStorage.setItem('admin-command-history', JSON.stringify(history))
    if (tagsView) localStorage.setItem('layout-setting', JSON.stringify({ tagsView }))
    sessionStorage.setItem(marker, '1')
  }
  window.adminTestTransitions = []
  const start = document.startViewTransition?.bind(document)
  if (start) {
    document.startViewTransition = (options) => {
      window.adminTestTransitions.push(options.types ?? [])
      return start(options)
    }
  }
}

async function fixture(t, { width = 1440, height = 900, theme = 'ink', appearance = 'light', reduced = false,
  limited = false, history = [], path = '/admin/index', tagsView = false, menuRows = limited ? restrictedMenu : menu,
  fixedTime,
} = {}) {
  const page = await run.browser.newPage({ viewport: { width, height }, hasTouch: width < 500,
    reducedMotion: reduced ? 'reduce' : 'no-preference', colorScheme: 'light' })
  t.after(() => page.close())
  if (fixedTime) await page.clock.setFixedTime(fixedTime)
  await page.addInitScript(probe, { theme, appearance, history, tagsView })
  await page.context().addCookies([{ url: run.baseUrl, name: 'Admin-Token', value: 'admin-shell-fixture' }])
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/**', (socket) => socket.close())
  const identity = limited ? restricted : privileged
  const requests = []
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const { pathname } = new URL(route.request().url())
    requests.push(pathname)
    const common = { code: 200 }
    const replies = {
      '/dev-api/system/user/getInfo': identity,
      '/screen-api/system/user/getInfo': { data: identity },
      '/dev-api/system/menu/getRouters': { data: menuRows },
      '/dev-api/system/user/list': { rows, total: rows.length },
      '/dev-api/system/dict/data/type/sys_normal_disable': {
        data: [{ dictLabel: '正常', dictValue: '0' }, { dictLabel: '停用', dictValue: '1' }],
      },
      '/dev-api/system/operlog/list': { rows: logs, total: logs.length },
      '/dev-api/ai/knowledge/admin/documents': { rows: documents, total: documents.length },
      '/dev-api/ai/knowledge/admin/stats': { data: {} },
      '/dev-api/ai/knowledge/admin/chunk-strategies': { data: { strategies: [] } },
      '/dev-api/system/notice/listTop': { data: notices, unreadCount: 1 },
      '/dev-api/system/notice/41': { data: { ...notices[0], noticeContent: '<p>公告正文</p>' } },
    }
    if (pathname.endsWith('/positions/enabled')) return route.fulfill({ json: [] })
    return route.fulfill({ json: { ...common, ...(replies[pathname] || { data: [], rows: [], total: 0 }) } })
  })
  await page.goto(`${run.baseUrl}${path}`, { waitUntil: 'commit' })
  await page.locator('.admin-editorial .navbar').waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  return { page, requests }
}

async function focusIs(locator) {
  await locator.evaluate((element) => new Promise((resolve, reject) => {
    const deadline = performance.now() + 3000
    function sample() {
      if (element === document.activeElement) resolve()
      else if (performance.now() > deadline) reject(new Error(`Missing focus return to ${element.outerHTML.slice(0, 180)}`))
      else requestAnimationFrame(sample)
    }
    sample()
  }))
}

async function waitForHighlightTop(group, item, pseudo = '::after') {
  const expected = (await item.boundingBox()).y
  await group.evaluate((element, { expected, pseudo }) => new Promise((resolve, reject) => {
    const deadline = performance.now() + 2000
    function sample() {
      const style = getComputedStyle(element, pseudo)
      const position = new DOMMatrixReadOnly(style.transform).m42
      const top = element.getBoundingClientRect().top + element.clientTop - element.scrollTop + position
      if (Math.abs(top - expected) < 1 && Number(style.opacity) > .95) resolve()
      else if (performance.now() > deadline) reject(new Error(`Highlight at ${top} instead of ${expected}`))
      else requestAnimationFrame(sample)
    }
    sample()
  }), { expected, pseudo })
}

function sampleSlide(group, pseudo, timeout = 1000, axis = 'y') {
  return group.evaluate((element, { pseudo, timeout, axis }) => new Promise((resolve, reject) => {
    const deadline = performance.now() + timeout
    function sample() {
      const transition = element.getAnimations({ subtree: true }).find((animation) =>
        animation.transitionProperty === 'transform' && animation.effect.target === element &&
        animation.effect.pseudoElement === pseudo)
      if (transition) {
        transition.pause()
        transition.currentTime = transition.effect.getTiming().duration / 3
        const position = new DOMMatrixReadOnly(getComputedStyle(element, pseudo).transform)
        const bounds = element.getBoundingClientRect()
        transition.finish()
        resolve(axis === 'x'
          ? position.m41
          : bounds.top + element.clientTop - element.scrollTop + position.m42)
      } else if (performance.now() > deadline) reject(new Error('Missing highlight transform transition'))
      else requestAnimationFrame(sample)
    }
    sample()
  }), { pseudo, timeout, axis })
}

async function assertVerticalSlide(group, from, to) {
  await from.hover()
  await waitForHighlightTop(group, from)
  const fromTop = (await from.boundingBox()).y
  const toTop = (await to.boundingBox()).y
  await to.hover()
  const halfway = await sampleSlide(group, '::after')
  assert.ok(halfway > Math.min(fromTop, toTop) && halfway < Math.max(fromTop, toTop))
  await waitForHighlightTop(group, to)
}

async function noHorizontalOverflow(page, condition) {
  const measurements = await page.evaluate(() => {
    const viewport = document.documentElement.clientWidth
    const main = document.querySelector('.main-container')
    const route = document.querySelector('.app-main')
    const tags = document.querySelector('#tags-view-container')
    const externalOverflow = document.documentElement.scrollWidth > viewport + 1
      ? [...document.querySelectorAll('.el-popper, .el-overlay, .el-drawer, .el-message, .main-container')]
        .map((node) => [node.getAttribute('class'), Math.round(node.getBoundingClientRect().right)])
        .filter(([, right]) => right > viewport + 1)
      : []
    const offscreen = route.scrollWidth > route.clientWidth + 1
      ? [...route.querySelectorAll('*')].filter((node) =>
        !node.closest('.el-table') && node.getBoundingClientRect().right > viewport + 1,
      ).slice(0, 8).map((node) => [node.tagName.toLowerCase(), node.getAttribute('class'), Math.round(node.getBoundingClientRect().right)])
      : []
    return {
      viewport, documentWidth: document.documentElement.scrollWidth,
      mainRight: main.getBoundingClientRect().right, routeWidth: route.clientWidth,
      routeScrollWidth: route.scrollWidth, tagsRight: tags?.getBoundingClientRect().right ?? 0, offscreen, externalOverflow,
    }
  })
  const detail = `${condition}: ${JSON.stringify(measurements)}`
  assert.ok(measurements.documentWidth <= measurements.viewport + 1, detail)
  assert.ok(measurements.mainRight <= measurements.viewport + 1, detail)
  assert.ok(measurements.tagsRight <= measurements.viewport + 1, detail)
  assert.ok(measurements.routeScrollWidth <= measurements.routeWidth + 1, detail)
}

async function openSettings(page) {
  const account = page.getByRole('button', { name: '账号菜单', exact: true })
  await account.click()
  await page.getByRole('menuitem', { name: '布局设置', exact: true }).click()
  const settings = page.getByRole('dialog', { name: '布局设置', exact: true })
  await settings.waitFor()
  return { account, settings }
}

async function closeSettings(page, settings, account) {
  await page.keyboard.press('Escape')
  await settings.waitFor({ state: 'hidden' })
  await focusIs(account)
}

test('the sticky user toolbar toggles the same filters on immediately repeated keyboard activation', async (t) => {
  const { page } = await fixture(t, { path: '/admin/system/user' })
  const toggle = page.getByRole('button', { name: /^(隐藏|显示)搜索$/ })
  const input = page.getByPlaceholder('请输入用户名称')
  await input.fill('测试成员')
  await toggle.focus()
  await page.keyboard.press('Enter')
  assert.equal(await toggle.getAttribute('aria-expanded'), 'false')
  await page.keyboard.press('Enter')
  assert.equal(await toggle.getAttribute('aria-expanded'), 'true')
  assert.equal(await input.inputValue(), '测试成员')
  assert.equal(await input.isVisible(), true)
  await focusIs(toggle)
})

test('the default workspace previews sections in place and optional tabs work across all three layouts', async (t) => {
  const { page } = await fixture(t, { tagsView: true })
  const rail = page.getByRole('navigation', { name: '后台分区' })
  const system = rail.getByRole('button', { name: '系统管理', exact: true })
  const forum = rail.getByRole('button', { name: '门户管理', exact: true })
  const systemDirectory = page.getByRole('navigation', { name: '系统管理栏目' })
  const forumDirectory = page.getByRole('navigation', { name: '门户管理栏目' })
  const overview = page.locator('#admin-overview-heading').getByRole('heading', { name: '概览', exact: true })
  const sidebar = page.locator('.sidebar-container')
  const sideMenu = sidebar.locator('.el-menu').first()
  const tags = page.locator('#tags-view-container')
  await overview.waitFor()
  const original = page.url()
  await forum.click()
  await forumDirectory.getByRole('link', { name: '知识库', exact: true }).waitFor()
  assert.equal(page.url(), original)
  assert.equal(await overview.isVisible(), true)
  assert.equal(await forum.getAttribute('aria-expanded'), 'true')
  await system.click()
  const users = systemDirectory.getByRole('link', { name: '用户管理', exact: true })
  await users.click()
  await page.waitForURL('**/admin/system/user')
  await focusIs(page.locator('.app-main').getByRole('heading', { name: '用户管理', exact: true }))
  assert.equal(await users.getAttribute('aria-current'), 'page')
  assert.equal(await systemDirectory.getByText('内部巡检', { exact: true }).count(), 0)
  await tags.getByRole('link', { name: '用户管理', exact: true }).waitFor()
  await noHorizontalOverflow(page, '1440, workspace, users')

  const mixed = await openSettings(page)
  await mixed.settings.getByRole('button', { name: '混合菜单', exact: true }).click()
  assert.equal(await mixed.settings.getByRole('button', { name: '混合菜单', exact: true }).getAttribute('aria-pressed'), 'true')
  await closeSettings(page, mixed.settings, mixed.account)
  const topNav = page.locator('#topmenu-container')
  await topNav.getByRole('menuitem', { name: '系统管理', exact: true }).click()
  await sideMenu.getByRole('menuitem', { name: '刷新配置', exact: true }).click()
  await page.waitForURL('**/admin/system/config')
  const userTag = tags.getByRole('link', { name: '用户管理', exact: true })
  const configTag = tags.getByRole('link', { name: '刷新配置', exact: true })
  await configTag.waitFor()

  const top = await openSettings(page)
  await top.settings.getByRole('button', { name: '顶部菜单', exact: true }).click()
  await closeSettings(page, top.settings, top.account)
  await sidebar.waitFor({ state: 'detached' })
  await page.locator('#topbar-container').getByText('系统管理', { exact: true }).hover()
  const menuPopup = page.locator('.el-menu--popup').filter({ has: page.getByRole('menuitem', { name: '用户管理', exact: true }) })
  const topUsers = menuPopup.getByRole('menuitem', { name: '用户管理', exact: true })
  const topConfig = menuPopup.getByRole('menuitem', { name: '刷新配置', exact: true })
  await assertVerticalSlide(menuPopup, topConfig, topUsers)
  await topUsers.click()
  await page.waitForURL('**/admin/system/user')
  await page.locator('.app-main').getByRole('heading', { name: '用户管理', exact: true }).hover()
  await topUsers.waitFor({ state: 'hidden' })
  await configTag.click()
  await page.waitForURL('**/admin/system/config')
  await configTag.locator('.tags-close-btn').click()
  await configTag.waitFor({ state: 'detached' })
  await userTag.waitFor()
  await tags.getByRole('link', { name: '概览', exact: true }).waitFor()

  const left = await openSettings(page)
  await left.settings.getByRole('button', { name: '左侧菜单', exact: true }).click()
  await closeSettings(page, left.settings, left.account)
  await rail.waitFor()
  await page.locator('#topbar-container').waitFor({ state: 'detached' })
  await noHorizontalOverflow(page, '1440, workspace after mode switch')
})

test('workspace highlights slide between rail and directory items while keeping route and keyboard cues', async (t) => {
  const { page } = await fixture(t, { path: '/admin/system/user' })
  const rail = page.getByRole('navigation', { name: '后台分区' })
  const system = rail.getByRole('button', { name: '系统管理', exact: true })
  const forum = rail.getByRole('button', { name: '门户管理', exact: true })
  const directory = page.getByRole('navigation', { name: '系统管理栏目' })
  const users = directory.getByRole('link', { name: '用户管理', exact: true })
  const config = directory.getByRole('link', { name: '刷新配置', exact: true })
  const operations = directory.getByRole('link', { name: '操作日志', exact: true })
  const route = page.url()

  await assertVerticalSlide(rail.locator('.workspace-rail__links'), system, forum)
  assert.equal(await system.evaluate((node) => node.classList.contains('is-current')), true)
  assert.equal(await forum.getAttribute('aria-expanded'), 'false')
  await assertVerticalSlide(directory, config, operations)
  assert.equal(await users.getAttribute('aria-current'), 'page')
  assert.equal(page.url(), route)

  await operations.press('Shift+Tab')
  await focusIs(config)
  await waitForHighlightTop(directory, config)
  assert.equal(await config.evaluate((node) => getComputedStyle(node).outlineStyle), 'solid')

  const table = page.locator('.app-main .admin-sliding-table').first()
  const rows = table.locator('tbody tr.el-table__row')
  await assertVerticalSlide(table, rows.nth(0), rows.nth(1))
})

test('the selected workspace background slides after opening another route and persists away from the mouse', async (t) => {
  const { page } = await fixture(t, { path: '/admin/system/user', tagsView: true })
  const directory = page.getByRole('navigation', { name: '系统管理栏目' })
  const users = directory.getByRole('link', { name: '用户管理', exact: true })
  const config = directory.getByRole('link', { name: '刷新配置', exact: true })
  await waitForHighlightTop(directory, users, '::before')
  const fromTop = (await users.boundingBox()).y
  const toTop = (await config.boundingBox()).y
  const [halfway] = await Promise.all([
    sampleSlide(directory, '::before', 4500),
    config.click().then(() => page.mouse.move(880, 65)),
  ])
  assert.ok(halfway > fromTop && halfway < toTop)
  await page.waitForURL('**/admin/system/config')
  assert.equal(await config.getAttribute('aria-current'), 'page')
  assert.equal(await users.getAttribute('aria-current'), null)
  await waitForHighlightTop(directory, config, '::before')
})

test('tag appearance radio segments slide their selected background when the choice changes', async (t) => {
  const { page } = await fixture(t, { tagsView: true })
  const { settings } = await openSettings(page)
  const group = settings.getByRole('radiogroup').filter({ has: page.getByRole('radio', { name: '卡片', exact: true }) })
  const card = group.locator('.el-radio-button').filter({ hasText: '卡片' })
  const chrome = group.locator('.el-radio-button').filter({ hasText: '谷歌' })
  await group.locator('xpath=self::*[@data-sliding-selected-visible]').waitFor()
  assert.equal(await card.getByRole('radio').isChecked(), true)
  const from = await card.evaluate(node => node.offsetLeft)
  const to = await chrome.evaluate(node => node.offsetLeft)
  const [halfway] = await Promise.all([sampleSlide(group, '::before', 1500, 'x'), chrome.click()])
  assert.ok(halfway > from && halfway < to, `${halfway} should be between ${from} and ${to}`)
  assert.equal(await chrome.getByRole('radio').isChecked(), true)
  assert.equal(await card.getByRole('radio').isChecked(), false)
})

test('select popups slide across hovered options and follow keyboard movement under a stationary mouse', async (t) => {
  const { page } = await fixture(t, { path: '/admin/system/user' })
  const field = page.locator('.app-main .el-form-item').filter({ hasText: /^状态/ })
  const select = field.getByRole('combobox')
  await select.press('ArrowDown')
  const list = page.locator('.el-select-dropdown__list').filter({ has: page.getByRole('option', { name: '正常', exact: true }) })
  const normal = list.getByRole('option', { name: '正常', exact: true })
  const disabledStatus = list.getByRole('option', { name: '停用', exact: true })

  await assertVerticalSlide(list, disabledStatus, normal)
  await select.press('ArrowDown')
  await waitForHighlightTop(list, disabledStatus)
  await select.press('Enter')
  await field.getByText('停用', { exact: true }).waitFor()

  await select.press('ArrowDown')
  assert.equal(await disabledStatus.getAttribute('aria-selected'), 'true')
})

test('standalone sections sharing a backend wrapper path keep separate directories', async (t) => {
  const menuRows = ['甲', '乙'].map((title, index) => ({
    name: `StandaloneLayout${index}`, path: '/', component: 'Layout', meta: null, children: [{
      name: `StandalonePage${index}`, path: `standalone-${index}`, component: 'system/user/index',
      meta: { title: `一级页面${title}`, icon: 'user' },
    }],
  }))
  const { page } = await fixture(t, { menuRows })
  const rail = page.getByRole('navigation', { name: '后台分区' })
  for (const [index, name] of ['一级页面甲', '一级页面乙'].entries()) {
    const group = rail.getByRole('button', { name, exact: true })
    await group.click()
    const link = page.getByRole('navigation', { name: `${name}栏目` }).getByRole('link', { name, exact: true })
    await link.waitFor()
    assert.equal(await link.getAttribute('href'), `/admin/standalone-${index}`)
    assert.equal(await group.getAttribute('aria-expanded'), 'true')
    assert.equal(new URL(page.url()).pathname, '/admin/index')
  }
})

for (const { theme, reduced } of [
  { theme: 'porcelain' },
  { theme: 'ink' },
  { theme: 'tech' },
  { theme: 'tech', reduced: true },
]) {
  test(`${theme}${reduced ? ' reduced-motion' : ''} supports hover previews, pinned panels and keyboard navigation in the collapsed rail`, async (t) => {
    const { page } = await fixture(t, { theme, reduced, path: '/admin/system/user' })
    const rail = page.getByRole('navigation', { name: '后台分区' })
    const group = rail.getByRole('button', { name: '系统管理', exact: true })
    const directory = page.getByRole('navigation', { name: '系统管理栏目' })
    const users = directory.getByRole('link', { name: '用户管理', exact: true })
    const config = directory.getByRole('link', { name: '刷新配置', exact: true })
    const outside = page.locator('.navbar')
    const outsidePosition = { position: { x: 500, y: 32 } }
    const collapse = page.getByRole('button', { name: '收起侧边导航', exact: true })
    await collapse.press('Enter')
    const expand = page.getByRole('button', { name: '展开侧边导航', exact: true })
    await focusIs(expand)
    await directory.waitFor({ state: 'hidden' })
    await page.clock.install()
    const locationBeforePreview = page.url()
    await group.hover()
    await users.waitFor()
    if (reduced) {
      assert.deepEqual(await rail.locator('.workspace-rail__links').evaluate((node) =>
        ['::before', '::after'].map(pseudo => getComputedStyle(node, pseudo).transitionProperty)), ['none', 'none'])
    }
    assert.equal(await users.getAttribute('aria-current'), 'page')
    assert.equal(page.url(), locationBeforePreview)
    await config.hover()
    await outside.hover(outsidePosition)
    await directory.waitFor({ state: 'hidden' })

    await group.click()
    await outside.hover(outsidePosition)
    await page.clock.runFor(220)
    await directory.waitFor()
    assert.equal(await group.getAttribute('aria-expanded'), 'true')
    await outside.click(outsidePosition)
    await directory.waitFor({ state: 'hidden' })
    assert.equal(await group.getAttribute('aria-expanded'), 'false')

    await group.press('Enter')
    await focusIs(users)
    await page.keyboard.press('Tab')
    await focusIs(config)
    await page.keyboard.press('Escape')
    await directory.waitFor({ state: 'hidden' })
    await focusIs(group)

    await group.press('Enter')
    await focusIs(users)
    await page.keyboard.press('Tab')
    await page.keyboard.press('Enter')
    await page.waitForURL('**/admin/system/config')
    await directory.waitFor({ state: 'hidden' })
    await expand.waitFor()
    const home = rail.getByRole('link', { name: '概览', exact: true })
    assert.equal(await home.getAttribute('href'), '/admin/index')
    await home.press('Enter')
    await page.waitForURL('**/admin/index')
    await focusIs(page.locator('.navbar').getByRole('heading', { name: '概览', exact: true }))
  })
}

test('cloud user management keeps batch selection, permission checks and a mobile directory', async (t) => {
  const start = { width: 390, height: 844, theme: 'cloud', path: '/admin/system/user', reduced: true }
  const { page } = await fixture(t, start)
  const cards = page.locator('.cloud-user')
  await cards.nth(1).waitFor()
  assert.equal(await cards.count(), rows.length)
  assert.equal(await cards.first().getByRole('button', { name: '修改' }).count(), 0)
  assert.equal(await cards.nth(1).getByRole('button', { name: '修改' }).count(), 1)
  await cards.nth(1).getByRole('checkbox').check()
  await page.locator('.admin-table-state__batch').getByText('已选 1 项').waitFor()
  await page.locator('.cloud-users__heading').getByRole('checkbox').check()
  await page.locator('.admin-table-state__batch').getByText(`已选 ${rows.length} 项`).waitFor()
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), start.width)
  await page.locator('.workspace-rail').getByRole('button', { name: '系统管理' }).click()
  const directory = page.getByRole('navigation', { name: '系统管理栏目' })
  await directory.waitFor()
  const rect = await directory.boundingBox()
  assert.ok(rect.y > 0 && rect.y + rect.height <= start.height)
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.locator('.cloud-users .el-table').waitFor()
  assert.equal(await cards.count(), 0)
  assert.equal(await page.locator('.admin-table-state__batch').count(), 0)
  const { page: viewer } = await fixture(t, { ...start, limited: true })
  const card = viewer.locator('.cloud-user').nth(1)
  await card.waitFor()
  assert.equal(await card.locator('.cloud-user__actions button').count(), 0)
  assert.ok(await card.getByRole('switch').isDisabled())
})

test('the command palette can select cloud directly and the toolbar continues to porcelain', async (t) => {
  const { page } = await fixture(t, { theme: 'ink', reduced: true, path: '/admin/system/user' })
  const { search, options } = await commandPalette(page, 'Control+k')
  await search.fill('云朵')
  await options.getByRole('option', { name: /切换主题/ }).waitFor()
  await search.press('Enter')
  await page.locator('html[data-portal-theme="cloud"] .cloud-users').waitFor()
  await page.getByRole('button', { name: '切换为轻白主题' }).click()
  await page.locator('html[data-portal-theme="porcelain"] .page-shell').waitFor()
  assert.equal(await page.locator('.cloud-users').count(), 0)
})

test('the porcelain workbench uses light surfaces, a dark rail and a keyboard-accessible theme command', async (t) => {
  const { page } = await fixture(t, { theme: 'porcelain', path: '/admin/system/user', reduced: true })
  const css = (selector, property) => page.locator(selector).first().evaluate((node, name) =>
    getComputedStyle(node).getPropertyValue(name).trim(), property)
  assert.equal(await css('html', '--admin-bg'), '#f4f4f7')
  assert.equal(await css('.workspace-rail', 'background-color'), 'rgb(23, 22, 30)')
  assert.equal(await css('.workspace-directory', 'background-color'), 'rgb(255, 255, 255)')
  assert.equal(await css('.main-container', 'background-color'), 'rgb(255, 255, 255)')
  const { dialog, search, trigger, options } = await commandPalette(page, 'Control+k')
  await focusIs(search)
  await search.fill('porcelain')
  const option = options.getByRole('option', { name: /切换主题/ })
  await option.waitFor()
  assert.match(await option.textContent(), /水墨/)
  await search.press('Enter')
  await dialog.waitFor({ state: 'hidden' })
  await focusIs(trigger)
  assert.equal(await page.locator('html').getAttribute('data-portal-theme'), null)
})

test('porcelain styles a teleported select and dialog, with a neutral submit action', async (t) => {
  const { page } = await fixture(t, { theme: 'porcelain', path: '/admin/system/user', reduced: true })
  const field = page.locator('.app-main .el-form-item').filter({ hasText: /^状态/ })
  const select = field.getByRole('combobox')
  await select.press('ArrowDown')
  const list = page.locator('.el-select-dropdown__list').filter({ has: page.getByRole('option', { name: '正常', exact: true }) })
  const option = list.getByRole('option', { name: '正常', exact: true })
  await option.waitFor()
  assert.deepEqual(await option.evaluate(node => {
    const popup = node.closest('.el-popper')
    return { background: getComputedStyle(popup).backgroundColor, insideRoute: Boolean(popup.closest('.app-main')) }
  }), { background: 'rgb(255, 255, 255)', insideRoute: false })
  await select.press('Escape')

  await page.getByRole('button', { name: '新增', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: '添加用户' })
  await dialog.waitFor()
  const submit = dialog.locator('button[type="submit"]')
  assert.deepEqual(await submit.evaluate(node => {
    const style = getComputedStyle(node)
    return { background: style.backgroundColor, foreground: style.color, radius: style.borderTopLeftRadius }
  }), { background: 'rgb(22, 21, 29)', foreground: 'rgb(255, 255, 255)', radius: '999px' })
  await page.keyboard.press('Escape')
  await dialog.waitFor({ state: 'hidden' })
})

for (const [appearance, surface, accent, onAccent] of [
  ['light', 'rgb(255, 255, 255)', 'rgb(115, 87, 246)', 'rgb(255, 255, 255)'],
  ['dark', 'rgb(29, 28, 36)', 'rgb(139, 116, 255)', 'rgb(18, 17, 24)'],
]) {
  test(`porcelain ${appearance} styles the teleported date panel and its selected day`, async (t) => {
    const { page } = await fixture(t, { theme: 'porcelain', appearance, path: '/admin/system/user', reduced: true })
    const start = page.getByPlaceholder('开始日期')
    await start.click()
    const picker = page.locator('.el-popper').filter({ has: page.locator('.el-date-range-picker') }).last()
    await picker.waitFor()
    assert.deepEqual(await picker.evaluate((node) => ({
      surface: getComputedStyle(node).backgroundColor,
      nested: Boolean(node.closest('.app-main')),
    })), { surface, nested: false })

    const days = picker.locator('.el-date-range-picker__content.is-left td.available:not(.prev-month, .next-month, .disabled)')
    await days.nth(8).click()
    await days.nth(11).click()
    await picker.waitFor({ state: 'hidden' })
    assert.match(await start.inputValue(), /^\d{4}-\d{2}-\d{2}$/)
    assert.match(await page.getByPlaceholder('结束日期').inputValue(), /^\d{4}-\d{2}-\d{2}$/)

    await start.click()
    const selected = picker.locator('.el-date-range-picker__content.is-left td.start-date .el-date-table-cell__text')
    await selected.waitFor()
    assert.deepEqual(await selected.evaluate((node) => ({
      background: getComputedStyle(node).backgroundColor,
      text: getComputedStyle(node).color,
    })), { background: accent, text: onAccent })
  })
}

test('the mobile ink dock, section directory and settings drawer fit within 390px and work with the keyboard', async (t) => {
  const { page } = await fixture(t, { width: 390, height: 844, reduced: true, path: '/admin/system/user' })
  const rail = page.getByRole('navigation', { name: '后台分区' })
  const toggle = rail.getByRole('button', { name: '系统管理', exact: true })
  const directory = page.getByRole('navigation', { name: '系统管理栏目' })
  await page.waitForFunction(() => document.querySelector('.app-wrapper')?.classList.contains('mobile'))
  const dock = page.getByRole('navigation', { name: '移动工作台' })
  const trigger = dock.getByRole('button', { name: '分区', exact: true })
  const navigation = await dock.boundingBox()
  assert.ok(navigation && navigation.width > 350 && Math.abs(navigation.y + navigation.height - 844) < 1)
  assert.equal(await trigger.getAttribute('aria-expanded'), 'false')
  assert.equal(await page.locator('#tags-view-container').count(), 0)
  await noHorizontalOverflow(page, '390, users')
  await trigger.press('Enter')
  await focusIs(toggle)
  assert.equal(await rail.evaluate(node => getComputedStyle(node).flexDirection), 'column')
  await toggle.press('Enter')
  await directory.waitFor()
  assert.equal(await toggle.getAttribute('aria-expanded'), 'true')
  await focusIs(directory.getByRole('link', { name: '用户管理', exact: true }))
  const open = await directory.boundingBox()
  const railBounds = await rail.boundingBox()
  assert.ok(open && railBounds && open.x >= railBounds.x + railBounds.width && open.x + open.width < 390)
  await page.keyboard.press('Escape')
  await directory.waitFor({ state: 'hidden' })
  await focusIs(trigger)
  assert.equal(await trigger.getAttribute('aria-expanded'), 'false')

  await trigger.press('Enter')
  await directory.getByRole('link', { name: '刷新配置', exact: true }).press('Enter')
  await page.waitForURL('**/admin/system/config')
  await trigger.press('Enter')
  await page.locator('.workspace-directory__quick').getByRole('link', { name: '用户管理', exact: true }).press('Enter')
  await page.waitForURL('**/admin/system/user')
  await focusIs(page.locator('.app-main').getByRole('heading', { name: '用户管理', exact: true }))

  const { account, settings } = await openSettings(page)
  assert.equal(await settings.evaluate((node) => node.classList.contains('btt')), true)
  const drawer = await settings.boundingBox()
  assert.ok(drawer && Math.abs(drawer.width - 390) <= 1 && Math.abs(drawer.y + drawer.height - 844) <= 1)
  await closeSettings(page, settings, account)
  await noHorizontalOverflow(page, '390, settings closed')

  for (const [mode, container] of [['混合菜单', '#topmenu-container'], ['顶部菜单', '#topbar-container']]) {
    const layout = await openSettings(page)
    await layout.settings.getByRole('button', { name: mode, exact: true }).click()
    await closeSettings(page, layout.settings, layout.account)
    await page.locator(container).getByText('更多菜单', { exact: true }).hover()
    const system = page.getByText('系统管理', { exact: true })
    await system.waitFor()
    // The open popover covers the heading at this width. Leave the menu before targeting it.
    await page.mouse.move(4, 830)
    await system.waitFor({ state: 'hidden' })
    await page.locator('.app-main').getByRole('heading', { name: '用户管理', exact: true }).hover()
    await noHorizontalOverflow(page, `390, ${mode}`)
  }
})

test('account and notification popovers return keyboard focus to their triggers', async (t) => {
  const { page } = await fixture(t, { width: 390, height: 844, reduced: true })
  const account = page.getByRole('button', { name: '账号菜单', exact: true })
  const accountPanel = page.getByRole('menu').filter({ has: page.getByRole('menuitem', { name: '布局设置', exact: true }) })
  await account.press('Enter')
  await accountPanel.waitFor()
  await account.press('Escape')
  await accountPanel.waitFor({ state: 'hidden' })
  await focusIs(account)

  await account.press('Enter')
  await accountPanel.waitFor()
  await accountPanel.evaluate((element) => new Promise((resolve, reject) => {
    const deadline = performance.now() + 3000
    function sample() {
      if (element.contains(document.activeElement) || element.closest('.admin-account-popper')?.contains(document.activeElement)) resolve()
      else if (performance.now() > deadline) reject(new Error('Account menu did not receive keyboard focus'))
      else requestAnimationFrame(sample)
    }
    sample()
  }))
  await page.keyboard.press('Escape')
  await accountPanel.waitFor({ state: 'hidden' })
  await focusIs(account)

  const notices = page.getByRole('button', { name: '消息通知', exact: true })
  const panel = page.getByRole('dialog', { name: '通知公告', exact: true })
  await notices.press('Enter')
  await panel.waitFor()
  await focusIs(panel)
  await panel.getByRole('button', { name: /验收公告/ }).waitFor()
  await page.keyboard.press('Escape')
  await panel.waitFor({ state: 'hidden' })
  await focusIs(notices)

  await notices.click()
  await panel.waitFor()
  await focusIs(notices)
  await page.keyboard.press('Tab')
  await focusIs(panel)
  await page.keyboard.press('Escape')
  await panel.waitFor({ state: 'hidden' })
  await focusIs(notices)
})

async function commandPalette(page, shortcut) {
  const trigger = page.getByRole('button', { name: '后台指令台', exact: true })
  if (shortcut) await page.keyboard.press(shortcut)
  else await trigger.click()
  const dialog = page.getByRole('dialog', { name: '后台指令台', exact: true })
  await dialog.waitFor()
  const search = dialog.getByRole('combobox', { name: '搜索后台菜单或命令', exact: true })
  await focusIs(search)
  return { dialog, search, trigger, options: dialog.getByRole('listbox', { name: '后台指令选项', exact: true }) }
}

async function activeOption(search) {
  const active = await search.getAttribute('aria-activedescendant')
  assert.ok(active)
  return search.page().locator(`[id="${active}"]`).textContent()
}

test('the command palette prioritizes menu matches and supports keyboard navigation, commands and recent history', async (t) => {
  const { page, requests } = await fixture(t, { path: '/admin/system/user', tagsView: true })
  const { dialog, search, trigger, options } = await commandPalette(page, 'Control+k')
  await search.fill('刷新')
  const matches = options.getByRole('group', { name: '菜单', exact: true })
  const commands = options.getByRole('group', { name: '命令', exact: true })
  const configOption = matches.getByRole('option', { name: /刷新配置/ })
  const refreshOption = commands.getByRole('option', { name: /刷新当前页/ })
  await configOption.waitFor()
  await refreshOption.waitFor()
  assert.match(await options.getByRole('option').first().textContent(), /刷新配置/)
  assert.match(await activeOption(search), /刷新配置/)
  await configOption.hover()
  await waitForHighlightTop(options, configOption)
  await search.press('ArrowDown')
  assert.match(await activeOption(search), /刷新当前页/)
  await waitForHighlightTop(options, refreshOption)
  await search.press('ArrowUp')
  assert.match(await activeOption(search), /刷新配置/)
  await search.press('Enter')
  await page.waitForURL('**/admin/system/config')
  await dialog.waitFor({ state: 'hidden' })
  await focusIs(trigger)

  const recent = await commandPalette(page)
  await recent.options.getByRole('group', { name: '最近', exact: true }).getByRole('option', { name: /刷新配置/ }).waitFor()
  const refreshed = page.waitForRequest((request) => new URL(request.url()).pathname === '/dev-api/system/config/list')
  await recent.search.fill('刷新当前页')
  await recent.options.getByRole('group', { name: '命令', exact: true }).getByRole('option', { name: /刷新当前页/ }).waitFor()
  await recent.search.press('Enter')
  await refreshed
  await page.waitForURL('**/admin/system/config')

  const theme = await commandPalette(page)
  await theme.search.fill('切换主题')
  await theme.options.getByRole('option', { name: /切换主题/ }).first().waitFor()
  await theme.search.press('Enter')
  await page.waitForFunction(() => document.documentElement.dataset.portalTheme === 'tech')
  assert.ok(requests.includes('/dev-api/system/config/list'))

  const previousFocus = page.locator('#tags-view-container').getByRole('link', { name: '刷新配置', exact: true })
  await previousFocus.focus()
  const close = await commandPalette(page, 'Meta+k')
  await close.search.press('Escape')
  await close.dialog.waitFor({ state: 'hidden' })
  await focusIs(previousFocus)

  const portal = await commandPalette(page)
  await portal.search.fill('打开门户')
  await portal.options.getByRole('option', { name: /打开门户/ }).first().waitFor()
  await portal.search.press('Enter')
  await page.waitForURL(`${run.baseUrl}/`)
  await page.locator('.site-layout').waitFor()
})

test('the command palette excludes hidden and unauthorized menus even when persisted as recent', async (t) => {
  const history = ['menu:/admin/system/audit-internal', 'menu:/admin/forum/ai/knowledge', 'menu:/admin/system/user']
  const { page } = await fixture(t, { limited: true, history })
  const rail = page.getByRole('navigation', { name: '后台分区' })
  assert.equal(await rail.getByRole('button', { name: '门户管理', exact: true }).count(), 0)
  const directory = page.getByRole('navigation', { name: '系统管理栏目' })
  await directory.getByRole('link', { name: '用户管理', exact: true }).waitFor()
  assert.equal(await directory.getByText('内部巡检', { exact: true }).count(), 0)
  const { dialog, search, options, trigger } = await commandPalette(page, 'Control+k')
  const recent = options.getByRole('group', { name: '最近', exact: true })
  await recent.getByRole('option', { name: /用户管理/ }).waitFor()
  assert.equal(await recent.getByRole('option').count(), 1)
  for (const label of ['知识库', '内部巡检']) {
    await search.fill(label)
    await dialog.getByText(/没有|未找到|无匹配/).first().waitFor()
    assert.equal(await options.getByRole('option', { name: new RegExp(label) }).count(), 0)
  }
  await search.press('Enter')
  assert.equal(new URL(page.url()).pathname, '/admin/index')
  await page.mouse.click(5, 775)
  await dialog.waitFor({ state: 'hidden' })
  await focusIs(trigger)
})

test('the form canvas temporarily folds the directory and restores the workspace preference on return', async (t) => {
  const toolMenu = {
    name: 'Tool', path: '/tool', component: 'Layout', meta: { title: '开发工具' }, children: [
      { name: 'Build', path: 'build', component: 'tool/build/index', meta: { title: '表单构建' } },
    ]
  }
  const { page } = await fixture(t, { menuRows: [...menu, toolMenu] })
  const directory = page.locator('#admin-workspace-directory')
  await directory.waitFor()
  await page.getByRole('button', { name: '开发工具', exact: true }).click()
  await page.getByRole('link', { name: '表单构建', exact: true }).click()
  await page.locator('.form-builder').waitFor()
  await directory.waitFor({ state: 'hidden' })
  await page.getByRole('navigation', { name: '后台分区' }).getByRole('link', { name: '概览', exact: true }).click()
  await page.getByRole('heading', { name: '概览', exact: true }).waitFor()
  await directory.waitFor()
})

const pages = [
  { title: '概览', path: '/admin/index', toolbar: true },
  { title: '用户管理', path: '/admin/system/user', row: '测试成员 1', action: { slot: 'actions', name: '新增' } },
  { title: '操作日志', path: '/admin/system/log/operlog', row: '测试操作 1', action: { slot: 'sticky', name: '导出' } },
  { title: '知识库', path: '/admin/forum/ai/knowledge', row: '测试文档 1', action: { slot: 'actions', name: '上传文档' } },
]

test('overview changes the trend range independently and moves calendar focus before selecting a date', async (t) => {
  // 固定页面日期，避免运行跨过零点后与上面的 today 不一致
  const { page } = await fixture(t, { reduced: true, fixedTime: now })
  const range = page.getByRole('group', { name: '趋势时间范围' })
  const trend = page.getByRole('group', { name: '按日的活动趋势' })
  assert.equal(await trend.getByRole('button').count(), 30)
  await range.getByRole('button', { name: '7 天', exact: true }).click()
  assert.equal(await trend.getByRole('button').count(), 7)

  const calendar = page.getByRole('group', { name: '选择公告日期' })
  const todayButton = calendar.getByRole('button', { name: `${today}，有公告` })
  await todayButton.waitFor()
  await todayButton.press('End')
  await focusIs(calendar.getByRole('button').last())
  assert.equal(await todayButton.getAttribute('aria-pressed'), 'true')
  await todayButton.press('Enter')
  assert.equal(await todayButton.getAttribute('aria-pressed'), 'false')
  await page.getByRole('list', { name: '所选日期公告' }).getByRole('button', { name: '验收公告' }).waitFor()
})

test('overview keeps its toolbar visible and list headers reveal the divider after 8px of scroll', async (t) => {
  const { page } = await fixture(t, { height: 690 })
  const shell = page.locator('.app-main .page-shell')
  const header = shell.locator('.page-shell__header')
  const route = page.locator('.app-main')
  for (const { title, path, row, action, toolbar } of pages) {
    if (new URL(page.url()).pathname !== path) await page.goto(`${run.baseUrl}${path}`, { waitUntil: 'commit' })
    if (toolbar) {
      const overview = page.locator('.navbar #admin-overview-heading').getByRole('heading', { name: title, exact: true })
      await overview.waitFor()
      const start = await overview.boundingBox()
      await route.evaluate((node) => { node.scrollTop = 120 })
      await page.waitForFunction(() => document.querySelector('.app-main').scrollTop > 8)
      const scrolled = await overview.boundingBox()
      assert.ok(start && scrolled && Math.abs(start.y - scrolled.y) <= 1, title)
      assert.equal(await route.getByRole('heading', { name: title, exact: true }).count(), 0)
      await noHorizontalOverflow(page, `1440, ${title}`)
      for (const width of [768, 800]) {
        await page.setViewportSize({ width, height: 690 })
        const dimensions = await overview.evaluate((heading) => {
          const navbar = heading.closest('.navbar')
          return {
            headingHeight: heading.getBoundingClientRect().height,
            lineHeight: parseFloat(getComputedStyle(heading).lineHeight),
            refreshRight: navbar.querySelector('button[aria-label="刷新概览"]').getBoundingClientRect().right,
            toolbarLeft: navbar.querySelector('.right-menu').getBoundingClientRect().left,
          }
        })
        assert.ok(dimensions.headingHeight <= dimensions.lineHeight + 1, `${width}px: overview title wraps`)
        assert.ok(dimensions.refreshRight <= dimensions.toolbarLeft + 1, `${width}px: refresh overlaps toolbar`)
        await noHorizontalOverflow(page, `${width}, ${title}`)
      }
      await page.setViewportSize({ width: 1440, height: 690 })
      continue
    }
    await header.getByRole('heading', { name: title, exact: true }).waitFor()
    if (row) await route.getByText(row, { exact: true }).waitFor()
    if (action) await header.locator(`.page-shell__${action.slot}`).getByRole('button', { name: action.name, exact: true }).waitFor()
    const sample = () => header.evaluate((node) => {
      const style = getComputedStyle(node)
      return { top: node.getBoundingClientRect().top, position: style.position,
        divider: style.borderBottomColor, width: style.borderBottomWidth }
    })
    const start = await sample()
    assert.equal(start.position, 'sticky', title)
    assert.equal(await header.getAttribute('data-scrolled'), 'false', title)
    await route.evaluate((node) => { node.scrollTop = 8 })
    await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))
    assert.equal(await header.getAttribute('data-scrolled'), 'false', title)
    await route.evaluate((node) => { node.scrollTop = 9 })
    await header.locator('xpath=self::*[@data-scrolled="true"]').waitFor()
    const scrolled = await sample()
    assert.ok(Math.abs(scrolled.top - start.top) <= 1, `${title}: ${start.top} → ${scrolled.top}`)
    assert.equal(scrolled.width, '1px', title)
    assert.notEqual(scrolled.divider, start.divider, title)
    await noHorizontalOverflow(page, `1440, ${title}`)
  }
})

test('admin route changes have no translated frames and render all four representative pages at 390px', async (t) => {
  const { page } = await fixture(t, { width: 390, height: 844, theme: 'tech' })
  const route = page.locator('.app-main')
  const startProbe = () => page.evaluate(() => {
    const root = document.querySelector('.app-main')
    const seen = []
    let frame
    const sample = () => {
      const child = root.firstElementChild
      if (child) {
        const style = getComputedStyle(child)
        seen.push({ path: location.pathname, transform: style.transform,
          translate: style.translate, left: child.getBoundingClientRect().left })
      }
      frame = requestAnimationFrame(sample)
    }
    sample()
    window.finishSamplingAdminRoute = () => new Promise((resolve) => {
      let remaining = 12
      function finish() {
        if (--remaining) requestAnimationFrame(finish)
        else {
          cancelAnimationFrame(frame)
          resolve(seen)
        }
      }
      requestAnimationFrame(finish)
    })
  })
  for (const { title, path, row, toolbar } of pages) {
    const before = new URL(page.url()).pathname
    const changed = before !== path
    if (changed) {
      const palette = await commandPalette(page)
      await palette.search.fill(title)
      const match = palette.options.getByRole('group', { name: '菜单', exact: true }).getByRole('option', { name: new RegExp(title) })
      await match.waitFor()
      await startProbe()
      await palette.search.press('Enter')
      await page.waitForURL(`**${path}`)
    }
    const headingRegion = toolbar ? page.locator('.navbar #admin-overview-heading') : route
    await headingRegion.getByRole('heading', { name: title, exact: true }).waitFor()
    if (changed) {
      const frames = await page.evaluate(() => window.finishSamplingAdminRoute())
      assert.ok(frames.some((sample) => sample.path === before) && frames.some((sample) => sample.path === path))
      const moved = frames.filter(({ transform, translate, left }) => transform !== 'none' || translate !== 'none' || Math.abs(left - frames[0].left) > 1)
      assert.deepEqual(moved, [])
    }
    if (row) await route.getByText(row, { exact: true }).waitFor()
    await noHorizontalOverflow(page, `390, ${title}`)
  }
  assert.deepEqual(await page.evaluate(() => window.adminTestTransitions), [])
})
