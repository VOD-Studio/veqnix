import assert from 'node:assert/strict'
import { setTimeout as delay } from 'node:timers/promises'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const user = { userId: 501, userName: 'release_fixture', nickName: '测试账号', email: 'fixture@example.com', emailVerified: '1' }
const token = 'release-browser-fixture'
const notes = [
  {
    version: '1.0.0',
    releasedAt: '2026-12-09',
    title: '版本发布与更新公告',
    summary: '在个人空间查看每次发布的更新内容。',
    sections: [
      { type: 'feature', title: '新增', items: ['个人空间新增更新日志'] },
      { type: 'fix', title: '修复', items: [] }
    ]
  },
  {
    version: '0.9.0',
    releasedAt: '2026-12-01',
    title: '历史记录测试数据',
    summary: '这是历史列表逻辑的测试数据。',
    sections: [{ type: 'improve', title: '优化', items: ['历史列表可以回看。'] }]
  }
]
const releaseNotesPath = '/screen-api/system/release/notes'
const ackCurrentPath = `${releaseNotesPath}/${notes[0].version}/ack`
const startupDelay = 1400
let run

before(async () => {
  run = await startBrowserTestServer('release-notes')
})

after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

function holdResponse() {
  let release
  const wait = new Promise((resolve) => { release = resolve })
  return { release, wait }
}

async function openFixture(t, {
  signedIn = true, emailVerified = '1', userInfoGate, notesGate, ackGate, failures = 0, releases = notes,
  initiallyFocused = true, otherDialog = false, mobile = false
} = {}) {
  const context = await run.browser.newContext(mobile
    ? { viewport: { width: 375, height: 812 }, reducedMotion: 'reduce', colorScheme: 'dark' }
    : { viewport: { width: 1440, height: 900 } })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (error) => errors.push(error.message))
  page.on('console', (message) => {
    if (message.type() === 'error') errors.push(message.text())
  })
  t.after(async () => {
    userInfoGate?.release()
    notesGate?.release()
    ackGate?.release()
    await context.close()
    assert.deepEqual(errors, [], '页面没有未捕获异常或控制台错误')
  })

  if (signedIn) await context.addCookies([{ name: 'Admin-Token', value: token, url: run.baseUrl }])
  await page.addInitScript(({ initiallyFocused, otherDialog, mobile }) => {
    let visible = true
    let focused = initiallyFocused
    const probe = window.releaseFocusProbe = {
      windowFocus: 0,
      windowOpen: 0,
      releaseModalOpen: 0,
      setForeground(nextVisible, nextFocused) {
        if (visible !== nextVisible) {
          visible = nextVisible
          document.dispatchEvent(new Event('visibilitychange'))
        }
        if (focused !== nextFocused) {
          focused = nextFocused
          window.dispatchEvent(new Event(focused ? 'focus' : 'blur'))
        }
      }
    }
    Object.defineProperty(document, 'visibilityState', { get: () => visible ? 'visible' : 'hidden' })
    Object.defineProperty(document, 'hidden', { get: () => !visible })
    document.hasFocus = () => focused
    const nativeFocus = window.focus
    const nativeOpen = window.open
    const nativeShowModal = HTMLDialogElement.prototype.showModal
    window.focus = (...args) => {
      probe.windowFocus += 1
      return Reflect.apply(nativeFocus, window, args)
    }
    window.open = (...args) => {
      probe.windowOpen += 1
      return Reflect.apply(nativeOpen, window, args)
    }
    HTMLDialogElement.prototype.showModal = function (...args) {
      const title = document.getElementById(this.getAttribute('aria-labelledby'))
      if (title?.textContent.trim() === '版本更新') probe.releaseModalOpen += 1
      return Reflect.apply(nativeShowModal, this, args)
    }
    if (mobile) localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'tech', appearance: 'system' }))
    if (otherDialog) {
      document.addEventListener('DOMContentLoaded', () => {
        const dialog = document.createElement('dialog')
        dialog.setAttribute('aria-label', '测试中的其他弹窗')
        dialog.textContent = '先处理当前弹窗'
        document.body.append(dialog)
        dialog.showModal()
      }, { once: true })
    }
  }, { initiallyFocused, otherDialog, mobile })

  await page.route('https://fonts.googleapis.com/**', (route) =>
    route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/chat', (socket) => {
    socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
  })
  await page.routeWebSocket('**/ws/game', () => {})

  const requests = { account: 0, loads: 0, acknowledgements: [], authorization: [] }
  const read = new Set()
  await page.route(/\/(?:screen-api|dev-api)\//, async (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/code')) return reply({ captchaEnabled: false })
    if (pathname.endsWith('/auth/login')) return reply({ access_token: token })
    if (pathname.endsWith('/getInfo')) {
      requests.account += 1
      await userInfoGate?.wait
      return reply({ user: { ...user, emailVerified }, roles: ['common'], permissions: [] })
    }
    if (pathname.endsWith('/system/user/profile')) return reply(user)
    if (pathname.endsWith('/unread/count')) return reply({ total: 0, conversations: {}, groups: {} })
    if (pathname === releaseNotesPath && request.method() === 'GET') {
      requests.loads += 1
      requests.authorization.push(request.headers().authorization)
      if (requests.loads === 1) await notesGate?.wait
      if (requests.loads <= failures) return route.fulfill({ json: { code: 500, msg: '测试接口暂时不可用' } })
      const items = releases.map((entry) => ({ ...entry, read: read.has(entry.version) }))
      return reply({
        currentVersion: notes[0].version,
        latestVersion: releases[0]?.version ?? 'unknown',
        unreadCount: items.filter((entry) => !entry.read).length,
        notes: items
      })
    }
    const ack = pathname.match(/^\/screen-api\/system\/release\/notes\/([^/]+)\/ack$/)
    if (ack && request.method() === 'POST') {
      const version = decodeURIComponent(ack[1])
      requests.acknowledgements.push(version)
      requests.authorization.push(request.headers().authorization)
      await ackGate?.wait
      const position = releases.findIndex((entry) => entry.version === version)
      if (position === -1) return route.fulfill({ json: { code: 500, msg: '未知版本' } })
      releases.slice(position).forEach((entry) => read.add(entry.version))
      return reply({ unreadCount: releases.length - read.size })
    }
    return reply([])
  })
  return {
    page, requests, read,
    dialog: page.getByRole('dialog', { name: '版本更新', exact: true }),
    go: (path) => page.goto(`${run.baseUrl}${path}`, { waitUntil: 'commit' })
  }
}

