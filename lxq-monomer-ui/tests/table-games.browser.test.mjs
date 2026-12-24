import { measure } from './rendered-contrast.mjs'
import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

function cardsRoom(mode = 3) {
  const hand = [53, 52, 51, 48, 46, 45, 43, 40, 38, 32, 31, 29, 24, 21, 17, 12, 8, 6, 5, 3]
  return {
    roomId: 18, roomNo: 'D261218602', playerMode: mode, mySeat: 0, myTurn: true, currentSeat: 0,
    status: 'PLAYING', landlordSeat: 0, bidScore: 3, multiplier: 6, deadline: Date.now() + 30000,
    bottomCards: mode === 3 ? [53, 31, 8] : [53, 31, 8, 52, 55, 57, 59, 61],
    myHand: mode === 3 ? hand : hand.concat(Array.from({ length: 13 }, (_, i) => i + 54)),
    seats: ['小满', '竹影', '西风', '小南'].slice(0, mode).map((nickName, seatNo) => ({
      seatNo, userId: 501 + seatNo, nickName, role: seatNo ? 2 : 1, cardCount: seatNo ? 12 : hand.length
    })),
    lastActions: [{ seatNo: 1, pass: true }, { seatNo: 2, cards: [7, 10, 13, 18, 20] }]
  }
}
function chessRoom() {
  const board = Array.from({ length: 15 }, () => Array(15).fill(0))
  const moves = [[7,7],[7,6],[6,7],[8,7],[6,8],[8,6],[5,9],[4,10],[8,8],[6,6],[5,6],[9,9],[6,5],[8,4],[5,7],[4,7],[9,6],[8,5]]
  moves.forEach(([x, y], i) => { board[y][x] = i % 2 + 1 })
  return {
    roomId: 19, roomNo: 'G261218603', status: 'PLAYING', myColor: 1, currentTurn: 1,
    blackPlayerId: 501, whitePlayerId: 502, ownerId: 501, blackNickName: '小满', whiteNickName: '竹影',
    board, moveCount: moves.length, boardSize: 15
  }
}

async function fixture(t, room, game) {
  const { browser, server, baseUrl } = await startBrowserTestServer('rooms-' + game)
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, hasTouch: true, reducedMotion: 'reduce' })
  await installPortalMotionFixtures(context, { baseUrl })
  let socket
  const actions = []
  await context.routeWebSocket('**/ws/game', ws => {
    socket = ws
    ws.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
    ws.onMessage(raw => { const frame = JSON.parse(raw); if (frame.type !== 'heartbeat') actions.push(frame) })
  })
  await context.route('**/screen-api/api/game/**', route => {
    const path = new URL(route.request().url()).pathname
    const ok = data => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/rooms/' + room.roomId)) return ok(room)
    if (path.endsWith('/hint')) return ok({ cards: [53, 52] })
    if (path.endsWith('/messages')) return ok({ records: [{ id: 1, senderId: 502, senderNickName: '竹影', content: '来，切磋一下！' }] })
    if (path.endsWith('/watchers')) return ok([{ userId: 505, nickName: '阿九' }])
    return route.fallback()
  })
  const page = await context.newPage()
  page.setDefaultTimeout(20000)
  const errors = []
  page.on('pageerror', e => errors.push(e.message))
  await page.goto(baseUrl + '/game/' + game + '/room/' + room.roomId, { waitUntil: 'domcontentloaded' })
  await page.locator('.room-status').waitFor()
  const send = (type, data) => socket.send(JSON.stringify({ type, data }))
  return { page, actions, send, errors }
}

