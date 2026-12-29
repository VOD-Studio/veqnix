import { measure, measureLabelBackdrop } from './rendered-contrast.mjs'
import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installAdminMotionFixtures } from './motion-regression-admin.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

let server
before(async () => { server = await startBrowserTestServer('porcelain-game') })
after(async () => {
  await server?.browser.close()
  await server?.server.close()
})

const room = {
  roomId: 45, roomNo: '45', ownerId: 501, status: 'WAITING', mySeat: 0, playerMode: 4,
  seats: [{ seatNo: 0, userId: 501, nickName: '房主', owner: true, alive: true }],
}
const startedRoom = {
  ...room, status: 'PLAYING', phase: 'PLAY', round: 1, myTurn: true, myHp: 4,
  currentSeat: 0, voteSubmitted: [1],
  seats: [{ ...room.seats[0], inDebt: true }, { seatNo: 1, alive: true, nickName: '同伴', userId: 502 }],
  mySkills: [{ code: 'GU_QUAN', name: '股权激励', description: '支付公账帮助一位玩家。' }],
  myHand: [
    { uid: 10, name: '借刀杀人', type: 'INSTANT', suit: 'SPADE', rank: 1 },
    { uid: 11, name: '延迟卡', type: 'DELAY', suit: 'HEART', rank: 2 },
    { uid: 12, name: '装备卡', type: 'EQUIPMENT', suit: 'CLUB', rank: 3 },
  ],
}

async function openFixture(t, appearance, options = {}, theme = 'porcelain') {
  const context = await server.browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce', ...options })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl: server.baseUrl })
  await context.route('https://fonts.googleapis.com/**', route => route.fulfill({ contentType: 'text/css', body: '' }))
  await context.addInitScript(({ theme, appearance }) => {
    const key = navigator.userAgent.includes('YunmenhuApp') ? 'lxq-portal-appearance:v1' : 'lxq-portal-appearance:v2'
    localStorage.setItem(key, JSON.stringify({ theme, appearance }))
  }, { theme, appearance })
  return context
}

test('游戏战绩、中心和门户之间切换同步网页与 Android 栏色，不改变门户外观偏好', async t => {
  const context = await openFixture(t, 'light', { userAgent: 'Android YunmenhuApp/1.4', viewport: { width: 390, height: 844 } })
  await context.addInitScript(() => {
    localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'cloud', appearance: 'dark' }))
    window.Yunmenhu = { postMessage(raw) {
      const { id, type, color, dark } = JSON.parse(raw)
      if (type === 'theme') window.systemBars = { color, dark }
      this.onmessage({ data: JSON.stringify({ id, type, ok: true, protocol: 1, capabilities: ['theme', 'ready'] }) })
    } }
  })
  const page = await context.newPage()
  await page.goto(server.baseUrl + '/game/ddz/history')
  await page.locator('.vx-record-page').waitFor()
  const colors = () => page.evaluate(async () => {
    await Promise.allSettled(document.body.getAnimations().filter(animation => animation.transitionProperty === 'background-color').map(animation => animation.finished))
    return {
      ...window.systemBars, meta: document.querySelector('meta[name=theme-color]').content,
      body: getComputedStyle(document.body).backgroundColor, appearance: document.documentElement.dataset.appearance,
    }
  })
  const record = await colors()
  await page.locator('.vx-record-page').getByRole('button', { name: '返回', exact: true }).click()
  await page.locator('.vx-games-page').waitFor()
  // App 战绩页和中心均由 Veqnix 渲染，沿用同一套状态栏颜色。
  assert.equal(await page.evaluate(() => document.documentElement.dataset.gameShell || ''), '')
  t.diagnostic(await measure(page, [
    { label: 'App 顶栏', selector: '.vx-games-page .vx-tab-title', minimum: 4.5 },
  ]))
  t.diagnostic('App 导航 ' + await measureLabelBackdrop(page, '.vx-tabbar-wrap .vx-tab-btn.is-active .vx-tab-label', 4.5))
  const portal = await colors()
  assert.deepEqual(record, portal)
  const hexToRgb = hex => `rgb(${parseInt(hex.slice(1, 3), 16)}, ${parseInt(hex.slice(3, 5), 16)}, ${parseInt(hex.slice(5, 7), 16)})`
  assert.match(portal.color, /^#[0-9a-f]{6}$/i)
  assert.equal(portal.meta.toLowerCase(), portal.color.toLowerCase())
  assert.equal(portal.dark, false)
  assert.equal(portal.appearance, 'light')
  assert.equal(portal.body, hexToRgb(portal.color))
  await page.locator('.vx-tabbar-wrap a[href="/"]').click()
  await page.waitForURL(server.baseUrl + '/')
  assert.deepEqual(await colors(), portal)
  assert.deepEqual(
    await page.evaluate(() => ['v1', 'v2'].map(version => JSON.parse(localStorage.getItem('lxq-portal-appearance:' + version)))),
    [{ theme: 'porcelain', appearance: 'light' }, { theme: 'cloud', appearance: 'dark' }],
  )
})