function setForeground(page, visible, focused) {
  return page.evaluate(({ visible, focused }) => window.releaseFocusProbe.setForeground(visible, focused), { visible, focused })
}

function readFocusProbe(page) {
  return page.evaluate(() => {
    const { windowFocus, windowOpen, releaseModalOpen } = window.releaseFocusProbe
    return { windowFocus, windowOpen, releaseModalOpen }
  })
}

test('登录等待用户资料，后台与失焦时不打开公告，回到前台后 Esc 确认并跨刷新保持已读', { timeout: 45_000 }, async (t) => {
  const userInfoGate = holdResponse()
  const notesGate = holdResponse()
  const { page, requests, read, dialog, go } = await openFixture(t, { signedIn: false, userInfoGate, notesGate })
  await go('/login')
  await page.getByLabel('登录账号、邮箱或手机号', { exact: true }).fill(user.userName)
  await page.getByLabel('密码', { exact: true }).fill('FixturePass1')
  const accountRequest = page.waitForRequest('**/screen-api/system/user/getInfo')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await accountRequest
  await setForeground(page, false, false)
  await delay(startupDelay)
  assert.equal(requests.loads, 0, '用户资料抵达前不请求公告')

  userInfoGate.release()
  await page.waitForURL(new URL('/', run.baseUrl).href)
  await page.locator('.site-header').waitFor({ state: 'attached' })
  await delay(startupDelay)
  assert.deepEqual(await readFocusProbe(page), { windowFocus: 0, windowOpen: 0, releaseModalOpen: 0 })
  assert.deepEqual(requests.acknowledgements, [])

  await setForeground(page, true, false)
  await delay(startupDelay)
  assert.equal(await dialog.isVisible(), false, '页面可见但未聚焦时仍不弹窗')

  const notesRequested = page.waitForRequest(`**${releaseNotesPath}`)
  await setForeground(page, true, true)
  await notesRequested
  const cdp = await page.context().newCDPSession(page)
  const { windowId } = await cdp.send('Browser.getWindowForTarget')
  await cdp.send('Browser.setWindowBounds', { windowId, bounds: { windowState: 'minimized' } })
  // 无头 Chromium 的窗口状态与页面可见性分开控制。
  await setForeground(page, false, false)
  const notesReceived = page.waitForResponse(`**${releaseNotesPath}`)
  notesGate.release()
  await notesReceived
  await delay(100)
  const { bounds } = await cdp.send('Browser.getWindowBounds', { windowId })
  assert.equal(bounds.windowState, 'minimized')
  assert.deepEqual(await readFocusProbe(page), { windowFocus: 0, windowOpen: 0, releaseModalOpen: 0 })
  assert.deepEqual(requests.acknowledgements, [])

  await cdp.send('Browser.setWindowBounds', { windowId, bounds: { windowState: 'normal' } })
  await setForeground(page, true, true)
  await dialog.getByRole('heading', { name: notes[0].title, exact: true }).waitFor()
  assert.equal(await dialog.getByText('修复', { exact: true }).count(), 0, '空分组不显示')
  assert.deepEqual(await readFocusProbe(page), { windowFocus: 0, windowOpen: 0, releaseModalOpen: 1 })

  const acknowledged = page.waitForResponse(`**${ackCurrentPath}`)
  await page.keyboard.press('Escape')
  await acknowledged
  await dialog.waitFor({ state: 'hidden' })
  assert.deepEqual([...read], notes.map((note) => note.version))
  assert.deepEqual(requests.acknowledgements, [notes[0].version])
  const reloaded = page.waitForResponse(`**${releaseNotesPath}`)
  await page.reload({ waitUntil: 'commit' })
  await reloaded
  assert.equal(await dialog.isVisible(), false)
  assert.ok(requests.authorization.length >= 3)
  assert.ok(requests.authorization.every((header) => header === `Bearer ${token}`))
})