test('狼人杀房主能邀请好友，同一夜发言后可继续行动，结算显示身份', async t => {
  const room = {
    roomId: 23, roomNo: 'W23', ownerId: 501, status: 'WAITING', mySeat: 0, version: 0,
    rule: { playerCount: 6 }, seats: [{ seatNo: 0, userId: 501, nickName: '玩家0' }]
  }
  const { page, send, actions, errors } = await fixture(t, room, 'werewolf')
  assert.equal(await page.locator('.site-layout--dock, .site-footer').count(), 0)
  await page.route('**/screen-api/api/im/users?**', route => route.fulfill({ json: { code: 200, data: {
    records: [{ userId: 502, userName: 'friend', nickName: '同伴' }], hasMore: true,
  } } }))
  await page.getByRole('button', { name: '邀请', exact: true }).click()
  const picker = page.getByRole('dialog', { name: '选择对战对手' })
  await picker.getByText('邀请对战 · 狼人杀').waitFor()
  await picker.getByText('同伴', { exact: true }).click()
  await picker.locator('.is-checked .opponent-picker__check').evaluate(async el => {
    await Promise.allSettled(el.getAnimations().map(animation => animation.finished))
  })
  t.diagnostic(await measure(page, [
    { label: '邀请勾选', selector: '.opponent-picker__user.is-checked .opponent-picker__check', minimum: 3 },
    { label: '加载更多', selector: '.opponent-picker__more', minimum: 4.5 },
  ]))
  await picker.getByRole('button', { name: '取消', exact: true }).click()
  Object.assign(room, {
    status: 'PLAYING', phase: 'WOLF', dayNo: 1, myRole: 'WEREWOLF', myCamp: 'WOLF', version: 1, aliveCount: 6,
    seats: Array.from({ length: 6 }, (_, seatNo) => ({ seatNo, userId: 501 + seatNo, alive: true, nickName: `玩家${seatNo}` })),
    myOptions: { canAct: true, actions: ['WOLF_CHAT', 'WOLF_KILL'], targets: [2, 3, 4, 5], wolfChats: [] }
  })
  send('werewolf.state', room)
  await page.locator('.wf-wolfchat input').fill('商量一下')
  await page.locator('.wf-wolfchat button').click()
  const skip = page.getByRole('button', { name: '今晚空刀' })
  assert.ok(await skip.isDisabled())
  room.version++
  room.myOptions.wolfChats.push({ no: 1, seat: 0, text: '商量一下' })
  send('werewolf.state', room)
  await page.locator('.wf-wolfchat__item').waitFor()
  assert.equal(await skip.isDisabled(), false)
  assert.equal(actions.find(f => f.type === 'werewolf_action')?.data.action, 'WOLF_CHAT')
  await page.setViewportSize({ width: 390, height: 844 })
  await page.locator('.werewolf-room__side').waitFor({ state: 'hidden' })
  await page.getByRole('button', { name: '聊天', exact: true }).click()
  await page.locator('.werewolf-room__side .chat-bubble').waitFor()
  await page.mouse.click(5, 380)
  await page.locator('.werewolf-room__side').waitFor({ state: 'hidden' })
  send('werewolf.state', {
    ...room, version: 3, status: 'SETTLED', phase: null, myOptions: null,
    over: { winnerCamp: 'WOLF', winnerCampLabel: '狼人阵营', dayNo: 2, entries: [{ seatNo: 0, role: 'WEREWOLF', winner: true }] }
  })
  await page.locator('.wf-over__seat').getByText('狼人', { exact: true }).waitFor()
  t.diagnostic(await measure(page, [
    { label: '结算角色', selector: '.wf-over__seat em', minimum: 4.5 },
    { label: '再来一局', selector: '.wf-over__acts button.is-primary', minimum: 4.5 },
    { label: '返回大厅', selector: '.wf-over__acts button:last-child', minimum: 4.5 },
  ]))
  assert.deepEqual(errors, [])
})

test('全屏牌桌、竖屏和横屏聊天抽屉尺寸、气泡与发送按钮可读，遮罩可以关闭', async t => {
  const { page } = await fixture(t, cardsRoom(), 'ddz')
  const chat = page.locator('.ddz-room__chat')
  await page.getByRole('button', { name: '放大牌桌' }).click()
  for (const [width, height, expected] of [
    [1600, 900, { x: 1144, y: 164, width: 440, height: 720 }],
    [390, 844, { x: 10, y: 314, width: 370, height: 520 }],
    [844, 390, { x: 476, y: 8, width: 360, height: 374 }],
  ]) {
    await page.setViewportSize({ width, height })
    await page.getByRole('button', { name: '聊天', exact: true }).click()
    await chat.locator('.chat-bubble').first().waitFor()
    assert.deepEqual(await chat.boundingBox(), expected)
    assert.equal(await chat.locator('textarea').evaluate(el => el.offsetHeight), height < 550 ? 38 : 40)
    assert.equal(await chat.locator('.chat-bubble').first().evaluate(el => getComputedStyle(el).fontSize), '14px')
    t.diagnostic(await measure(page, [
      { label: '全屏标题', selector: '.match-bar h1', minimum: 4.5 },
      { label: '聊天正文', selector: '.ddz-room__chat .chat-bubble', minimum: 7 },
      { label: '昵称', selector: '.ddz-room__chat small', minimum: 4.5 },
      { label: '发送禁用态', selector: '.ddz-room__chat-form button:disabled', minimum: 4.5 },
    ]))
    await page.mouse.click(4, height / 2)
    await chat.waitFor({ state: 'hidden' })
  }
})

