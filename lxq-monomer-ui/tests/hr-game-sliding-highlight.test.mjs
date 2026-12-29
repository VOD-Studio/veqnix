import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

let run
before(async () => { run = await startBrowserTestServer('hr-game-highlight') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function fixture(t, path) {
  const { browser, baseUrl } = run
  const page = await browser.newPage({ viewport: { width: 1440, height: 960 } })
  t.after(() => page.close())
  await page.context().addCookies([{ name: 'Admin-Token', value: 'highlight-fixture', url: baseUrl }])
  await page.routeWebSocket('**/ws/**', () => {})
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.route('**/screen-api/**', (route) => {
    const { pathname } = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname.endsWith('/getInfo')) return reply({
      user: { userId: 41, nickName: '测试账号', emailVerified: '1' }, roles: ['hr'], permissions: []
    })
    if (pathname.endsWith('/candidates/flows')) return reply({
      records: [{ candidateId: 1, flowId: 11, name: '王一' }, { candidateId: 2, flowId: 12, name: '李二' }], total: 2
    })
    if (pathname.endsWith('/positions/enabled')) return reply([
      { id: 21, name: '前端工程师', category: '技术' }, { id: 22, name: '视觉设计师', category: '设计' }
    ])
    if (pathname.endsWith('/history')) return reply({
      records: Array.from({ length: 2 }, (_, index) => ({
        roomId: index + 1, roomNo: String(index + 1), resultLabel: `测试对局 ${index + 1}`
      })), hasMore: false, total: 2
    })
    return reply([])
  })
  await page.goto(`${baseUrl}${path}`, { waitUntil: 'commit' })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  return page
}

async function waitForHighlight(group, item, pseudo = '::after') {
  const page = group.page()
  const root = await group.elementHandle()
  const target = await item.elementHandle()
  await page.waitForFunction(({ root, target, pseudo }) => {
    const style = getComputedStyle(root, pseudo)
    if (style.transform === 'none' || Number(style.opacity) < .98) return false
    const transform = new DOMMatrixReadOnly(style.transform)
    const rootBounds = root.getBoundingClientRect()
    const rect = target.getBoundingClientRect()
    return Math.abs(rootBounds.left + root.clientLeft - root.scrollLeft + transform.m41 - rect.left) < 1.5
      && Math.abs(rootBounds.top + root.clientTop - root.scrollTop + transform.m42 - rect.top) < 1.5
  }, { root, target, pseudo }, { timeout: 3000 }).catch(async (error) => {
    const state = await page.evaluate(({ root, target, pseudo }) => {
      const style = getComputedStyle(root, pseudo)
      return { root: root.className, target: target.className, transform: style.transform,
        position: [root.getBoundingClientRect().toJSON(), target.getBoundingClientRect().toJSON()],
        opacity: style.opacity }
    }, { root, target, pseudo })
    throw new Error(`高亮底色未对齐 ${JSON.stringify(state)}`, { cause: error })
  })
}

async function assertSlide(group, from, to, { axis = 'x', trigger = 'hover' } = {}) {
  const pseudo = trigger === 'click' ? '::before' : '::after'
  if (trigger === 'click') await to.hover()
  else await from.hover()
  await waitForHighlight(group, from, pseudo)
  const timing = await group.evaluate((root) => {
    const property = '--motion-indicator'
    const original = { value: root.style.getPropertyValue(property), priority: root.style.getPropertyPriority(property) }
    // Let the browser expose the CSS transition even when concurrent suites delay rendering.
    root.style.setProperty(property, '2s')
    return original
  })
  const frameSample = group.evaluate((root, { axis, pseudo }) => new Promise((resolve, reject) => {
    const deadline = performance.now() + 5000
    function frame() {
      const motion = root.getAnimations({ subtree: true }).find((animation) =>
        animation.transitionProperty === 'transform' && animation.effect.target === root &&
        animation.effect.pseudoElement === pseudo)
      if (!motion) {
        if (performance.now() < deadline) requestAnimationFrame(frame)
        else reject(new Error('未找到高亮底色位移动画'))
        return
      }
      const coord = (value) => new DOMMatrixReadOnly(value)[axis === 'x' ? 'm41' : 'm42']
      const [first, last] = motion.effect.getKeyframes()
      motion.pause()
      motion.currentTime = motion.effect.getTiming().duration / 3
      resolve({ start: coord(first.transform), end: coord(last.transform),
        sample: coord(getComputedStyle(root, pseudo).transform) })
      motion.finish()
    }
    frame()
  }), { axis, pseudo })
  try {
    const [{ start, sample, end }] = await Promise.all([frameSample, to[trigger]()])
    assert.ok(sample > Math.min(start, end) && sample < Math.max(start, end), `${start} → ${sample} → ${end}`)
  } finally {
    await group.evaluate((root, { value, priority }) => {
      root.style.setProperty('--motion-indicator', value, priority)
    }, timing)
  }
  await waitForHighlight(group, to, pseudo)
}

test('HR 区域的当前导航、筛选选项和候选人列表共享滑动交互', async (t) => {
  const page = await fixture(t, '/hr/candidates')
  const nav = page.locator('.hr-layout__segmented')
  const current = nav.getByRole('link', { name: '候选人' })
  const positions = nav.getByRole('link', { name: '职位管理' })
  await assertSlide(nav, current, positions, { axis: 'y' })
  assert.equal(await current.getAttribute('aria-current'), 'page')

  const filters = page.getByRole('navigation', { name: '候选人状态筛选' })
  const all = filters.getByRole('button', { name: '全部', exact: true })
  const passed = filters.getByRole('button', { name: '已通过' })
  await assertSlide(filters, all, passed)
  assert.equal(await passed.getAttribute('aria-pressed'), 'false')
  await assertSlide(filters, all, passed, { trigger: 'click' })
  await page.waitForURL((url) => url.searchParams.get('status') === 'FINISHED_PASSED')
  await page.waitForFunction(() => document.querySelector('.candidates__filters [aria-pressed=true]')?.textContent.trim() === '已通过')

  await page.locator('.candidate-card').nth(1).waitFor()
  await page.getByRole('button', { name: '列表', exact: true }).click()
  const list = page.locator('.candidates__list')
  const rows = list.locator('.candidates__row')
  await assertSlide(list, rows.nth(0), rows.nth(1), { axis: 'y' })
  await rows.nth(1).getByRole('button', { name: '查看 李二 详情' }).press('Shift+Tab')
  await waitForHighlight(list, rows.nth(1))
  assert.equal(await rows.nth(1).getByRole('link').evaluate((node) => node.matches(':focus-visible')), true)

  await assertSlide(nav, current, positions, { axis: 'y', trigger: 'click' })
  await page.waitForURL((url) => url.pathname === '/hr/positions')
  assert.equal(await positions.getAttribute('aria-current'), 'page')
  await page.mouse.move(4, 250)
  await waitForHighlight(nav, positions, '::before')
})

test('手机招聘看板保留没有流程状态的候选人，切换列表后岗位筛选仍然有效', async (t) => {
  const page = await fixture(t, '/hr/candidates')
  await page.setViewportSize({ width: 390, height: 844 })
  await page.locator('.candidate-card').nth(1).waitFor()
  assert.equal(await page.locator('.candidate-lane:visible').count(), 1)
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), 390)
  await page.getByRole('searchbox', { name: '意向岗位' }).fill('工程师')
  await page.getByRole('button', { name: '应用筛选' }).click()
  await page.waitForURL((url) => url.searchParams.get('position') === '工程师')
  await page.getByRole('button', { name: '列表', exact: true }).click()
  await page.locator('.candidates__row').nth(1).waitFor()
  assert.equal(await page.getByRole('searchbox', { name: '意向岗位' }).inputValue(), '工程师')
  await page.getByRole('button', { name: '看板', exact: true }).click()
  await page.locator('.candidate-card').nth(1).waitFor()
  assert.equal(new URL(page.url()).searchParams.get('position'), '工程师')
})