test('其他弹窗优先，375px 下公告操作可见，跳转历史时立即移除已读标记', { timeout: 45_000 }, async (t) => {
  const ackGate = holdResponse()
  const { page, requests, dialog, go } = await openFixture(t, { ackGate, otherDialog: true, mobile: true })
  await go('/')
  const priorDialog = page.getByRole('dialog', { name: '测试中的其他弹窗' })
  await priorDialog.waitFor()
  await page.locator('.site-header').waitFor({ state: 'attached' })
  await delay(startupDelay)
  assert.equal(await priorDialog.isVisible(), true)
  assert.equal(await dialog.isVisible(), false, '活动弹窗正在使用时不打开公告')
  await priorDialog.evaluate((element) => element.close())
  await dialog.waitFor()

  const layout = await dialog.evaluate((element) => {
    const sheet = element.querySelector('.app-modal__sheet')
    const footer = element.querySelector('.app-modal__footer')
    const { left, right, top, bottom } = footer.getBoundingClientRect()
    const styles = getComputedStyle(sheet)
    return {
      footerFits: left >= 0 && right <= innerWidth && top >= 0 && bottom <= innerHeight,
      overflow: document.documentElement.scrollWidth > innerWidth,
      transform: styles.transform,
      translate: styles.translate,
      reducedMotion: matchMedia('(prefers-reduced-motion: reduce)').matches
    }
  })
  assert.deepEqual(layout, { footerFits: true, overflow: false, transform: 'none', translate: 'none', reducedMotion: true })
  assert.equal(await dialog.getByRole('button', { name: '知道了', exact: true }).isVisible(), true)

  const acknowledgement = page.waitForRequest(`**${ackCurrentPath}`)
  await dialog.getByText('查看全部更新', { exact: true }).click()
  await acknowledgement
  await page.waitForURL('**/me?tab=updates')
  await page.getByRole('heading', { name: '更新日志', exact: true }).waitFor()
  await page.getByText(notes[1].title, { exact: true }).waitFor()
  await dialog.waitFor({ state: 'hidden' })
  assert.equal(await page.getByText('当前', { exact: true }).count(), 1)
  assert.equal(await page.getByText('新', { exact: true }).count(), 0)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth), false)
  assert.deepEqual(requests.acknowledgements, [notes[0].version])

  const confirmed = page.waitForResponse(`**${ackCurrentPath}`)
  ackGate.release()
  await confirmed
  for (const [tabName, query, heading] of [
    ['个人资料', 'profile', '个人资料'],
    ['账户安全', 'security', '登录方式'],
    ['我的服务', 'services', '你的常用功能'],
    ['更新日志', 'updates', '更新日志']
  ]) {
    await page.getByRole('button', { name: '返回我的' }).click()
    await page.getByRole('button', { name: tabName, exact: true }).click()
    await page.waitForURL(`**/me?tab=${query}`)
    await page.getByRole('heading', { name: heading, exact: true }).waitFor()
  }
  await page.reload({ waitUntil: 'commit' })
  await page.getByRole('heading', { name: '更新日志', exact: true }).waitFor()
  await page.getByText(notes[0].title, { exact: true }).waitFor()
  assert.equal(await page.getByText('新', { exact: true }).count(), 0)
})