test('斗地主手牌可选、提示与出牌，四人局手牌无需横滚', async t => {
  const room = cardsRoom()
  const { page, actions, send, errors } = await fixture(t, room, 'ddz')
  const rack = page.locator('.ddz-room__hand')
  const cards = rack.locator('.ddz-cards__card')
  assert.equal(await cards.count(), 20)
  assert.ok((await cards.first().boundingBox()).height >= 110)
  await cards.last().click()
  assert.equal(await rack.locator('.is-selected').count(), 1)
  await page.locator('.ddz-room__acts .is-hint').click()
  await rack.locator('.is-selected').nth(1).waitFor()
  await page.locator('.ddz-room__acts .is-play').click()
  Object.assign(room, cardsRoom(4))
  send('ddz.state', room)
  await cards.nth(32).waitFor()
  await page.locator('.ddz-room__acts .is-pass').dblclick()
  assert.equal(await page.locator('.ddz-room__acts .is-pass').isDisabled(), true, '等待过牌确认')
  send('ddz.state', { ...room, serverTime: Date.now() })
  await page.waitForTimeout(90)
  assert.equal(await page.locator('.ddz-room__acts .is-pass').isDisabled(), true, '同回合快照不解锁')
  assert.equal(actions.filter(f => f.data?.action === 'pass').length, 1)
  send('move.rejected', { roomId: 18, message: '操作未生效，请重试' })
  await page.waitForFunction(() => !document.querySelector('.ddz-room__acts .is-pass').disabled)
  assert.deepEqual(actions.find(f => f.type === 'ddz_action')?.data, { action: 'play', cards: [53, 52], roomId: 18 })
  for (const [width, height] of [[1280,720], [390,844], [844,390], [568,320]]) {
    await page.setViewportSize({ width, height })
    await page.waitForFunction(() => {
      const area = document.querySelector('.table-room__body').getBoundingClientRect()
      return area.bottom <= innerHeight && area.width > innerWidth * .85 && area.width <= innerWidth
    })
    // 切换横屏时，外层先响应 CSS，随后 Vue 才移除聊天列并重新排牌。
    await page.waitForFunction(() => {
      const table = document.querySelector('.ddz-room__table').getBoundingClientRect()
      return table.width >= innerWidth * (innerWidth > 1050 ? .66 : .93) && table.width <= innerWidth
    })
    await (await rack.elementHandle()).waitForElementState('stable')
    assert.ok(await rack.evaluate(el => el.scrollWidth <= el.clientWidth + 1), '手牌无需横滚 ' + width)
    const box = await cards.last().boundingBox()
    const acts = await page.locator('.ddz-room__acts').boundingBox()
    const topPlay = await page.locator('.ddz-room__play.is-top').boundingBox()
    assert.ok(topPlay.y + topPlay.height <= acts.y, '对家出牌不与操作按钮重叠')
    assert.ok(box.y + box.height <= height && box.x + box.width <= width)
  }
  Object.assign(room, { status: 'BIDDING', bids: [{ seatNo: 1, score: 2 }], bottomCards: [] })
  send('ddz.state', room)
  await page.getByRole('button', { name: '3 分' }).waitFor()
  assert.equal(await page.locator('.ddz-room__acts button').count(), 2)
  assert.deepEqual(errors, [])
})

