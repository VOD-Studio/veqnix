import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const usersPath = '/dev-api/system/user/list'
const rolesPath = '/dev-api/system/role/list'
const logsPath = '/dev-api/system/operlog/list'
const docsPath = '/dev-api/ai/knowledge/admin/documents'
const date = '2026-12-01 11:30:00'

const leaf = (name, path, component, title) => ({ name, path, component, meta: { title } })
const section = (name, path, component, title, children) => ({ ...leaf(name, path, component, title), children })
const menu = [
  section('System', '/system', 'Layout', '系统管理', [
    leaf('User', 'user', 'system/user/index', '用户管理'),
    leaf('Role', 'role', 'system/role/index', '角色管理'),
    leaf('Menu', 'menu', 'system/menu/index', '菜单管理'),
    leaf('Dict', 'dict', 'system/dict/index', '字典管理'),
    section('Log', 'log', 'ParentView', '日志管理', [leaf('Operlog', 'operlog', 'system/operlog/index', '操作日志')]),
  ]),
  section('Monitor', '/monitor', 'Layout', '系统监控', [
    leaf('Online', 'online', 'monitor/online/index', '在线用户'),
    leaf('Job', 'job', 'monitor/job/index', '定时任务'),
  ]),
  section('Forum', '/forum', 'Layout', '门户管理', [
    section('Ai', 'ai', 'ParentView', 'AI助手', [leaf('KbDoc', 'knowledge', 'kb/doc/index', '知识库管理')]),
    section('Music', 'music', 'ParentView', '音乐管理', [leaf('MusicSitePlaylist', 'playlist', 'music/playlist/index', '站点歌单')]),
  ]),
]
const identity = {
  user: { userId: 501, userName: 'fixture', nickName: '后台操作验收', emailVerified: '1' },
  roles: ['admin'], permissions: ['*:*:*'],
}
const ids = Array.from({ length: 128 }, (_, index) => index + 2)
const users = ids.map((userId) => ({
  userId, userName: `staff-${userId}`, nickName: `验收成员 ${userId}`, status: '0', dept: { deptName: '质量部' }, createTime: date,
}))
const roles = ids.map((roleId) => ({ roleId, roleName: `验收角色 ${roleId}`, roleKey: `group-${roleId}`, roleSort: roleId, status: '0', createTime: date }))
const logs = ids.map((operId) => ({ operId, title: `验收操作 ${operId}`, operName: 'sample-operator', status: 0, businessType: 1,
  operIp: '192.0.2.1', operTime: date, costTime: 14 }))
const documents = ids.map((id) => ({ id, title: `验收文档 ${id}`, fileName: `fixture-${id}.md`, chunkCount: 3, charCount: 240,
  status: 'READY', enabled: 1, fileSize: 400, createTime: date }))
const siteMenuRows = [
  { menuId: 100, parentId: 0, menuName: '验收系统目录', menuType: 'M', status: '0', orderNum: 1, path: 'system' },
  { menuId: 101, parentId: 100, menuName: '验收用户菜单', menuType: 'C', status: '0', orderNum: 1, path: 'user', component: 'system/user/index' },
]
const sessions = ids.map((id) => ({ tokenId: `session-${id}`, userName: `验收在线 ${id}`, ipaddr: '192.0.2.2', loginTime: Date.parse(date) }))
const playlists = ids.map((id) => ({ id, playlistId: `${id}`, provider: 'netease', name: `验收歌单 ${id}`, trackCount: 8, sort: id, enabled: 1 }))
const dict = [{ dictLabel: '正常', dictValue: '0', listClass: 'success' }, { dictLabel: '停用', dictValue: '1', listClass: 'info' }]

