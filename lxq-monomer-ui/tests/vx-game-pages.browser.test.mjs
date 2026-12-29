import { maybeShot } from './app-screenshots.mjs'
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

const rooms = {
  mahjong: {
    roomId: 17, status: 'PLAYING', mySeat: 0, currentSeat: 0, myTurn: true,
    deadline: Date.now() + 30_000, turnNo: 3, wallCount: 48,
    myHand: ['1m', '3m', '5m', '8m', '9m', '9m', '9m', '6p', '7p', '1s', '4s', '4s', '5s', 'zhong'],
    seats: [0, 1, 2, 3].map(seatNo => ({ seatNo, userId: 501 + seatNo, nickName: `牌友${seatNo + 1}`, handCount: 13,
      discards: [{tile:'1m'}, {tile:'3s',claimed:true}, {tile:'5p'}, {tile:'9m'}] })),
    myOptions: { canPass: true }
  },
  ddz: {
    roomId: 18, status: 'PLAYING', mySeat: 0, currentSeat: 0, myTurn: true,
    deadline: Date.now() + 30_000, bidScore: 3, multiplier: 6, landlordSeat: 0,
    bottomCards: [53, 31, 8], myHand: [53, 52, 51, 48, 46, 45, 43, 40, 38, 32, 31, 29],
    seats: [0, 1, 2].map(seatNo => ({ seatNo, userId: 501 + seatNo, nickName: `牌友${seatNo + 1}`, cardCount: 12 })),
    lastActions: []
  },
  gomoku: {
    roomId: 19, status: 'PLAYING', myColor: 1, currentTurn: 1, moveCount: 0,
    board: Array.from({ length: 15 }, () => Array(15).fill(0)),
    blackNickName: '黑方', whiteNickName: '白方', blackPlayerId: 501, whitePlayerId: 502
  },
  werewolf: {
    roomId: 23, status: 'PLAYING', phase: 'SEER', dayNo: 2, mySeat: 0, myRole: 'SEER',
    aliveCount: 8, deadline: Date.now() + 30_000,
    seats: Array.from({ length: 8 }, (_, seatNo) => ({ seatNo, userId: 501 + seatNo, nickName: `${seatNo + 1}号`, alive: true })),
    myOptions: { canAct: true, targets: [1, 2, 3] }
  },
  nms: {
    roomId: 45, status: 'PLAYING', phase: 'PLAY', round: 3, mySeat: 0, myTurn: true, myHp: 4,
    seats: [0, 1, 2].map(seatNo => ({ seatNo, userId: 501 + seatNo, nickName: `同事${seatNo + 1}`, alive: true, money: 500 })),
    myHand: [1, 2, 3].map(uid => ({ uid, name: `行动卡${uid}`, type: 'INSTANT' }))
  }
}

test('App 五款游戏房间与战绩统一使用 Veqnix 新页面', async t => {
  const { browser, server, baseUrl } = await startBrowserTestServer('vx-game-pages')
  t.after(async () => { await browser.close(); await server.close() })

  const context = await browser.newContext({
    viewport: { width: 390, height: 844 },
    isMobile: true,
    hasTouch: true,
    reducedMotion: 'reduce',
    userAgent: 'Android YunmenhuApp/1.5.2'
  })
  t.after(() => context.close())
  await installPortalMotionFixtures(context, { baseUrl })

  let socket
  await context.routeWebSocket('**/ws/game', ws => {
    socket = ws
    ws.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
  })
  await context.route('**/screen-api/api/game/**', route => {
    const url = new URL(route.request().url())
    const path = url.pathname
    const response = data => route.fulfill({ json: { code: 200, data } })
    const roomMatch = path.match(/\/rooms\/(\d+)/)
    if (roomMatch) {
      const room = Object.values(rooms).find(item => String(item.roomId) === roomMatch[1])
      return response(room || null)
    }
    if (path.endsWith('/messages')) return response({ records: [] })
    if (path.endsWith('/history')) return response({ records: [{ roomId: 17, myWin: true, myScoreDelta: 8 }] })
    return response([])
  })

  const page = await context.newPage()
  const errors = []
  page.on('pageerror', error => errors.push(error.message))

  for (const [game, room] of Object.entries(rooms)) {
    await page.goto(`${baseUrl}/game/${game}/room/${room.roomId}`, { waitUntil: 'domcontentloaded' })
    await page.locator('.vx-table-root').waitFor({ timeout: 15_000 })
    if (game === 'mahjong') {
      await page.locator('.vx-turn-ring').waitFor()
      assert.ok(await page.locator('.vx-mj-hand').evaluate(el => el.scrollWidth <= el.clientWidth + 1), '常规手机宽度应可完整看到 14 张手牌')
      assert.equal(await page.locator('.vx-river-tile').count(), 12, '四家弃牌应排除已被取走的牌')
    }
    await maybeShot(page,'gm-table-' + game)
    assert.equal(await page.locator('.site-layout:visible').count(), 0, `${game} 不应加载旧门户布局`)
    assert.equal(await page.evaluate(() => document.documentElement.dataset.veqnixLegacy || ''), '')
    assert.equal(await page.evaluate(() => document.documentElement.dataset.veqnixApp), '1')
  }

  await page.goto(`${baseUrl}/game/gomoku/history`, { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-record-page').waitFor({ timeout: 15_000 })
  assert.equal(await page.locator('.site-layout:visible').count(), 0)
  assert.equal(await page.locator('.vx-record-page').getByText('我的战绩').count(), 1)

  await page.goto(`${baseUrl}/game/mahjong/room/17`, { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-table-root').waitFor({ timeout: 15_000 })
  const ddz = rooms.ddz
  await page.goto(`${baseUrl}/game/ddz/room/${ddz.roomId}`, { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-table-root.is-ddz').waitFor({ timeout: 15_000 })
  await page.locator('.vx-ddz-hand .vx-pcard').first().click()
  const play = page.getByRole('button', { name: '出牌', exact: true })
  await play.click()
  assert.equal(await play.isDisabled(), true, 'WebSocket 动作发送后应短暂锁定出牌按钮')
  socket.send(JSON.stringify({ type: 'ddz.state', data: { ...ddz, serverTime: Date.now() } }))
  await page.waitForFunction(() => !document.querySelector('[aria-label="出牌"]') || !document.querySelector('[aria-label="出牌"]').disabled, null, { timeout: 2_000 }).catch(() => {})

  rooms.mahjong.status = 'SETTLED'
  rooms.mahjong.over = { winnerSeat: 0, summary: '自摸结算', scoreDeltas: [8, -8, 0, 0], winnerHand: rooms.mahjong.myHand }
  await page.goto(`${baseUrl}/game/mahjong/room/17`, { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-result-scroll').waitFor({ timeout: 15_000 })
  assert.equal(await page.getByRole('button', { name: '再来一局' }).count(), 1)
  assert.deepEqual(errors, [])
})
