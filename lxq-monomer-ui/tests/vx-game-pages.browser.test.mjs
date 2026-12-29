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
    phase: 'CLAIM', lastDiscard: { tile: '7m' }, myOptions: { canPass: true, canPeng: true, canMingGang: true, chiStarts: ['5m','6m'] }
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

  const mahjongCommands = []
  const wolfCommands = []
  let socket
  await context.routeWebSocket('**/ws/game', ws => {
    socket = ws
    ws.onMessage(raw => {
      const frame = JSON.parse(String(raw))
      if (frame.type === 'mahjong_action') mahjongCommands.push(frame.data)
      if (frame.type === 'werewolf_action') wolfCommands.push(frame.data)
    })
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
      assert.equal(await page.locator('.vx-mj-hand button').first().isDisabled(), true)
      const checkAction = async (name, payload, state) => {
        const count = mahjongCommands.length
        await page.getByRole('button', { name, exact: true }).tap()
        for (let i = 0; i < 40 && mahjongCommands.length === count; i++) await page.waitForTimeout(25)
        assert.deepEqual(mahjongCommands[count], { roomId: 17, ...payload })
        socket.send(JSON.stringify({ type: 'mahjong.state', data: { ...state, serverTime: Date.now() } }))
      }
      for (const [name, payload] of [
        ['吃 567万', { action: 'CHI', tile: '5m' }],
        ['吃 678万', { action: 'CHI', tile: '6m' }],
        ['杠', { action: 'GANG', tile: '7m', gangKind: 'MING_GANG' }],
        ['碰', { action: 'PENG', tile: '7m' }],
        ['过', { action: 'PASS' }]
      ]) await checkAction(name, payload, room)
      const draw = { ...room, phase: 'DISCARD', myOptions: { anGang: ['9m'], buGang: ['4s'], mustDiscard: true } }
      socket.send(JSON.stringify({ type: 'mahjong.state', data: draw }))
      await page.getByRole('button', { name: '暗杠9万' }).waitFor()
      assert.equal(await page.locator('.vx-mj-hand button').last().isDisabled(), true, '红中不可打')
      assert.equal(await page.locator('.vx-mj-hand button').first().isEnabled(), true)
      await checkAction('暗杠9万', { action: 'GANG', tile: '9m', gangKind: 'AN_GANG' }, draw)
      await checkAction('补杠4条', { action: 'GANG', tile: '4s', gangKind: 'BU_GANG' }, room)
      await page.getByRole('button', { name: '碰', exact: true }).waitFor()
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

  const baseRoom = rooms.werewolf
  for (const [phase, actions, choice, label, expected] of [
    ['WITCH',['WITCH_SAVE','WITCH_POISON','WITCH_SKIP'],2,'使用毒药 · 3 号','WITCH_POISON'],
    ['WITCH',['WITCH_SAVE','WITCH_SKIP'],null,'使用解药','WITCH_SAVE'],
    ['WITCH',['WITCH_SKIP'],null,'今晚不用药','WITCH_SKIP'],
    ['VOTE',['VOTE'],null,'弃票','VOTE_ABSTAIN'],
    ['SHOT',['HUNTER_SHOT'],1,'开枪带走2 号','HUNTER_SHOT'],
    ['SEER',['SEER_CHECK'],null,'跳过查验','SEER_SKIP'],
    ['GUARD',['GUARD'],null,'今晚空守','GUARD'],
    ['WOLF',['WOLF_KILL','WOLF_CHAT'],null,'发送给同伴','WOLF_CHAT']
  ]) {
    rooms.werewolf = {...baseRoom, phase, myOptions:{canAct:true, actions, targets:[1,2,3]}}
    await page.goto(baseUrl + '/game/werewolf/room/23',{waitUntil:'domcontentloaded'})
    const seats = page.locator('.vx-wolf-seat')
    await seats.first().waitFor()
    assert.equal(await seats.first().isDisabled(), true)
    if (choice != null) await seats.nth(choice).click()
    if (expected === 'WOLF_CHAT') await page.getByPlaceholder('狼频道发言（仅同伴可见）').fill('等第二轮')
    const count = wolfCommands.length
    await page.getByRole('button',{name:label, exact:true}).click()
    for (let i=0; i<50 && wolfCommands.length===count; i++) await new Promise(resolve=>setTimeout(resolve,20))
    assert.equal(wolfCommands.length,count+1)
    assert.deepEqual(wolfCommands.at(-1),{roomId:23, action:expected, ...(choice == null ? {} : {target:choice}),
      ...(expected === 'WOLF_CHAT' ? {text:'等第二轮'} : {})})
  }
  rooms.werewolf = baseRoom
  rooms.mahjong.status = 'SETTLED'
  rooms.mahjong.over = { winnerSeat: 0, summary: '自摸结算', scoreDeltas: [8, -8, 0, 0], winnerHand: rooms.mahjong.myHand }
  await page.goto(`${baseUrl}/game/mahjong/room/17`, { waitUntil: 'domcontentloaded' })
  await page.locator('.vx-result-scroll').waitFor({ timeout: 15_000 })
  assert.equal(await page.getByRole('button', { name: '再来一局' }).count(), 1)
  assert.deepEqual(errors, [])
})
