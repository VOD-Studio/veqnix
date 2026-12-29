import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const post = { postId: 31, title: '导航回归测试', content: '测试正文', userId: 7, nickName: '测试访客' }
const identity = {
  user: { userId: 7, userName: 'fixture', nickName: '通知测试账号', emailVerified: '1' },
  roles: [],
  permissions: [],
}

let run
before(async () => { run = await startBrowserTestServer('header-scroll') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function fixture(t, { authenticated = false, ...options } = {}) {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 }, ...options })
  t.after(() => page.close())
  // 此套件验证旧主题的折叠顶栏和滑动指示器。云朵固定顶栏另有宽度矩阵测试。
  await page.addInitScript(() => {
    if (!localStorage.getItem('lxq-portal-appearance:v2')) localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'porcelain', appearance: 'system' }))
  })
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.routeWebSocket('**/ws/**', (socket) => socket.close())
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => {
    const path = new URL(route.request().url()).pathname
    const data = path.endsWith('/getInfo') ? identity
      : path.endsWith('/browse/posts') ? { records: [post], hasMore: false }
        : path.endsWith('/notify/list') ? { records: [], hasMore: false }
          : path.endsWith('/notify/unread/count') ? { total: 0 } : []
    return route.fulfill({ json: { code: 200, data } })
  })
  if (authenticated) {
    await page.context().addCookies([{ name: 'Admin-Token', value: 'header-test', url: run.baseUrl }])
  }
  return page
}

async function open(page, path = '/') {
  await page.goto(`${run.baseUrl}${path}`, { waitUntil: 'commit' })
  await page.locator('header.site-header .site-header__brand').waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
}

async function scroll(page, ...positions) {
  return page.evaluate(async (positions) => {
    for (const top of positions) window.scrollTo({ top, behavior: 'instant' })
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
    return scrollY
  }, positions)
}

function layoutOffset(page) {
  return page.locator('#portal-main').evaluate((main) => main.getBoundingClientRect().top + scrollY)
}

async function waitForOffset(page, selector, matches) {
  await page.waitForFunction(({ selector, matches }) => {
    const { top, bottom } = document.querySelector(selector).getBoundingClientRect()
    if (matches === 'top-hidden') return bottom <= 1
    if (matches === 'dock-hidden') return top >= innerHeight - 1
    if (matches === 'dock-visible') return top < innerHeight && bottom <= innerHeight
    return top >= -1
  }, { selector, matches })
}

async function panelMotion(page, selector) {
  const motion = await page.waitForFunction((selector) => {
    const animation = document.querySelector(selector)?.getAnimations()
      .find((animation) => animation.transitionProperty === 'translate')
    if (animation) return {
      duration: animation.effect.getTiming().duration,
      frames: animation.effect.getKeyframes().map((frame) => frame.translate),
    }
  }, selector)
  return motion.jsonValue()
}

async function waitForHighlight(page, rootSelector, targetSelector, selected = false) {
  await page.waitForFunction(({ rootSelector, targetSelector, selected }) => {
    const root = document.querySelector(rootSelector)
    const target = root?.querySelector(targetSelector)
    const visible = selected ? 'data-sliding-selected-visible' : 'data-sliding-highlight-visible'
    if (!target || !root.hasAttribute(visible)) return false
    const marker = getComputedStyle(root, selected ? '::before' : '::after')
    const { m41: x, m42: y } = new DOMMatrixReadOnly(marker.transform)
    const bounds = target.getBoundingClientRect()
    const frame = root.getBoundingClientRect()
    const left = frame.left + root.clientLeft - root.scrollLeft
    const top = frame.top + root.clientTop - root.scrollTop
    return Math.abs(left + x - bounds.left) < 2 && Math.abs(top + y - bounds.top) < 2
      && Math.abs(parseFloat(marker.width) - bounds.width) < 2
  }, { rootSelector, targetSelector, selected })
}

