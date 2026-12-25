import { measure } from './rendered-contrast.mjs'
import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

const hand = ['1m', '3m', '5m', '8m', '9m', '9m', '9m', '6p', '7p', '1s', '4s', '4s', '5s', 'zhong']
const river = ['2p', '3s', '1p', '2p', '9s', '6p', '4m']
function exampleRoom() {
  return {
    roomId: 17, roomNo: 'M261217150359U3RF', status: 'PLAYING', poolSize: 112, wallCount: 31,
    rule: { baseScore: 1, enableChi: true, onlySelfDraw: false, allowDiscardHuWithZhong: true },
    turnNo: 29, phase: 'DRAWN', mySeat: 2, turnSeat: 2, currentSeat: 2, myTurn: true,
    deadline: Date.now() + 25000, myOptions: { mustDiscard: true }, myHand: hand,
    lastDiscardSeat: 1, lastDiscard: { tile: '2p' },
    seats: ['AI · 东风', 'AI · 南风', '小满', 'AI · 北风'].map((nickName, seatNo) => ({
      seatNo, userId: seatNo === 2 ? 501 : 100 + seatNo, nickName, isBot: seatNo !== 2,
      handCount: seatNo === 2 ? 14 : 13,
      discards: river.map((_, i) => ({ tile: river[(i + seatNo) % river.length], claimed: i === 2 }))
    })),
    logs: [{ no: 1, text: '对局开始' }]
  }
}

