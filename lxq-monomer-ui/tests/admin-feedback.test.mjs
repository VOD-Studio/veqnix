import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { createFeedbackQueue } from '../src/utils/feedback.js'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installAdminMotionFixtures } from './motion-regression-admin.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

function queueFixture() {
  const entries = []
  const timers = new Map()
  let time = 0
  let timerId = 0
  const queue = createFeedbackQueue((type, message, controls) => {
    const entry = { type, message, controls }
    entries.push(entry)
    return {
      close() {
        entry.closed = true
      },
    }
  }, {
    now: () => time,
    setTimer: (callback, delay) => {
      timers.set(++timerId, { callback, at: time + delay })
      return timerId
    },
    clearTimer: id => timers.delete(id),
  })

  function advance(duration) {
    const target = time + duration
    while (timers.size) {
      const [id, next] = [...timers].sort((a, b) => a[1].at - b[1].at)[0]
      if (next.at > target) break
      time = next.at
      timers.delete(id)
      next.callback()
    }
    time = target
  }

  return { queue, entries, advance, timers }
}

test('the fourth message evicts the oldest and closeAll cancels every timer', () => {
  const { queue, entries, advance, timers } = queueFixture()
  for (const message of ['一', '二', '三', '四']) queue.show('success', message)
  assert.equal(entries[0].closed, true)
  assert.deepEqual(entries.filter(entry => !entry.closed).map(entry => entry.message), ['二', '三', '四'])
  queue.closeAll()
  assert.ok(entries.every(entry => entry.closed))
  assert.equal(timers.size, 0)
  advance(5000)
  queue.show('success', '四')
  assert.equal(entries.length, 5)
})

test('同类同文案复用活跃提示，重复触发刷新计时且保留悬停暂停', () => {
  const { queue, entries, advance, timers } = queueFixture()
  const first = queue.show('error', '麦克风被占用')
  advance(4800)
  assert.equal(queue.show('error', '麦克风被占用'), first)
  assert.equal(timers.size, 1)
  advance(5000)
  assert.equal(entries[0].closed, undefined)
  entries[0].controls.pause('hover')
  assert.equal(queue.show('error', '麦克风被占用'), first)
  advance(6000)
  assert.equal(timers.size, 0)
  entries[0].controls.resume('hover')
  advance(5199)
  assert.equal(entries.length, 1)
  assert.equal(entries[0].closed, undefined)
  advance(1)
  assert.equal(entries[0].closed, true)
  assert.notEqual(queue.show('error', '麦克风被占用'), first)
})

test('不同语义不互相吞掉，长文延长阅读时间，明确要求常驻的提示手动关闭', () => {
  const { queue, entries, timers, advance } = queueFixture()
  queue.show('success', '更新记录')
  queue.show('error', '更新记录')
  const persistent = queue.show('info', '请保留', 0)
  assert.equal(entries.length, 3)
  assert.equal(timers.size, 2)
  advance(2400)
  assert.equal(entries[0].closed, true)
  assert.equal(entries[1].closed, undefined)
  advance(2800)
  assert.equal(entries[1].closed, true)
  queue.show('error', '长'.repeat(200))
  advance(9999)
  assert.equal(entries[3].closed, undefined)
  advance(1)
  assert.equal(entries[3].closed, true)
  assert.equal(entries[2].closed, undefined)
  persistent.close()
  assert.equal(entries[2].closed, true)
})

test('hover and focus independently suspend the remaining lifetime', () => {
  const { queue, entries, advance, timers } = queueFixture()
  queue.show('warning', '等待操作')
  const [toast] = entries
  advance(1200)
  toast.controls.pause('hover')
  toast.controls.pause('focus')
  advance(5000)
  toast.controls.resume('hover')
  assert.equal(timers.size, 0)
  assert.equal(toast.closed, undefined)
  toast.controls.resume('focus')
  advance(2799)
  assert.equal(toast.closed, undefined)
  advance(1)
  assert.equal(toast.closed, true)
})