test('1440px header compacts at 80px and recovers after 6px upward without reflow or a Tab order change', async (t) => {
  const page = await fixture(t)
  await open(page)
  const header = page.locator('header.site-header')
  const offset = await layoutOffset(page)
  const bar = '.site-header__bar'
  assert.equal(await scroll(page, 79), 79)
  assert.notEqual(await header.getAttribute('data-compact'), 'true')
  assert.equal(await scroll(page, 80), 80)
  await waitForOffset(page, bar, 'top-hidden')
  assert.equal(await header.getAttribute('data-compact'), 'true')
  assert.equal(await layoutOffset(page), offset)

  await scroll(page, 120)
  await scroll(page, 117, 120, 118, 120)
  assert.equal(await header.getAttribute('data-compact'), 'true')
  await scroll(page, 115)
  assert.equal(await header.getAttribute('data-compact'), 'true')
  await scroll(page, 114)
  await waitForOffset(page, bar, 'top-visible')
  assert.notEqual(await header.getAttribute('data-compact'), 'true')
  assert.equal(await layoutOffset(page), offset)

  await header.getByRole('link', { name: '返回首页' }).focus()
  for (const name of ['切换工作空间', '首页', '门户论坛', '智能问数']) {
    await page.keyboard.press('Tab')
    const linkOrButton = header.getByRole(name === '切换工作空间' ? 'button' : 'link', { name, exact: true })
    assert.equal(await linkOrButton.evaluate((element) => document.activeElement === element), true, name)
  }
})

for (const [theme, duration] of [['ink', 0.3], ['tech', 0.24]]) {
  test(`${theme} positions the shared desktop indicator immediately and follows the active link after navigation`, async (t) => {
    const page = await fixture(t)
    await page.addInitScript((theme) => {
      localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme, appearance: 'system' }))
      window.navMovements = []
      document.addEventListener('transitionrun', (event) => {
        if (event.target.matches('.site-header__indicator')) window.navMovements.push(event.propertyName)
      })
    }, theme)
    await open(page)
    const indicator = page.locator('.site-header__segmented .site-header__indicator')
    const current = page.locator('.site-header__nav [aria-current="page"]')
    const readGeometry = () => indicator.evaluate((element) => {
      const center = (rect) => rect.x + rect.width / 2
      const active = element.parentElement.querySelector('[aria-current="page"]').getBoundingClientRect()
      const bar = element.getBoundingClientRect()
      return { offset: Math.abs(center(bar) - center(active)), width: bar.width }
    })
    await page.locator('.site-header__segmented[data-animated]').waitFor()
    assert.equal(await current.getAttribute('href'), '/')
    assert.ok((await readGeometry()).offset < 2)
    assert.ok((await readGeometry()).width > 0)
    assert.deepEqual(await page.evaluate(() => window.navMovements), [])
    const timings = await indicator.evaluate((element) => getComputedStyle(element).transitionDuration
      .split(',').map((duration) => parseFloat(duration)))
    assert.ok(timings.includes(duration), `${theme} indicator transition: ${timings.join(', ')}`)

    await page.locator('.site-header__nav a[href="/forum"]').click()
    await page.waitForURL('**/forum')
    await page.waitForFunction(() => window.navMovements.includes('transform'))
    await indicator.evaluate((element) => Promise.allSettled(element.getAnimations().map((animation) => animation.finished)))
    assert.equal(await current.getAttribute('href'), '/forum')
    assert.ok((await readGeometry()).offset < 2)
    await page.setViewportSize({ width: 1024, height: 768 })
    await page.waitForFunction(() => {
      const { x, width } = document.querySelector('.site-header__indicator').getBoundingClientRect()
      const { x: activeX, width: activeWidth } = document.querySelector('.site-header__nav [aria-current="page"]').getBoundingClientRect()
      return Math.abs(x + width / 2 - activeX - activeWidth / 2) < 2
    })

    const more = page.getByRole('button', { name: '更多服务', exact: true })
    await more.click()
    await page.locator('#site-more-services').getByRole('link', { name: '流程查询' }).click()
    await page.waitForURL((url) => url.pathname === '/progress')
    assert.equal(await more.getAttribute('aria-current'), 'true')
    await page.waitForFunction(() => {
      const center = (element) => {
        const { x, width } = element.getBoundingClientRect()
        return x + width / 2
      }
      const indicator = document.querySelector('.site-header__indicator')
      const more = document.querySelector('.site-header__menu-button[aria-current]')
      return more && Math.abs(center(indicator) - center(more)) < 2
    })
  })
}