test('职位分类点击后保留滑入的新选中项与过滤结果', async (t) => {
  const page = await fixture(t, '/jobs')
  const group = page.getByRole('navigation', { name: '职位类别' })
  const all = group.getByRole('button', { name: '全部' })
  const design = group.getByRole('button', { name: '设计' })
  await assertSlide(group, all, design, { trigger: 'click' })
  assert.equal(await all.getAttribute('aria-pressed'), 'false')
  assert.equal(await design.getAttribute('aria-pressed'), 'true')
  await page.locator('[data-job-id="22"]').waitFor()
  assert.equal(await page.locator('[data-job-id="21"]').count(), 0)
  await page.mouse.move(4, 4)
  await waitForHighlight(group, design, '::before')
})

test('三个游戏大厅的榜单排序滑动并保留选中状态', async (t) => {
  const page = await fixture(t, '/game/gomoku')
  for (const type of ['gomoku', 'ddz', 'nms']) {
    if (type !== 'gomoku') await page.goto(`${run.baseUrl}/game/${type}`, { waitUntil: 'commit' })
    const tabs = page.getByRole('tablist', { name: '排行榜排序方式' })
    const original = tabs.getByRole('tab', { name: '胜率榜' })
    const next = tabs.getByRole('tab', { name: '胜场榜' })
    await assertSlide(tabs, original, next)
    assert.equal(await original.getAttribute('aria-selected'), 'true')
    assert.equal(await next.getAttribute('aria-selected'), 'false')
    await assertSlide(tabs, original, next, { trigger: 'click' })
    assert.equal(await next.getAttribute('aria-selected'), 'true')
    await page.mouse.move(4, 4)
    await waitForHighlight(tabs, next, '::before')
  }

  await page.getByRole('button', { name: '创建房间', exact: true }).first().click()
  const dialog = page.getByRole('dialog', { name: '创建牛马杀房间' })
  const sizes = dialog.locator('.nms-hall__create-modes').first()
  const four = sizes.getByRole('button', { name: '4 人' })
  const five = sizes.getByRole('button', { name: '5 人' })
  await assertSlide(sizes, four, five)
  await assertSlide(sizes, four, five, { trigger: 'click' })
  await page.emulateMedia({ reducedMotion: 'reduce' })
  assert.equal(await sizes.evaluate((root) => getComputedStyle(root, '::before').transitionProperty), 'none')
  await four.click()
  await waitForHighlight(sizes, four, '::before')
})