test('麻将按本人视角围坐，选牌、响应与房间聊天互不干扰', { timeout: 90000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('mahjong')
  t.after(async () => { await browser.close(); await server.close() })
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' })
  const room = exampleRoom()
  const actions = []
  let game
  await installPortalMotionFixtures(context, { baseUrl })
  await context.routeWebSocket('**/ws/game', socket => {
    game = socket
    socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } }))
    socket.onMessage(raw => {
      const { type, data } = JSON.parse(raw)
      if (type === 'mahjong_action') actions.push(data)
    })
  })
  const messages = [{ id: 1, senderId: 100, senderNickName: '东风', content: '这局打得不错！' }]
  await context.route('**/screen-api/api/game/**', route => {
    const req = route.request()
    const path = new URL(req.url()).pathname
    const ok = data => route.fulfill({ json: { code: 200, data } })
    if (path.endsWith('/rooms/17')) return ok(room)
    if (path.endsWith('/messages')) {
      if (req.method() === 'GET') return ok({ records: messages })
      const message = { id: messages.length + 1, senderId: 501, content: req.postDataJSON().content }
      messages.push(message)
      return ok(message)
    }
    if (path.endsWith('/quick-messages/mahjong')) return ok([{ id: 1, content: '好牌！' }])
    return route.fallback()
  })
  const page = await context.newPage()
  page.setDefaultTimeout(30000)
  const errors = []
  page.on('pageerror', e => errors.push(e.message))
  await page.goto(baseUrl + '/game/mahjong/room/17', { waitUntil: 'domcontentloaded' })
  const rack = page.locator('.mahjong-room__hand')
  await rack.waitFor()
  assert.equal(await rack.locator('.mjt__tile svg').count(), 14)
  assert.equal(await page.locator('.mahjong-room__backs .mjt__tile').count(), 39)
  assert.equal(await page.locator('.mahjong-room__river .mjt__tile').count(), 24)
  assert.equal(await page.locator('.mahjong-room__river .is-latest').count(), 1)
  assert.equal(await rack.getByLabel(/红中/).isDisabled(), true)
  await rack.getByLabel('九万').nth(1).click()
  assert.equal(await rack.locator('[aria-pressed=true]').count(), 1)
  await page.getByRole('button', { name: /出牌.*九万/ }).click()
  const checkDiscard = async (tile, count) => {
    await page.waitForFunction(() => document.querySelector('.mahjong-room__hand button') === null, null, { timeout: 2500 })
    assert.equal(actions.length, count)
    assert.deepEqual(actions.at(-1), { roomId: 17, action: 'DISCARD', tile })
    room.turnNo++
    game.send(JSON.stringify({ type: 'mahjong.state', data: room }))
    await rack.locator('button').first().waitFor()
  }
  await checkDiscard('9m', 1)
  const six = rack.getByLabel('六筒')
  await six.click()
  assert.ok(await page.locator('.mahjong-room__river .is-highlight').count() > 0)
  await page.locator('.compass').click()
  assert.equal(await rack.locator('.is-selected').count(), 0)
  await six.dblclick()
  await checkDiscard('6p', 2)
  const tileBox = await six.boundingBox()
  await page.mouse.move(tileBox.x + 12, tileBox.y + 22)
  await page.mouse.down()
  await page.mouse.move(tileBox.x + 12, tileBox.y - 130)
  await page.mouse.up()
  await checkDiscard('6p', 3)
  const input = page.locator('.mahjong-room__chat-form textarea')
  await input.fill('留着的草稿')
  await page.getByRole('button', { name: /快捷消息/ }).click()
  await page.getByText('好牌！').waitFor()
  t.diagnostic(await measure(page, [{ label: '快捷短语', selector: '.quick-message-popover__list b', minimum: 4.5 }]))
  await page.getByText('好牌！').click()
  await page.locator('.is-mine .chat-bubble').waitFor()
  assert.equal(await input.inputValue(), '留着的草稿')
  t.diagnostic(await measure(page, [
    { label: '他人消息', selector: '.mahjong-room__chat-item:not(.is-mine) .chat-bubble', minimum: 7 },
    { label: '本人消息', selector: '.is-mine .chat-bubble', minimum: 4.5 },
  ]))
  await input.press('Shift+Enter')
  await input.press('Enter')
  await page.locator('.is-mine .chat-bubble').nth(1).waitFor()
  assert.equal(messages.length, 3)
  await page.getByRole('button', { name: '战报', exact: true }).click()
  await page.getByText('对局开始').waitFor()
  Object.assign(room, { phase: 'CLAIM', myOptions: { canPeng: true, chiStarts: ['1p', '2p'] }, myHand: hand.slice(1) })
  game.send(JSON.stringify({ type: 'mahjong.state', data: room }))
  await page.getByRole('button', { name: '碰', exact: true }).waitFor()
  assert.equal(await rack.locator('button').count(), 0)
  await page.getByRole('button', { name: '碰', exact: true }).dblclick()
  assert.equal(await page.getByRole('button', { name: '过', exact: true }).isDisabled(), true)
  assert.equal(actions.filter(a => a.action === 'PENG').length, 1)
  for (const [width, height] of [[1280, 720], [390, 844], [844, 390]]) {
    await page.setViewportSize({ width, height })
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
    const bounds = await rack.boundingBox()
    assert.ok(bounds.x >= 0 && bounds.x + bounds.width <= width)
    assert.equal(new Set(await rack.locator('.mjt__tile').evaluateAll(tiles => tiles.map(t => t.offsetTop))).size, 1)
  }
  await page.getByRole('button', { name: '聊天', exact: true }).click()
  await page.getByRole('button', { name: '房间聊天' }).click()
  await input.waitFor()
  await page.setViewportSize({ width: 1200, height: 500 })
  await page.waitForFunction(() => Math.round(document.querySelector('.mahjong-room__chat')?.getBoundingClientRect().height || 0) === 484, null, { timeout: 3000 })
  assert.deepEqual(await page.locator('.mahjong-room__chat').boundingBox(), { x: 832, y: 8, width: 360, height: 484 })
  await page.getByRole('button', { name: '关闭侧栏' }).click()
  const refresh = () => game.send(JSON.stringify({ type: 'mahjong.state', data: room }))
  room.myHand = ['east', 'south', 'west', 'north', 'bai', 'fa', 'zhong', '2s', '3s', '6s', '7s', '8s', '9s']
  for (const seat of room.seats) seat.discards = Array.from({ length: 22 }, (_, i) => ({ tile: river[i % 7] }))
  refresh()
  await rack.getByLabel('白板').waitFor()
  for (const [width, height] of [[844, 390], [375, 667], [1366, 768]]) {
    await page.setViewportSize({ width, height })
    // 横竖屏切换时，侧栏和牌桌需要等媒体查询更新后再同时测量。
    await page.waitForFunction(() => {
      const top = document.querySelector('.north .player__rack').getBoundingClientRect()
      const river = document.querySelector('.north .mahjong-room__river').getBoundingClientRect()
      return top.height > 0 && river.height > 0 && top.bottom <= river.top
    }, null, { timeout: 3000 })
    const hand = await rack.boundingBox()
    assert.ok(hand.y + hand.height <= height, '手牌在首屏内')
  }
  room.mySeat = -1
  room.myHand = null
  room.myTurn = false
  room.myOptions = {}
  refresh()
  await rack.waitFor({ state: 'detached' })
  assert.equal(await page.locator('.mahjong-room__backs').count(), 4)
  assert.equal(await page.locator('.mahjong-room__chat-form').count(), 0)
  room.status = 'SETTLED'
  room.over = {
    draw: true, endReason: '牌墙摸完', deltas: [0, 0, 0, 0],
    seats: room.seats.map(seat => ({ ...seat, hand, melds: [] }))
  }
  refresh()
  const result = page.getByRole('dialog', { name: '对局结果' })
  await result.waitFor()
  assert.equal(await result.locator('.mjt__tile').count(), 56)
  await page.setViewportSize({ width: 390, height: 844 })
  assert.ok(await result.evaluate(dialog => dialog.scrollWidth <= dialog.clientWidth))
  await result.getByRole('button', { name: '关闭结算' }).click()
  await page.getByRole('button', { name: /查看结算/ }).click()
  await result.waitFor()
  assert.deepEqual(errors, [])
})