test('desktop hover moves across links and More while clicking slides the selected background to the new route', async (t) => {
  const page = await fixture(t)
  await open(page)
  const root = '.site-header__center'
  const current = '.site-header__nav-item[aria-current="page"]'
  const home = '.site-header__nav-item[href="/"]'
  const forum = '.site-header__nav-item[href="/forum"]'
  const more = '.site-header__menu-button'
  await waitForHighlight(page, root, current, true)
  await page.locator(home).hover()
  await waitForHighlight(page, root, home)

  const moving = page.waitForFunction(({ root, current, forum }) => {
    const group = document.querySelector(root)
    const left = group.getBoundingClientRect().left + group.clientLeft
    const start = group.querySelector(current).getBoundingClientRect().left - left
    const end = group.querySelector(forum).getBoundingClientRect().left - left
    const x = new DOMMatrixReadOnly(getComputedStyle(group, '::after').transform).m41
    return x > start + 2 && x < end - 2
  }, { root, current, forum })
  await page.locator(forum).hover()
  await moving
  await waitForHighlight(page, root, forum)
  await page.locator(more).hover()
  await waitForHighlight(page, root, more)
  assert.equal(await page.locator(current).getAttribute('href'), '/')
  await waitForHighlight(page, root, home, true)

  await page.mouse.move(4, 180)
  await page.locator(`${root}[data-sliding-highlight-visible]`).waitFor({ state: 'detached' })
  await waitForHighlight(page, root, home, true)

  const selectedMoving = page.waitForFunction(({ root, home, forum }) => {
    const group = document.querySelector(root)
    const left = group.getBoundingClientRect().left + group.clientLeft
    const start = group.querySelector(home).getBoundingClientRect().left - left
    const end = group.querySelector(forum).getBoundingClientRect().left - left
    const x = new DOMMatrixReadOnly(getComputedStyle(group, '::before').transform).m41
    return x > start + 2 && x < end - 2
  }, { root, home, forum })
  await page.locator(forum).click()
  await page.waitForURL('**/forum')
  await selectedMoving
  await waitForHighlight(page, root, forum, true)
  assert.equal(await page.locator(forum).getAttribute('aria-current'), 'page')
})

for (const { theme, enter, enterOffset, leaveOffset } of [
  { theme: 'ink', enter: 220, enterOffset: 6, leaveOffset: 4 },
  { theme: 'porcelain', enter: 180, enterOffset: 4, leaveOffset: 2 },
]) {
  test(`390px dock shows the active route, clears the safe area and avoids the focused field in ${theme}`, async (t) => {
    const page = await fixture(t, { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true })
    await page.addInitScript((theme) => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme, appearance: 'system' })), theme)
    const cdp = await page.context().newCDPSession(page)
    await cdp.send('Emulation.setSafeAreaInsetsOverride', { insets: { bottom: 24, bottomMax: 24 } })
    await open(page)
    const selector = '.site-header__dock'
    const dock = page.locator(selector)
    assert.equal(await dock.locator('[aria-current="page"]').getAttribute('href'), '/')
    await waitForHighlight(page, selector, '[aria-current="page"]', true)
    const dockBottom = await dock.evaluate((element) => innerHeight - element.getBoundingClientRect().bottom)
    const actionBottom = await dock.locator('a').first().evaluate((element) => innerHeight - element.getBoundingClientRect().bottom)
    assert.ok(actionBottom >= 24, `action bottom inset = ${actionBottom}, dock bottom inset = ${dockBottom}`)
    await scroll(page, 220)
    await waitForOffset(page, selector, 'dock-visible')
    assert.equal(await dock.locator('a').count(), 5)
    assert.equal(await dock.locator('button').count(), 0)
    await scroll(page, 210)
    await waitForOffset(page, selector, 'dock-visible')

    await page.getByRole('button', { name: '打开导航' }).tap()
    const phoneMenu = page.locator('#site-more-services')
    await phoneMenu.waitFor()
    assert.equal(await phoneMenu.getAttribute('data-side'), 'top')
    const enterMotion = await panelMotion(page, '#site-more-services')
    assert.equal(enterMotion.duration, enter)
    assert.match(enterMotion.frames[0], new RegExp(` ${enterOffset}px$`))
    await phoneMenu.evaluate((element) => Promise.allSettled(element.getAnimations().map((animation) => animation.finished)))
    await page.keyboard.press('Escape')
    const leaveMotion = await panelMotion(page, '#site-more-services')
    assert.equal(leaveMotion.duration, 160)
    assert.match(leaveMotion.frames.at(-1), new RegExp(` ${leaveOffset}px$`))
    await phoneMenu.waitFor({ state: 'hidden' })
    await dock.getByRole('link', { name: '门户论坛' }).tap()
    await page.waitForURL('**/forum')
    assert.equal(await dock.locator('[aria-current="page"]').getAttribute('href'), '/forum')
    await waitForHighlight(page, selector, '[aria-current="page"]', true)
    const field = page.getByRole('searchbox', { name: '搜索帖子' })
    await field.tap()
    assert.equal(await field.evaluate((element) => document.activeElement === element), true)
    await dock.waitFor({ state: 'hidden' })
    await field.blur()
    await scroll(page, 0)
    await waitForOffset(page, selector, 'dock-visible')

    const more = page.getByRole('button', { name: '打开导航' })
    await more.tap()
    await phoneMenu.getByRole('link', { name: '流程查询' }).tap()
    await page.waitForURL((url) => url.pathname === '/progress')
    assert.equal(await more.getAttribute('aria-current'), 'true')
    assert.equal(await more.evaluate(el => el.classList.contains('is-active')), true)
    assert.equal(await dock.locator('[aria-current="page"]').count(), 0)
  })
}