test('可回放的对局记录在摘要之间滑动，已展开的回放继续可见', async (t) => {
  const page = await fixture(t, '/game/gomoku/history')
  for (const [type, prefix, detail] of [
    ['gomoku', 'game-history', 'detail'], ['ddz', 'ddz-history', 'replay']
  ]) {
    if (type !== 'gomoku') await page.goto(`${run.baseUrl}/game/${type}/history`, { waitUntil: 'commit' })
    const records = page.locator(`.${prefix}__records`)
    const rows = records.locator(`.${prefix}__row`)
    await rows.nth(0).click()
    await records.locator(`.${prefix}__${detail}`).waitFor()
    await assertSlide(records, rows.nth(0), rows.nth(1), { axis: 'y' })
    assert.equal(await rows.nth(0).getAttribute('aria-expanded'), 'true')
    assert.equal(await rows.nth(1).getAttribute('aria-expanded'), 'false')
    assert.equal(await records.locator(`.${prefix}__${detail}`).isVisible(), true)
    await assertSlide(records, rows.nth(0), rows.nth(1), { axis: 'y', trigger: 'click' })
    assert.equal(await rows.nth(1).getAttribute('aria-expanded'), 'true')
  }
})

test('高亮几何包含内部滚动容器的滚动距离与定位祖先的边框', async (t) => {
  const page = await run.browser.newPage()
  t.after(() => page.close())
  await page.route('**/nested-highlight-fixture', (route) => route.fulfill({
    contentType: 'text/html',
    body: `<!doctype html>
      <div id="group" style="width:260px;border:2px solid;padding:6px">
        <div id="scroller" style="height:100px;overflow:auto;border:3px solid">
          <div style="position:relative;height:220px;border:4px solid;padding:40px 11px">
            <button id="current">当前项</button>
          </div>
        </div>
      </div>`
  }))
  await page.goto(`${run.baseUrl}/nested-highlight-fixture`)
  await page.evaluate(async () => {
    const { mountSlidingHighlight } = await import('/src/shared/motion/slidingHighlight.js')
    mountSlidingHighlight(document.getElementById('group'), { items: 'button', active: '#current' })
  })
  const group = page.locator('#group')
  const item = page.locator('#current')
  await waitForHighlight(group, item)
  const scroll = page.locator('#scroller')
  assert.equal(await scroll.evaluate((element) => getComputedStyle(element).position), 'static')
  await scroll.evaluate((element) => { element.scrollTop = 23 })
  await waitForHighlight(group, item)
})