test('手机网页的斗地主战绩使用游戏配色并能返回游戏中心', async t => {
  const context = await openFixture(t, 'light', { viewport: { width: 390, height: 844 } })
  const page = await context.newPage()
  await page.goto(server.baseUrl + '/game/ddz/history')
  await page.locator('.game-archive').waitFor()
  assert.equal(await backgroundOf(page.locator('body')), 'rgb(27, 15, 20)')
  assert.equal(await page.locator('meta[name=theme-color]').getAttribute('content'), '#1b0f14')
  await page.locator('.archive-cover a[href="/game"]').click()
  await page.locator('.game-center').waitFor()
})

test('手机网页的游戏中心使用深色外壳', async t => {
  const context = await openFixture(t, 'light', { viewport: { width: 390, height: 844 } })
  const page = await context.newPage()
  await page.goto(server.baseUrl + '/game')
  const hub = page.locator('.game-center')
  await hub.waitFor()
  assert.equal(await backgroundOf(hub), 'rgb(9, 24, 29)')
  assert.equal(await page.locator('meta[name=theme-color]').getAttribute('content'), '#09181d')
})

for (const [game, theme, appearance] of [
  ['gomoku', 'porcelain', 'light'], ['ddz', 'porcelain', 'dark'], ['nms', 'ink', 'light'],
  ['mahjong', 'ink', 'dark'], ['werewolf', 'tech', 'light'],
]) {
  test(`${game} 大厅与历史页在 ${theme} ${appearance} 下保持宽屏深底与清晰文字`, async t => {
    const context = await openFixture(t, appearance, { viewport: { width: 2240, height: 960 } }, theme)
    const page = await context.newPage()
    await page.goto(server.baseUrl + '/game/' + game)
    const link = page.locator('.hall-summary a')
    await link.waitFor()
    const surface = await backgroundOf(page.locator('body'))
    assert.equal(await backgroundOf(page.locator('#portal-main')), surface)
    t.diagnostic(await measure(page, [
      { label: '大厅统计', selector: '.hall-overview__stats dt', minimum: 4.5 },
      { label: '顶栏', selector: '.site-header__theme-control', minimum: 3 },
      { label: '页脚', selector: '.site-footer__intro', minimum: 4.5 },
    ]))
    await link.click()
    await page.locator('.game-archive').waitFor()
    assert.equal(await backgroundOf(page.locator('.game-archive')), surface)
    t.diagnostic(await measure(page, [
      { label: '战绩', selector: '.archive-heading h2', minimum: 4.5 },
      { label: '返回大厅', selector: '.archive-cover a', minimum: 4.5 },
    ]))
  })
}

const backgroundOf = locator => locator.evaluate(element => getComputedStyle(element).backgroundColor)