test('五子棋自适应放大，落子等待服务端确认，已占点不能重复提交', async t => {
  const { page, actions, send, errors } = await fixture(t, chessRoom(), 'gomoku')
  const board = page.getByRole('grid')
  const cells = board.getByRole('gridcell')
  assert.equal(await cells.count(), 225)
  const normal = await board.boundingBox()
  assert.ok(normal.width > 660)
  await page.getByRole('button', { name: '放大棋盘' }).click()
  await page.waitForFunction(width => document.querySelector('.gomoku-board').getBoundingClientRect().width > width, normal.width)
  await page.keyboard.press('Escape')
  await page.getByRole('button', { name: /观战/ }).click()
  await page.getByText('阿九').waitFor()
  await page.getByRole('button', { name: '对局频道' }).click()
  await page.locator('.game-room__chat-input textarea').waitFor()
  await page.getByRole('button', { name: '聊天' }).click()
  await page.getByRole('button', { name: '放大棋盘' }).click()
  await page.keyboard.press('Escape')
  assert.equal(await page.locator('.game-room__chat').count(), 0)
  assert.equal(await cells.nth(112).isDisabled(), true)
  await cells.nth(9 * 15 + 7).click()
  assert.equal(await cells.nth(143).isDisabled(), true, '确认前不能再下第二手')
  assert.equal(await board.locator('.gomoku-board__stone').count(), 18)
  send('move.made', { roomId: 19, moveCount: 19, move: { x: 7, y: 9, color: 1 }, currentTurn: 2 })
  await cells.nth(142).locator('.gomoku-board__last').waitFor()
  assert.deepEqual(actions.find(f => f.type === 'game_move')?.data, { roomId: 19, x: 7, y: 9 })
  assert.equal(await cells.first().isDisabled(), true)
  for (const [width, height] of [[1200,800], [390,844], [844,390]]) {
    await page.setViewportSize({ width, height })
    await page.waitForFunction(() => {
      const area = document.querySelector('.table-room__body').getBoundingClientRect()
      return area.bottom <= innerHeight && area.width > innerWidth * .85 && area.width <= innerWidth
    })
    await page.waitForFunction(() => {
      const bounds = document.querySelector('.gomoku-board').getBoundingClientRect()
      return bounds.bottom <= innerHeight && bounds.left >= 0 && bounds.right <= innerWidth &&
        bounds.width > Math.min(innerHeight, innerWidth) * .73
    })
    const box = await board.boundingBox()
    assert.ok(Math.abs(box.width - box.height) < 1)
    assert.ok(box.width > Math.min(width, height) * .73)
    assert.ok(box.y + box.height <= height && box.x >= 0 && box.x + box.width <= width, JSON.stringify({box,width,height}))
    if (width < height) {
      await page.getByRole('button', { name: '放大棋盘' }).click()
      await page.waitForFunction(w => document.querySelector('.gomoku-board').getBoundingClientRect().width > w, box.width)
      await page.getByRole('button', { name: '聊天' }).click()
      await page.getByRole('button', { name: '关闭', exact: true }).click()
      await page.getByRole('button', { name: '还原' }).click()
    }
  }
  assert.deepEqual(errors, [])
})