let run
before(async () => { run = await startBrowserTestServer('admin-feedback') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function openAdmin(t, route, { notices } = {}) {
  const viewport = route === 'config' ? { width: 390, height: 844 } : { width: 1440, height: 900 }
  const page = await run.browser.newPage({ viewport })
  t.after(() => page.close())
  await installAdminMotionFixtures(page.context())
  if (notices) {
    await page.route('**/system/notice/listTop', request => request.fulfill({ json: {
      code: 200, data: notices, unreadCount: notices.length,
    } }))
  }
  await page.route('**/dev-api/system/menu/getRouters', request => request.fulfill({ json: {
    code: 200, data: [{ name: 'System', path: '/system', component: 'Layout', children: [
      { name: 'User', path: 'user', component: 'system/user/index', meta: { title: '用户管理' } },
      { name: 'Config', path: 'config', component: 'system/config/index', meta: { title: '参数设置' } },
      { name: 'Logininfor', path: 'logininfor', component: 'system/logininfor/index', meta: { title: '登录日志' } },
    ] }],
  } }))
  if (route === 'logininfor') {
    await page.route('**/dev-api/system/logininfor/list*', request => request.fulfill({ json: {
      code: 200, rows: [{ infoId: 675, userName: 'arhant', status: '1', msg: '密码输入错误' }], total: 1,
    } }))
  }
  await page.goto(`${run.baseUrl}/admin/system/${route}`, { waitUntil: 'commit' })
  await page.getByRole('button', { name: route === 'logininfor' ? '解锁' : '新增' }).first().waitFor()
  return page
}

async function assertCentered(locator) {
  const box = await locator.boundingBox()
  const { width, height } = locator.page().viewportSize()
  assert.ok(box && Math.abs(box.x + box.width / 2 - width / 2) < 2 &&
    Math.abs(box.y + box.height / 2 - height / 2) < 2, JSON.stringify(box))
}

async function unlockAccount(page) {
  await page.getByRole('row').filter({ hasText: 'arhant' }).locator('.el-checkbox').click()
  await page.getByRole('button', { name: '解锁' }).click()
  await page.locator('.el-message-box').getByRole('button', { name: /确\s*定/ }).click()
}

test('登录日志解锁后，结果显示在整个屏幕中央', async t => {
  const page = await openAdmin(t, 'logininfor')
  await unlockAccount(page)
  const result = page.getByText('用户 arhant 已解锁', { exact: true })
  await result.waitFor({ timeout: 4000 })
  await page.waitForTimeout(320)
  await assertCentered(result.locator('..'))
})

test('登录日志解锁被拒绝时只显示一条居中错误，保留接口原因', async t => {
  const page = await openAdmin(t, 'logininfor')
  await page.route('**/dev-api/system/logininfor/unlock/arhant', route => route.fulfill({
    json: { code: 422, msg: '账号状态已改变，请刷新后重试' },
  }))
  await unlockAccount(page)
  const stack = page.getByRole('region', { name: '操作提示' })
  await stack.getByRole('alert').waitFor({ timeout: 4000 })
  await page.waitForTimeout(320)
  assert.deepEqual(await stack.locator('[data-feedback-id]').allTextContents(), ['账号状态已改变，请刷新后重试'])
  await assertCentered(stack)
  await stack.getByRole('button', { name: '关闭提示' }).click()
  await stack.getByRole('alert').waitFor({ state: 'detached' })
})

test('后台全部已读请求被拒时保留角标，重试成功后再清除', async t => {
  const page = await openAdmin(t, 'user', { notices: [{ noticeId: 3, noticeTitle: '公告示例', isRead: false }] })
  await page.route('**/system/notice/markReadAll*', route => route.fulfill({ json: {
    code: 422, msg: '更新未读状态失败',
  } }), { times: 1 })
  const bell = page.getByRole('button', { name: '消息通知', exact: true })
  const badge = bell.locator('.notice-badge')
  await badge.waitFor({ timeout: 5000 })
  await bell.click()
  const all = page.getByRole('button', { name: '全部已读' })
  await all.click()
  const stack = page.getByRole('region', { name: '操作提示' })
  await stack.getByText('更新未读状态失败').waitFor({ timeout: 4000 })
  assert.equal(await badge.textContent(), '1')
  assert.equal(await stack.getByRole('status').count(), 0)
  await page.waitForTimeout(1100)
  await all.click()
  await stack.getByText('公告已全部标为已读').waitFor({ timeout: 4000 })
  assert.equal(await badge.count(), 0)
})

test('手机发帖弹窗内的长错误可读、可关闭，切换视口与退出弹窗仍然居中', async t => {
  const context = await run.browser.newContext({ viewport: { width: 320, height: 640 }, reducedMotion: 'reduce', hasTouch: true })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  const page = await context.newPage()
  await page.goto(`${run.baseUrl}/forum`, { waitUntil: 'commit' })
  await page.getByRole('button', { name: '发布新帖' }).click()
  const dialog = page.getByRole('dialog', { name: '发布新帖' })
  await dialog.waitFor()
  const closeDialog = dialog.getByRole('button', { name: '关闭', exact: true })
  await closeDialog.focus()
  assert.ok(await page.evaluate(async () => {
    const { copyTextWithSelection } = await import('/src/utils/clipboard.js')
    // 验证受限剪贴板的选区回退，不接触系统剪贴板。
    const focused = document.activeElement
    document.execCommand = command => command === 'copy' && document.activeElement.matches('dialog:modal textarea')
    try { return copyTextWithSelection('示例') && document.activeElement === focused }
    finally { delete document.execCommand }
  }))
  const message = '附件上传失败，请检查文件。<b>原文</b>\n' + 'x'.repeat(500)
  await page.evaluate(async message => {
    const { default: feedback } = await import('/src/utils/feedback.js')
    feedback.error(message, 0)
  }, message)
  const stack = page.getByRole('region', { name: '操作提示' })
  const alert = stack.getByRole('alert')
  await dialog.getByRole('alert').filter({ hasText: '附件上传失败' }).waitFor({ timeout: 4000 })
  assert.equal(await closeDialog.evaluate(el => el === document.activeElement), true)
  assert.equal(await alert.textContent(), message)
  assert.ok(await alert.evaluate(el => el.scrollHeight > el.clientHeight && el.scrollWidth <= el.clientWidth))
  await assertCentered(stack)
  assert.ok(await stack.evaluate(el => el.contains(document.elementFromPoint(innerWidth / 2, innerHeight / 2))))
  await page.keyboard.press('Shift+Tab')
  const dismiss = stack.getByRole('button', { name: '关闭提示' })
  assert.ok(await dismiss.evaluate(el => el === document.activeElement))
  await page.keyboard.press('Escape')
  await alert.waitFor({ state: 'detached' })
  assert.ok(await dialog.isVisible())
  assert.ok(await closeDialog.evaluate(el => el === document.activeElement))
  await page.evaluate(async () => {
    const { default: feedback } = await import('/src/utils/feedback.js')
    feedback.success('草稿已保存', 0)
  })
  await stack.getByRole('status').waitFor()
  await closeDialog.click()
  await dialog.waitFor({ state: 'hidden' })
  await page.locator('body > .feedback-stack').getByRole('status').waitFor({ timeout: 3000 })
  await page.setViewportSize({ width: 640, height: 320 })
  await page.waitForFunction(() => document.querySelector('.feedback-stack').hasAttribute('data-compact'))
  await assertCentered(stack)
  await dismiss.tap()
  await stack.getByRole('status').waitFor({ state: 'detached' })
})

test('模拟软键盘缩小并移动可见区域，分帧替换提示仍只显示三条', async t => {
  const page = await openAdmin(t, 'config')
  await page.evaluate(async () => {
    const { default: feedback } = await import('/src/utils/feedback.js')
    for (const text of ['甲', '乙', '丙']) feedback.info(text, 0)
  })
  const stack = page.getByRole('region', { name: '操作提示' })
  await stack.getByText('丙').waitFor()
  const visible = await page.evaluate(async () => {
    const { default: feedback } = await import('/src/utils/feedback.js')
    Object.defineProperties(visualViewport, { height: { value: 224 }, offsetTop: { value: 112 } })
    visualViewport.dispatchEvent(new Event('resize'))
    feedback.error('丁', 0)
    await new Promise(requestAnimationFrame)
    return [...document.querySelectorAll('.feedback-card')].filter(el => el.getClientRects().length)
      .map(el => el.querySelector('[data-feedback-id]').textContent)
  })
  assert.deepEqual(visible, ['乙', '丙', '丁'])
  const box = await stack.boundingBox()
  assert.ok(box.y >= 112 && box.y + box.height <= 336)
  assert.ok(Math.abs(box.y + box.height / 2 - 224) < 1)
  assert.ok(Math.abs(box.x + box.width / 2 - 195) < 1)
})

test('the real administrator popup maintains three DOM messages and pauses on hover and focus', async t => {
  const page = await openAdmin(t, 'user')
  await page.evaluate(async () => {
    const { default: modal } = await import('/src/plugins/modal.js')
    for (const index of [1, 2, 3, 4]) modal.msgSuccess(`队列验收 ${index}`)
    modal.msgSuccess('队列验收 4')
  })
  const stack = page.getByRole('region', { name: '操作提示' })
  const toasts = stack.locator('[data-tone]')
  assert.deepEqual(await toasts.locator('[data-feedback-id]').allTextContents(), ['队列验收 2', '队列验收 3', '队列验收 4'])
  const pinned = toasts.filter({ hasText: '队列验收 2' })
  await pinned.hover()
  await assertCentered(stack)
  await page.waitForTimeout(3100)
  await toasts.filter({ hasText: '队列验收 4' }).waitFor({ state: 'detached' })
  assert.equal(await pinned.isVisible(), true)
  await pinned.locator('[data-feedback-id]').focus()
  await page.mouse.move(1, 1)
  await page.waitForTimeout(3100)
  assert.equal(await pinned.isVisible(), true)
  await page.getByRole('button', { name: '新增' }).first().focus()
  await pinned.waitFor({ state: 'detached', timeout: 4000 })
})

test('config brings the first invalid field into view and focuses it', async t => {
  const page = await openAdmin(t, 'config')
  await page.getByRole('button', { name: '新增' }).first().click()
  const dialog = page.getByRole('dialog', { name: '添加参数' })
  await dialog.getByRole('button', { name: /确\s*定/ }).click()
  const field = dialog.getByRole('textbox', { name: '参数名称' })
  await page.waitForFunction(element => {
    const bounds = element.getBoundingClientRect()
    return document.activeElement === element && element.closest('.el-form-item.is-error') &&
      bounds.top >= 0 && bounds.bottom <= innerHeight
  }, await field.elementHandle(), { timeout: 5000 })
})

test('all three game halls render the fixture win rate as 60%', async t => {
  const context = await run.browser.newContext({ reducedMotion: 'reduce' })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: run.baseUrl })
  const page = await context.newPage()
  for (const game of ['ddz', 'nms', 'gomoku']) {
    await page.goto(`${run.baseUrl}/game/${game}`, { waitUntil: 'commit' })
    await page.locator('.hall-overview__stats').getByText('60%', { exact: true }).waitFor()
    assert.equal(await page.getByText('6000%', { exact: true }).count(), 0)
  }
})