for (const appearance of ['light', 'dark']) {
  const action = 'rgb(245, 213, 150)'
  const hover = 'rgb(255, 230, 178)'
  const surface = 'rgb(23, 38, 66)'
  const badge = 'rgb(65, 54, 45)'
  const equipment = 'rgb(128, 223, 186)'
  test(`porcelain ${appearance} styles the start action and body-level skill and card details`, async t => {
    const context = await openFixture(t, appearance)
    let state = room
    let releaseStart
    const actionPending = new Promise(resolve => { releaseStart = resolve })
    await context.route('**/screen-api/api/game/nms/rooms/45', route => route.fulfill({ json: { code: 200, data: state } }))
    await context.route('**/screen-api/api/game/nms/rooms/45/start', async route => {
      await actionPending
      state = startedRoom
      await route.fulfill({ json: { code: 200, data: state } })
    })
    const page = await context.newPage()
    await page.goto(`${server.baseUrl}/game/nms/room/45`)
    const start = page.getByRole('button', { name: '开始游戏' })
    try {
      await start.waitFor()
      assert.equal(await backgroundOf(start), action)
      await page.keyboard.press('Tab')
      await start.focus()
      assert.equal(await start.evaluate(node => node.matches(':focus-visible')), true)
      await start.hover()
      await page.waitForFunction(({ node, color }) => node.matches(':hover') && getComputedStyle(node).backgroundColor === color,
        { node: await start.elementHandle(), color: hover }, { timeout: 3000 })
      await page.mouse.down()
      assert.equal(await start.evaluate(node => node.matches(':active')), true)
      assert.equal(await backgroundOf(start), hover)
      await page.mouse.up()
      await page.waitForFunction(() => Array.from(document.querySelectorAll('button')).some(
        button => button.textContent.trim() === '开始游戏' && button.disabled,
      ))
    } finally {
      releaseStart()
    }

    await page.locator('.nms-room__turn-pill').waitFor()
    t.diagnostic(await measure(page, [
      { label: '行动', selector: '.nms-room__turn-pill', minimum: 4.5 },
      { label: '投票', selector: '.nms-room__voted', minimum: 4.5 },
      { label: '负债', selector: '.nms-room__debt', minimum: 4.5 },
      { label: '技能', selector: '.nms-room__myskills i', minimum: 4.5 },
    ]))
    await page.getByText('股权激励', { exact: true }).hover()
    const skillDetails = page.locator('body > .nms-room__skill-pop')
    await skillDetails.waitFor()
    assert.equal(await backgroundOf(skillDetails), surface)
    assert.equal(await skillDetails.evaluate(node => getComputedStyle(node).backgroundImage), 'none')
    assert.equal(await backgroundOf(skillDetails.locator('em')), badge)
    await page.keyboard.press('Escape')
    await skillDetails.waitFor({ state: 'hidden' })

    for (const name of ['借刀杀人', '延迟卡', '装备卡']) {
      await page.getByRole('button', { name: new RegExp(name) }).hover()
      const cardDetails = page.locator('body > .nms-card-pop')
      await cardDetails.getByText(name, { exact: true }).waitFor()
      assert.equal(await backgroundOf(cardDetails), surface)
      const cardBadge = cardDetails.locator('em')
      if (name === '装备卡') {
        assert.equal(await cardBadge.evaluate(node => getComputedStyle(node).color), equipment)
      } else {
        assert.equal(await backgroundOf(cardBadge), badge)
      }
      await page.keyboard.press('Escape')
      await cardDetails.waitFor({ state: 'hidden' })
    }
    await page.setViewportSize({ width: 390, height: 844 })
    await page.locator('.nms-room__side').waitFor({ state: 'hidden' })
    await page.getByRole('button', { name: '聊天', exact: true }).click()
    await page.locator('.nms-room__chat-form input').fill('待发送')
    await page.getByRole('button', { name: '战报' }).click()
    await page.locator('.nms-room__log-list').waitFor()
    await page.locator('.nms-room__side').getByRole('button', { name: '聊天' }).click()
    assert.equal(await page.locator('.nms-room__chat-form input').inputValue(), '待发送')
  })
}

test('porcelain admin renders win rates with the semantic palette', async t => {
  const context = await openFixture(t, 'light')
  await installAdminMotionFixtures(context, { extraSections: [{
    name: 'Forum', path: '/forum', component: 'Layout', meta: { title: '门户管理' }, children: [{
      name: 'Game', path: 'game', component: 'ParentView', meta: { title: '游戏管理' }, children: [{
        name: 'GameStats', path: 'stats', component: 'game/stats/index', meta: { title: '战绩排行' },
      }],
    }],
  }] })
  const records = [0.65, 0.50, 0.30].map((winRate, index) => ({
    rank: index + 1, nickName: `玩家${index + 1}`, gameTypes: 'gomoku', totalGames: 20, winRate,
  }))
  await context.route('**/dev-api/api/game/admin/stats?**', route => route.fulfill({
    json: { code: 200, data: { records, total: records.length } },
  }))
  const page = await context.newPage()
  await page.goto(`${server.baseUrl}/admin/forum/game/stats`)
  const bars = page.locator('.game-stats .el-table__body .el-progress-bar__inner')
  await bars.last().waitFor()
  assert.equal(await bars.count(), 3)
  assert.deepEqual(await bars.evaluateAll(nodes => nodes.map(node => getComputedStyle(node).backgroundColor)), [
    'rgb(53, 102, 77)', 'rgb(115, 87, 246)', 'rgb(105, 103, 119)',
  ])
})