test('斗地主快速跨牌、桌面清选、预选、智能补齐与上滑出牌', async t => {
  const room = { ...cardsRoom(), myTurn: false, currentSeat: 1, myHand: [0,1,4,8,12,16,20,24,28] }
  const { page, actions, send } = await fixture(t, room, 'ddz')
  const rack = page.locator('.ddz-room__hand')
  const cards = rack.locator('button')
  const selected = rack.locator('.is-selected')
  const swipe = async (from, to, up = 0) => {
    const start = await cards.nth(from).boundingBox()
    const end = await cards.nth(to).boundingBox()
    await page.mouse.move(start.x + 8, start.y + 20)
    await page.mouse.down()
    await page.mouse.move(end.x + 8, end.y + 20 - up, { steps: 1 })
    await page.mouse.up()
  }
  assert.ok(await cards.first().isEnabled())
  await swipe(1, 8)
  assert.equal(await selected.count(), 8)
  const table = await page.locator('.ddz-room__table').boundingBox()
  const clear = () => page.mouse.click(table.x + table.width / 2, table.y + table.height * .44)
  await clear()
  assert.equal(await selected.count(), 0)
  await cards.first().tap({ position: { x: 8, y: 15 } })
  await cards.nth(5).tap({ position: { x: 8, y: 15 } })
  assert.equal(await selected.count(), 5)
  assert.equal(actions.filter(a => a.type === 'ddz_action').length, 0)
  Object.assign(room, { currentSeat: 0, myTurn: true, mustLead: true })
  send('ddz.state', room)
  const play = page.locator('.ddz-room__acts .is-play')
  await play.waitFor()
  assert.equal(await selected.count(), 5)
  await clear()
  await swipe(2, 3)
  assert.ok(await play.isDisabled())
  const bad = await cards.nth(2).boundingBox()
  await page.mouse.move(bad.x + 8, bad.y + 20)
  await page.mouse.down()
  await page.mouse.move(bad.x + 8, bad.y - 140)
  await rack.getByText('牌型不成立').waitFor({ timeout: 1500 })
  await page.mouse.up()
  assert.equal(actions.filter(a => a.type === 'ddz_action').length, 0)
  await clear()
  await swipe(1, 5)
  const start = await cards.nth(2).boundingBox()
  await page.mouse.move(start.x + 8, start.y + 20)
  await page.mouse.down()
  await page.mouse.move(start.x + 8, start.y - 140)
  await page.getByText('松手出牌 · 拉回取消').waitFor()
  await page.mouse.move(start.x + 8, start.y + 20)
  await page.mouse.up()
  assert.equal(await selected.count(), 5)
  assert.equal(actions.filter(a => a.type === 'ddz_action').length, 0)
  await swipe(2, 2, 155)
  await page.waitForFunction(() => document.querySelector('.ddz-room__acts .is-hint').disabled, null, {timeout: 2000})
  assert.deepEqual(actions.filter(a => a.type === 'ddz_action').map(a => a.data.cards), [[1,4,8,12,16]])
})

test('手机五子棋可拖动改点、取消或确认，离开棋盘不提交', async t => {
  const { page, actions, send } = await fixture(t, chessRoom(), 'gomoku')
  await page.setViewportSize({ width: 390, height: 844 })
  const cells = page.getByRole('gridcell')
  const confirmMode = page.getByRole('button', { name: '落子确认' })
  await confirmMode.tap({timeout: 2500})
  const cdp = await page.context().newCDPSession(page)
  const drag = async (start, end) => {
    for (const [type, index] of [['touchStart',start],['touchMove',end],['touchEnd',null]]) {
      const box = index === null ? null : await cells.nth(index).boundingBox()
      await cdp.send('Input.dispatchTouchEvent', { type, touchPoints: type === 'touchEnd' ? [] :
        [box ? { x: box.x + box.width / 2, y: box.y + box.height / 2 } : { x: 2, y: 5 }] })
    }
  }
  await drag(141, 142)
  await cells.nth(142).locator('.gomoku-board__aim').waitFor({timeout: 2000})
  assert.equal(actions.filter(a => a.type === 'game_move').length, 0)
  await page.getByRole('button', { name: '取消落子' }).tap()
  await page.locator('.game-room__confirm').waitFor({ state: 'detached', timeout: 2000 })
  await drag(141, null)
  assert.equal(await page.locator('.gomoku-board__aim').count(), 0)
  await cells.nth(142).tap()
  await cells.nth(143).tap()
  await page.getByRole('button', { name: '确认落子' }).tap()
  await page.waitForTimeout(80)
  assert.deepEqual(actions.filter(a => a.type === 'game_move').map(a=>a.data), [{roomId:19,x:8,y:9}])
  send('move.rejected', {roomId:19,message:'请重试'})
  await page.waitForFunction(() => !document.querySelector('[role=gridcell]').disabled, null, {timeout: 2000})
  await confirmMode.tap()
  await page.waitForFunction(() => document.querySelector('.game-room__mode').getAttribute('aria-pressed') === 'false')
  await drag(141,142)
  await page.waitForTimeout(80)
  assert.deepEqual(actions.filter(a => a.type === 'game_move').at(-1).data, {roomId:19,x:7,y:9})
})