let run
before(async () => { run = await startBrowserTestServer('admin-table-interactions') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function bulkPage(rows, params, key, query) {
  const value = params.get(query)
  const visible = value ? rows.filter((row) => row[key].includes(value)) : rows
  const page = Number(params.get('pageNum') || 1)
  const size = Number(params.get('pageSize') || 10)
  return { rows: visible.slice((page - 1) * size, page * size), total: visible.length }
}

function mockPayload(url, method) {
  const { pathname, searchParams } = url
  if (pathname === usersPath) return bulkPage(users, searchParams, 'userName', 'userName')
  if (pathname === rolesPath) return bulkPage(roles, searchParams, 'roleName', 'roleName')
  if (pathname === logsPath) return bulkPage(logs, searchParams, 'operName', 'operName')
  if (pathname === docsPath) return bulkPage(documents, searchParams, 'title', 'title')
  if (pathname.startsWith('/dev-api/system/dict/data/type/')) return { data: dict }
  if (pathname === '/dev-api/system/config/configKey/sys.user.initPassword') return { msg: 'FixturePass9' }
  if (pathname === '/dev-api/system/user/getInfo') return identity
  if (pathname === '/screen-api/system/user/getInfo') return { data: identity }
  if (pathname === '/dev-api/system/menu/getRouters') return { data: menu }
  if (pathname === '/dev-api/system/menu/list') return { data: siteMenuRows }
  if (pathname === '/dev-api/system/menu/treeselect') return { data: [{ id: 1, label: '系统管理', children: [{ id: 2, label: '用户管理' }] }] }
  if (pathname === '/dev-api/system/online/list') {
    const value = searchParams.get('userName')
    const rows = value ? sessions.filter(({ userName }) => userName.includes(value)) : sessions
    return { rows, total: rows.length }
  }
  if (pathname === '/dev-api/api/music/admin/playlists') {
    const { rows, total } = bulkPage(playlists, searchParams, 'name', 'keyword')
    return { data: { records: rows, total } }
  }
  if (pathname === '/dev-api/api/music/admin/status') return { data: [] }
  if (pathname === '/dev-api/ai/knowledge/admin/stats') return { data: { documentCount: 42, readyCount: 38, failedCount: 4 } }
  if (pathname === '/dev-api/ai/knowledge/admin/chunk-strategies') {
    return { data: { strategies: [{ code: 'PARAGRAPH', label: '段落合并', defaults: { chunkSize: 600, overlap: 90 } }],
      minSize: 100, maxSize: 2000, maxOverlap: 300 } }
  }
  if (/^\/dev-api\/system\/user\/(?:\d+)?$/.test(pathname) && method === 'GET') {
    const edited = pathname.endsWith('/') ? undefined : users.find(({ userId }) => userId === Number(pathname.split('/').at(-1)))
    return { data: edited, posts: [], roles: [], postIds: [], roleIds: [] }
  }
  return { data: [], rows: [], total: 0 }
}

async function fixture(t, { path = '/admin/system/user', width = 1440, theme = 'ink', reduced = false, intercept, sampleOverview = false } = {}) {
  const page = await run.browser.newPage({ viewport: { width, height: width === 390 ? 844 : 900 },
    reducedMotion: reduced ? 'reduce' : 'no-preference', colorScheme: 'light' })
  t.after(() => page.close())
  page.setDefaultTimeout(10_000)
  await page.addInitScript(({ theme, sampleOverview }) => {
    localStorage.setItem('lxq-portal-appearance:v1', JSON.stringify({ theme, appearance: 'light' }))
    if (!sampleOverview) return
    window.overviewSamples = []
    new MutationObserver(() => {
      const value = document.querySelector('.admin-overview-number[data-value="42"] .admin-overview-number__current')?.textContent
      if (!value || window.overviewSamples.at(-1)?.value === value) return
      window.overviewSamples.push({ value, time: performance.now() })
    }).observe(document, { subtree: true, childList: true, characterData: true })
  }, { theme, sampleOverview })
  await page.context().addCookies([{ url: run.baseUrl, name: 'Admin-Token', value: 'admin-interaction-fixture' }])
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/**', (socket) => socket.close())
  const requests = []
  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const request = route.request()
    const method = request.method()
    const url = new URL(request.url())
    const body = request.headers()['content-type']?.includes('application/json') ? request.postDataJSON() : request.postData()
    requests.push({ method, url, body })
    if (await intercept?.(route, url)) return
    await route.fulfill({ json: { code: 200, ...mockPayload(url, method) } })
  })
  await navigate(page, path)
  return { page, requests }
}

async function navigate(page, path) {
  await page.goto(`${run.baseUrl}${path}`, { waitUntil: 'commit' })
  await page.locator('.admin-editorial .navbar').waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
}

function defer(t) {
  let release
  const wait = new Promise((resolve) => { release = resolve })
  t.after(() => release())
  return { wait, release }
}

async function focused(locator) {
  await locator.evaluate((node) => new Promise((resolve, reject) => {
    const deadline = performance.now() + 2500
    function measure() {
      if (document.activeElement === node) resolve()
      else if (performance.now() > deadline) reject(new Error(`Missing focus for ${node.outerHTML.slice(0, 160)}`))
      else requestAnimationFrame(measure)
    }
    measure()
  }))
}

function tableState(page, mode) {
  return page.locator(`.app-main .admin-table-state[data-state="${mode}"]`)
}

function matchingRequest(page, path, filters = {}) {
  return page.waitForRequest((request) => {
    const { pathname, searchParams } = new URL(request.url())
    return request.method() === 'GET' && pathname === path && Object.entries(filters).every(([key, value]) => searchParams.get(key) === String(value))
  })
}

function frameCount(page, count = 2) {
  return page.evaluate((count) => new Promise((resolve) => {
    function frame() {
      if (--count) requestAnimationFrame(frame)
      else resolve()
    }
    requestAnimationFrame(frame)
  }), count)
}

test('user table reports loading, error, retry, empty and recovered states', async (t) => {
  const initial = defer(t)
  const retry = defer(t)
  let attempt = 0
  const { page } = await fixture(t, { intercept: async (route, url) => {
    if (url.pathname !== usersPath) return false
    attempt++
    if (attempt === 1) {
      await initial.wait
      await route.fulfill({ json: { code: 500, msg: '模拟查询失败' } })
    } else if (attempt === 2) {
      await retry.wait
      await route.fulfill({ json: { code: 200, rows: [], total: 0 } })
    } else return false
    return true
  } })
  try {
    const pending = tableState(page, 'loading')
    await pending.getByRole('status').filter({ hasText: '正在加载数据' }).waitFor()
    await pending.locator('[aria-busy="true"]').waitFor()
    const skeleton = pending.locator('.admin-table-state__skeleton')
    await skeleton.waitFor()
    assert.equal(await skeleton.getAttribute('aria-hidden'), 'true')
    const loops = await skeleton.evaluate((node) => node.getAnimations({ subtree: true }).filter((animation) =>
      animation.effect.getTiming().iterations === Infinity).map((animation) => animation.effect.getTiming().duration))
    assert.deepEqual(loops, [1800])
    initial.release()
    const error = tableState(page, 'error')
    await error.getByRole('alert').waitFor()
    const reload = error.getByRole('button', { name: '重试', exact: true })
    await reload.press('Enter')
    await pending.waitFor()
    retry.release()
    const empty = tableState(page, 'empty')
    await empty.getByRole('status').filter({ hasText: '没有符合条件的用户' }).waitFor()
    const filter = page.getByPlaceholder('请输入用户名称', { exact: true })
    await filter.fill('staff-')
    await filter.press('Enter')
    await tableState(page, 'ready').getByText('验收成员 2', { exact: true }).waitFor()
    assert.equal(attempt, 3)
  } finally {
    initial.release()
    retry.release()
  }
})

const paged = [
  { name: 'user', route: '/admin/system/user', endpoint: usersPath, placeholder: '请输入用户名称', key: 'userName', value: 'staff-', row: '验收成员 2', next: '验收成员 52' },
  { name: 'role', route: '/admin/system/role', endpoint: rolesPath, placeholder: '请输入角色名称', key: 'roleName', value: '验收角色', row: '验收角色 2', next: '验收角色 52' },
  { name: 'operation log', route: '/admin/system/log/operlog', endpoint: logsPath, placeholder: '请输入操作人员', key: 'operName', value: 'sample-operator', row: '验收操作 2', next: '验收操作 52' },
  { name: 'knowledge base', route: '/admin/forum/ai/knowledge', endpoint: docsPath, placeholder: '搜索标题', key: 'title', value: '验收文档', row: '验收文档 2', next: '验收文档 52' },
  { name: 'music playlists', route: '/admin/forum/music/playlist', endpoint: '/dev-api/api/music/admin/playlists', placeholder: '歌单名 / 备注 / 歌单ID', key: 'keyword', value: '验收歌单', row: '验收歌单 2', next: '验收歌单 52' },
]

for (const { name, route, endpoint, placeholder, key, value, row, next } of paged) {
  test(`${name} starts at 50 and retains search when paging or changing page size`, async (t) => {
    const { page, requests } = await fixture(t, { path: route })
    const ready = tableState(page, 'ready')
    await ready.getByText(row, { exact: true }).waitFor()
    const initial = requests.find(({ url }) => url.pathname === endpoint)
    assert.equal(initial.url.searchParams.get('pageNum'), '1')
    assert.equal(initial.url.searchParams.get('pageSize'), '50')
    assert.equal(await ready.locator('.el-table__body .el-table__row').count(), 50)

    const filter = page.getByPlaceholder(placeholder, { exact: true })
    await filter.fill(value)
    const search = matchingRequest(page, endpoint, { [key]: value, pageNum: 1, pageSize: 50 })
    await filter.press('Enter')
    await search
    await ready.getByText(row, { exact: true }).waitFor()

    const pageTwo = matchingRequest(page, endpoint, { [key]: value, pageNum: 2, pageSize: 50 })
    await page.locator('.app-main .el-pager').getByText('2', { exact: true }).click()
    await pageTwo
    await ready.getByText(next, { exact: true }).waitFor()

    const sizeChange = matchingRequest(page, endpoint, { [key]: value, pageNum: 1, pageSize: 20 })
    await page.locator('.app-main .el-pagination__sizes').click()
    await page.getByRole('option', { name: /20\s*条\/页/ }).click()
    await sizeChange
    await ready.getByText(row, { exact: true }).waitFor()
    assert.equal(await ready.locator('.el-table__body .el-table__row').count(), 20)
    assert.equal(await filter.inputValue(), value)
  })
}

async function scrollMetrics(page) {
  return page.evaluate(() => {
    const route = document.querySelector('.app-main')
    const header = route.querySelector('.el-table__header-wrapper')
    const row = route.querySelector('.el-table__body .el-table__row')
    const bodyScroll = route.querySelector('.el-table__body-wrapper .el-scrollbar__wrap')
    const scroller = bodyScroll && bodyScroll.scrollHeight - bodyScroll.clientHeight > 160 ? bodyScroll : route
    const nextFrame = () => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
    const measure = () => ({ scroll: scroller.scrollTop, header: header.getBoundingClientRect().top, row: row.getBoundingClientRect().top })
    return (async () => {
      const snap = scroller === route ? header.getBoundingClientRect().top - route.getBoundingClientRect().top : 0
      scroller.scrollTop = snap + 145
      await nextFrame()
      const first = measure()
      scroller.scrollTop += 130
      await nextFrame()
      const second = measure()
      scroller.scrollTop = 0
      await nextFrame()
      return { first, second }
    })()
  })
}

test('a populated user table keeps the header still and marks rows selected for a confirmed bulk action', async (t) => {
  const { page, requests } = await fixture(t)
  const ready = tableState(page, 'ready')
  await ready.getByText('验收成员 2', { exact: true }).waitFor()
  const { first, second } = await scrollMetrics(page)
  const movement = JSON.stringify({ first, second })
  assert.ok(second.scroll - first.scroll > 100, movement)
  assert.ok(Math.abs(second.header - first.header) <= 1, movement)
  assert.ok(first.row - second.row > 100, movement)

  const body = ready.locator('.el-table__body')
  const firstRow = body.getByRole('row').filter({ hasText: '验收成员 2' }).first()
  const secondRow = body.getByRole('row').filter({ hasText: '验收成员 3' }).first()
  await firstRow.getByRole('checkbox').press('Space')
  await secondRow.getByRole('checkbox').press('Space')
  await ready.getByText(/已选\s*2\s*项/).waitFor()
  assert.equal(await body.locator('.admin-table-row--selected').count(), 2)
  const stripe = await firstRow.locator('td').first().evaluate((cell) => getComputedStyle(cell).boxShadow)
  assert.match(stripe, /2px 0px 0px 0px inset/)
  const remove = ready.locator('.admin-table-state__batch').getByRole('button', { name: '删除', exact: true })
  await remove.press('Enter')
  const confirm = page.locator('.el-message-box')
  await confirm.waitFor()
  assert.match(await confirm.textContent(), /2,3/)
  await page.keyboard.press('Escape')
  await confirm.waitFor({ state: 'hidden' })
  await focused(remove)
  assert.equal(requests.filter(({ method }) => method === 'DELETE').length, 0)
  await remove.press('Enter')
  await confirm.getByRole('button', { name: /^确\s*定$/ }).click()
  await confirm.waitFor({ state: 'hidden' })
  assert.equal(requests.filter(({ method, url }) => method === 'DELETE' && decodeURI(url.pathname).endsWith('/2,3')).length, 1)
})

const forms = [
  { name: 'user', route: '/admin/system/user', title: '添加用户', endpoint: '/dev-api/system/user', width: 1440,
    inputs: [['请输入用户昵称', '浏览器验收'], ['请输入用户名称', 'browser-fixture'], ['请输入用户密码', 'FixturePass9']],
    invalid: '用户昵称不能为空', body: { nickName: '浏览器验收', userName: 'browser-fixture' } },
  { name: 'role', route: '/admin/system/role', title: '添加角色', endpoint: '/dev-api/system/role', width: 390,
    inputs: [['请输入角色名称', '浏览器验收角色'], ['请输入权限字符', 'browser-role']],
    invalid: '角色名称不能为空', body: { roleName: '浏览器验收角色', roleKey: 'browser-role' } },
]

for (const form of forms) {
  test(`${form.name} dialog focuses invalid input and guards a keyboard submit while saving`, async (t) => {
    const pending = defer(t)
    const { page, requests } = await fixture(t, {
      path: form.route, width: form.width, theme: form.width === 390 ? 'tech' : 'ink', reduced: form.width === 390,
      intercept: async (route, url) => {
        if (url.pathname !== form.endpoint || route.request().method() !== 'POST') return false
        await pending.wait
        await route.fulfill({ json: { code: 200 } })
        return true
      },
    })
    try {
      const create = page.locator('.app-main').getByRole('button', { name: '新增', exact: true }).first()
      await create.press('Enter')
      const dialog = page.getByRole('dialog', { name: form.title, exact: true })
      await dialog.waitFor()
      if (form.width === 390) {
        const rect = await dialog.boundingBox()
        assert.ok(rect && rect.x >= 0 && rect.x + rect.width <= 391)
        const motions = await dialog.evaluate((node) => node.getAnimations({ subtree: true }).flatMap((animation) =>
          animation.effect.getKeyframes().map(({ transform, translate }) => ({ transform, translate })).filter((frame) =>
            (frame.transform && frame.transform !== 'none') || (frame.translate && frame.translate !== 'none'))))
        assert.deepEqual(motions, [])
      }
      const save = dialog.getByRole('button', { name: /确\s*定/ })
      const firstInput = dialog.getByPlaceholder(form.inputs[0][0], { exact: true })
      await save.press('Enter')
      await dialog.getByText(form.invalid, { exact: true }).waitFor()
      await focused(firstInput)
      assert.equal(await firstInput.evaluate(element => {
        const bounds = element.getBoundingClientRect()
        return Boolean(element.closest('.el-form-item.is-error')) && bounds.top >= 0 && bounds.bottom <= innerHeight
      }), true)
      assert.equal(requests.filter(({ method, url }) => method === 'POST' && url.pathname === form.endpoint).length, 0)

      await page.keyboard.press('Escape')
      await dialog.waitFor({ state: 'hidden' })
      await focused(create)
      await create.press('Enter')
      await dialog.waitFor()
      for (const [placeholder, value] of form.inputs) await dialog.getByPlaceholder(placeholder, { exact: true }).fill(value)

      const submitted = page.waitForRequest((request) => request.method() === 'POST' && new URL(request.url()).pathname === form.endpoint)
      await dialog.getByPlaceholder(form.inputs.at(-1)[0], { exact: true }).press('Enter')
      await submitted
      const disabledSave = save.locator('xpath=self::*[@disabled or @aria-disabled="true"]')
      await disabledSave.waitFor()
      await page.keyboard.press('Enter')
      await page.keyboard.press('Enter')
      await frameCount(page, 5)
      const saves = () => requests.filter(({ method, url }) => method === 'POST' && url.pathname === form.endpoint)
      assert.equal(saves().length, 1)
      for (const [key, value] of Object.entries(form.body)) assert.equal(saves()[0].body[key], value)
      assert.equal(await dialog.isVisible(), true)

      pending.release()
      await dialog.waitFor({ state: 'hidden' })
      await focused(create)
      assert.equal(saves().length, 1)
      await page.getByText('新增成功', { exact: true }).waitFor()
    } finally {
      pending.release()
    }
  })
}

const representatives = [
  ...paged.map(({ route, row }) => [route, row]),
  ['/admin/system/menu', '验收系统目录'],
  ['/admin/monitor/online', '验收在线 2'],
]

test('online-user monitor keeps paging client-side and retains its username filter', async (t) => {
  const path = '/dev-api/system/online/list'
  const { page, requests } = await fixture(t, { path: '/admin/monitor/online' })
  const ready = page.locator('.app-main .el-table')
  await ready.getByText('验收在线 2', { exact: true }).waitFor()
  assert.equal(await ready.locator('.el-table__body .el-table__row').count(), 50)
  const filter = page.getByPlaceholder('请输入用户名称', { exact: true })
  await filter.fill('验收在线')
  const filtered = matchingRequest(page, path, { userName: '验收在线' })
  await filter.press('Enter')
  const request = await filtered
  assert.equal(new URL(request.url()).searchParams.has('pageSize'), false)
  await ready.getByText('验收在线 2', { exact: true }).waitFor()
  await page.locator('.app-main .el-pager').getByText('2', { exact: true }).click()
  await ready.getByText('验收在线 52', { exact: true }).waitFor()
  await page.locator('.app-main .el-pagination__sizes').click()
  await page.getByRole('option', { name: /20\s*条\/页/ }).click()
  await ready.getByText('验收在线 2', { exact: true }).waitFor()
  assert.equal(await ready.locator('.el-table__body .el-table__row').count(), 20)
  assert.equal(await filter.inputValue(), '验收在线')
  assert.equal(requests.filter(({ url }) => url.pathname === path).length, 2)
})

test('a custom role with list permissions can read users and sessions without management controls', async (t) => {
  const { page, requests } = await fixture(t, { intercept: async (route, url) => {
    if (url.pathname !== '/dev-api/system/user/getInfo') return false
    await route.fulfill({ json: { code: 200, user: identity.user, roles: ['support'],
      permissions: ['system:user:list', 'monitor:online:list'] } })
    return true
  } })
  const userRow = tableState(page, 'ready').getByRole('row').filter({ hasText: '验收成员 2' }).first()
  await userRow.waitFor()
  assert.equal(await userRow.getByText('staff-2', { exact: true }).isVisible(), true)
  assert.equal(await userRow.getByRole('button', { name: 'staff-2', exact: true }).count(), 0)
  assert.equal(await userRow.getByRole('switch', { name: '启用用户 staff-2', exact: true }).isDisabled(), true)
  assert.equal(await userRow.getByRole('button', { name: '修改', exact: true }).count(), 0)

  await navigate(page, '/admin/monitor/online')
  const sessionRow = tableState(page, 'ready').getByRole('row').filter({ hasText: '验收在线 2' }).first()
  await sessionRow.waitFor()
  assert.equal(await sessionRow.getByRole('button', { name: '强退', exact: true }).count(), 0)
  assert.ok(requests.some(({ url }) => url.pathname === '/dev-api/system/online/list'))
})

test('user creation opens with list and add permissions, while edit requires query', async (t) => {
  const { page } = await fixture(t, { intercept: async (route, url) => {
    if (url.pathname !== '/dev-api/system/user/getInfo') return false
    await route.fulfill({ json: { code: 200, user: identity.user, roles: ['support'],
      permissions: ['system:user:list', 'system:user:add', 'system:user:edit'] } })
    return true
  } })
  const userRow = tableState(page, 'ready').getByRole('row').filter({ hasText: '验收成员 2' }).first()
  await userRow.waitFor()
  assert.equal(await userRow.getByRole('button', { name: '修改', exact: true }).count(), 0)
  assert.equal(await userRow.getByRole('button', { name: '分配角色', exact: true }).count(), 0)
  assert.equal(await userRow.getByRole('switch', { name: '启用用户 staff-2', exact: true }).isEnabled(), true)
  await page.locator('.app-main').getByRole('button', { name: '新增', exact: true }).click()
  await page.getByRole('dialog', { name: '添加用户', exact: true }).waitFor()
})

test('list-only roles can open dictionary data and scheduler logs without detail privileges', async (t) => {
  const dictionary = { dictId: 8, dictType: 'test_dictionary', dictName: '测试字典', status: '0' }
  const payloads = {
    '/dev-api/system/user/getInfo': { user: identity.user, roles: ['support'], permissions: ['system:dict:list', 'monitor:job:list'] },
    '/dev-api/system/dict/type/list': { rows: [dictionary], total: 1 },
    '/dev-api/system/dict/type/optionselect': { data: [dictionary] },
    '/dev-api/system/dict/data/list': { rows: [{ dictCode: 9, dictLabel: '测试字典条目', dictValue: 'test', status: '0' }], total: 1 },
    '/dev-api/schedule/job/log/list': { rows: [{ jobLogId: 11, jobName: '测试任务日志', status: '0' }], total: 1 },
  }
  const { page, requests } = await fixture(t, { path: '/admin/system/dict', intercept: async (route, url) => {
    const payload = payloads[url.pathname]
    if (!payload) return false
    await route.fulfill({ json: { code: 200, ...payload } })
    return true
  } })
  const app = page.locator('.app-main')
  await app.getByRole('button', { name: '列表', exact: true }).click()
  await app.getByText('测试字典条目', { exact: true }).waitFor()
  const dataRequest = requests.find(({ url }) => url.pathname === '/dev-api/system/dict/data/list')
  assert.equal(dataRequest.url.searchParams.get('dictType'), 'test_dictionary')
  assert.equal(requests.some(({ url }) => url.pathname === '/dev-api/system/dict/type/8'), false)

  await navigate(page, '/admin/monitor/job')
  await app.getByRole('button', { name: '日志', exact: true }).click()
  await app.getByText('测试任务日志', { exact: true }).waitFor()
  assert.match(new URL(page.url()).pathname, /job-log\/index\/0$/)
})

test('selecting all role menus includes page and action permissions with linkage disabled', async (t) => {
  const { page } = await fixture(t, { path: '/admin/system/role', intercept: async (route, url) => {
    if (url.pathname !== '/dev-api/system/menu/treeselect') return false
    await route.fulfill({ json: { code: 200, data: [{ id: 58, label: '系统监控', children: [
      { id: 109, label: '在线用户', children: [{ id: 1048, label: '单条强退' }] },
    ] }] } })
    return true
  } })
  await page.locator('.app-main').getByRole('button', { name: '新增', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: '添加角色', exact: true })
  await dialog.getByPlaceholder('请输入角色名称').fill('客服管理员')
  await dialog.getByPlaceholder('请输入权限字符').fill('support')
  await dialog.getByRole('checkbox', { name: '父子联动' }).press('Space')
  await dialog.getByRole('checkbox', { name: '全选/全不选' }).press('Space')
  const submitted = page.waitForRequest((request) => request.method() === 'POST' && new URL(request.url()).pathname === '/dev-api/system/role')
  await dialog.getByRole('button', { name: /确\s*定/ }).click()
  const { menuIds, menuCheckStrictly } = (await submitted).postDataJSON()
  assert.equal(menuCheckStrictly, false)
  assert.deepEqual(menuIds.sort((a, b) => a - b), [58, 109, 1048])
})

test('mobile knowledge base uses a bottom drawer and keeps the rename dialog stable while saving', async (t) => {
  const pending = defer(t)
  const endpoint = '/dev-api/ai/knowledge/admin/documents/2/title'
  const { page, requests } = await fixture(t, { path: '/admin/forum/ai/knowledge', width: 390, theme: 'tech', reduced: true,
    intercept: async (route, url) => {
      if (url.pathname !== endpoint || route.request().method() !== 'PUT') return false
      await pending.wait
      await route.fulfill({ json: { code: 200 } })
      return true
    } })
  try {
    const upload = page.getByRole('button', { name: '上传文档', exact: true })
    await upload.press('Enter')
    const drawer = page.locator('.kb-workbench-drawer.btt[role="dialog"]')
    await drawer.getByRole('button', { name: '关闭', exact: true }).waitFor()
    const rect = await drawer.boundingBox()
    assert.ok(rect && rect.width === 390 && Math.abs(rect.y + rect.height - 844) < 2)
    await page.keyboard.press('Escape')
    await drawer.waitFor({ state: 'hidden' })
    await focused(upload)

    const actions = page.getByRole('button', { name: '验收文档 2的更多操作', exact: true })
    await actions.press('Enter')
    await page.getByRole('menuitem', { name: '改名', exact: true }).click()
    const rename = page.getByRole('dialog', { name: '修改标题', exact: true })
    const title = rename.getByRole('textbox', { name: '文档标题', exact: true })
    await title.waitFor()
    await title.fill('')
    const save = rename.getByRole('button', { name: '保存', exact: true })
    await save.click()
    await rename.getByText('标题不能为空', { exact: true }).waitFor()
    await focused(title)

    await title.fill('验收修改标题')
    const attempt = page.waitForRequest((request) => request.method() === 'PUT' && new URL(request.url()).pathname === endpoint)
    await title.press('Enter')
    await attempt
    await rename.getByRole('button', { name: '取消', exact: true }).locator('xpath=self::*[@disabled]').waitFor()
    await page.keyboard.press('Escape')
    assert.equal(await rename.isVisible(), true)
    assert.equal(await title.isDisabled(), true)
    const saves = () => requests.filter(({ method, url }) => method === 'PUT' && url.pathname === endpoint)
    assert.equal(saves().length, 1)
    assert.equal(saves()[0].body.title, '验收修改标题')
    pending.release()
    await rename.waitFor({ state: 'hidden' })
    await focused(actions)
    assert.equal(saves().length, 1)
  } finally {
    pending.release()
  }
})

test('overview values expose only their final number and honor reduced motion', async (t) => {
  const path = '/admin/index'
  const { page } = await fixture(t, { path, sampleOverview: true })
  const value = page.locator('.admin-overview-number[data-value="42"]')
  await value.waitFor()
  assert.equal(await value.locator('.admin-overview-number__current').getAttribute('aria-hidden'), 'true')
  assert.equal(await value.locator('.admin-overview-number__final').textContent(), '42')
  await page.waitForFunction(() => window.overviewSamples.at(-1)?.value === '42')
  const samples = await page.evaluate(() => window.overviewSamples)
  assert.equal(samples[0].value, '0')
  assert.ok(samples.length >= 3)
  assert.ok(samples.at(-1).time - samples[0].time >= 680)

  const { page: reduced } = await fixture(t, { path, reduced: true, sampleOverview: true, theme: 'tech' })
  await reduced.waitForFunction(() => window.overviewSamples.length > 0)
  assert.deepEqual(await reduced.evaluate(() => window.overviewSamples.map(({ value }) => value)), ['42'])
})

test('seven admin page types render data through their real route and retain Element Plus tables', async (t) => {
  const { page } = await fixture(t)
  const pageErrors = []
  page.on('pageerror', (error) => pageErrors.push(error.message))
  for (const [route, row] of representatives) {
    if (new URL(page.url()).pathname !== route) await navigate(page, route)
    const table = page.locator('.app-main .el-table')
    const target = table.getByText(row, { exact: true })
    try {
      await target.waitFor()
    } catch (error) {
      t.diagnostic(await page.locator('.app-main').evaluate((node) => JSON.stringify({
        path: location.pathname, state: node.querySelector('.admin-table-state')?.dataset.state,
        sample: node.innerText.slice(0, 320),
      })))
      throw error
    }
    const bounds = await table.evaluate((node) => {
      const viewport = document.documentElement.clientWidth
      const { left, right } = node.getBoundingClientRect()
      return { left, right, viewport, scrollWidth: document.documentElement.scrollWidth }
    })
    assert.ok(bounds.left >= 0 && bounds.right <= bounds.viewport + 1 && bounds.scrollWidth <= bounds.viewport + 1,
      `${route}: ${JSON.stringify(bounds)}`)
  }
  assert.deepEqual(pageErrors, [])
})