test('账户安全表单期间延后自动更新公告', { timeout: 30_000 }, async (t) => {
  const fixture = await openFixture(t)
  await fixture.go('/me?tab=security')
  await fixture.page.getByRole('heading', { name: '登录方式' }).waitFor()
  await delay(startupDelay + 400)
  assert.equal(await fixture.page.locator('#release-notes-dialog[open]').count(), 0)
  await fixture.go('/')
  await fixture.page.locator('#release-notes-dialog[open]').waitFor()
})

test('历史深链保留，接口报错后可重新加载，未读记录带标记', { timeout: 30_000 }, async (t) => {
  const { page, requests, dialog, go } = await openFixture(t, { failures: 1, initiallyFocused: false })
  await go('/me?tab=updates')
  await page.getByRole('heading', { name: '更新日志', exact: true }).waitFor()
  await page.getByRole('button', { name: '重新加载', exact: true }).click()
  await page.getByText(notes[0].title, { exact: true }).waitFor()
  assert.equal(await page.getByRole('button', { name: '更新日志', exact: true }).getAttribute('aria-pressed'), 'true')
  assert.equal(await page.getByText('当前', { exact: true }).count(), 1)
  assert.equal(await page.getByText('新', { exact: true }).count(), 2)
  assert.equal(await dialog.isVisible(), false)
  assert.equal(requests.loads, 2)
})

test('无更新时历史展示空状态，未绑定邮箱的账号仍可查看更新', { timeout: 35_000 }, async (t) => {
  const empty = await openFixture(t, { releases: [] })
  await empty.go('/me?tab=updates')
  await empty.page.getByText('还没有更新记录，下一次发布会出现在这里。', { exact: true }).waitFor()
  assert.equal(await empty.dialog.isVisible(), false)
  assert.ok(empty.requests.loads >= 1)

  const noEmail = await openFixture(t, { emailVerified: '0', initiallyFocused: false })
  await noEmail.go('/me?tab=updates')
  await noEmail.page.getByRole('heading', { name: '更新日志', exact: true }).waitFor()
  await noEmail.page.getByText(notes[0].title, { exact: true }).waitFor()
  assert.ok(noEmail.requests.loads >= 1)
})