test('personal center tabs keep their selected position until a new tab is clicked', async (t) => {
  const page = await fixture(t, { authenticated: true })
  await open(page, '/me')
  const selector = '.profile-tabs'
  const tabs = page.getByRole('navigation', { name: '个人中心导航' })
  const security = tabs.getByRole('button', { name: '账户安全', exact: true })
  await security.hover()
  assert.equal(await tabs.getByRole('button', { name: '个人资料', exact: true }).getAttribute('aria-pressed'), 'true')
  await waitForHighlight(page, selector, 'button:first-child', true)

  const moved = page.waitForFunction(() => {
    const root = document.querySelector('.profile-tabs')
    const top = root.getBoundingClientRect().top + root.clientTop
    const start = root.querySelector('button:first-child').getBoundingClientRect().top - top
    const end = root.querySelector('button:nth-child(2)').getBoundingClientRect().top - top
    const y = new DOMMatrixReadOnly(getComputedStyle(root, '::before').transform).m42
    return y > start + 2 && y < end - 2
  })
  await security.click()
  await moved
  await waitForHighlight(page, selector, 'button:nth-child(2)', true)
  assert.equal(await security.getAttribute('aria-pressed'), 'true')
})

test('header panels expose direction, keep inside clicks, and return focus to the trigger when the top layer closes', async (t) => {
  const page = await fixture(t, { authenticated: true, reducedMotion: 'reduce' })
  await open(page)
  for (const [label, id] of [
    ['切换工作空间', 'site-workspaces'],
    ['站内通知', 'site-header-notifications'],
    ['通知测试账号，用户账户菜单', 'site-account'],
  ]) {
    const trigger = page.getByRole('button', { name: label, exact: true })
    await trigger.click()
    const panel = page.locator(`#${id}`)
    await panel.waitFor()
    assert.equal(await panel.getAttribute('data-side'), 'bottom')
    await panel.click({ position: { x: 20, y: 12 } })
    assert.equal(await panel.isVisible(), true)
    const properties = await panel.evaluate((element) => element.getAnimations()
      .map((animation) => animation.transitionProperty).filter(Boolean))
    assert.ok(properties.every((property) => !['transform', 'translate'].includes(property)), properties.join(', '))
    await page.mouse.click(4, 180)
    await panel.waitFor({ state: 'hidden' })
    await page.waitForFunction((element) => document.activeElement === element, await trigger.elementHandle())
  }

  const more = page.getByRole('button', { name: '更多服务', exact: true })
  await more.click()
  const menu = page.locator('#site-more-services')
  await menu.waitFor()
  const appearance = menu.getByRole('button', { name: '外观设置', exact: true })
  await appearance.click()
  const appearancePanel = page.getByRole('region', { name: '外观设置' })
  await appearancePanel.waitFor()
  assert.equal(await appearancePanel.getAttribute('data-side'), 'bottom')
  await page.keyboard.press('Escape')
  await appearancePanel.waitFor({ state: 'hidden' })
  assert.equal(await appearance.evaluate((element) => document.activeElement === element), true)
  assert.equal(await menu.isVisible(), true)

  await page.keyboard.press('Control+k')
  const palette = page.getByRole('dialog', { name: '云笺指令台' })
  await palette.waitFor()
  await page.keyboard.press('Escape')
  await palette.waitFor({ state: 'hidden' })
  assert.equal(await menu.isVisible(), true)
  await page.keyboard.press('Escape')
  await menu.waitFor({ state: 'hidden' })
  assert.equal(await more.evaluate((element) => document.activeElement === element), true)
})

