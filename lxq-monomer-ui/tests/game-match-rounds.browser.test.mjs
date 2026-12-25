import assert from 'node:assert/strict'
import test from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

const names = ['小满', '阿东', '南风', '北风']
const match = (round, extra = {}) => ({
  matchId: 17, rounds: 4, round, finished: false,
  scores: [6, -2, -6, 2].map((score, seatNo) => ({ seatNo, score })), ...extra
})

function mahjongRoom(value) {
  const seats = names.map((nickName, seatNo) => ({
    seatNo, userId: seatNo === 0 ? 501 : 100 + seatNo, nickName, hand: ['1m', '2m', '3m'], isWinner: seatNo === 0 ? 1 : 0
  }))
  return {
    roomId: 17, roomNo: 'M1', status: 'SETTLED', poolSize: 112, wallCount: 9, mySeat: 0, turnNo: 20, rule: { baseScore: 1 }, seats,
    over: { endReason: '小满自摸', deltas: [6, -2, -2, -2], fans: [], seats }, match: value
  }
}

function ddzRoom(value) {
  const seats = names.slice(0, 3).map((nickName, seatNo) => ({
    seatNo, userId: seatNo === 0 ? 501 : 100 + seatNo, nickName, role: seatNo === 0 ? 1 : 2, isWinner: seatNo === 0 ? 1 : 0,
    scoreDelta: seatNo === 0 ? 6 : -3, cardCount: 0, hand: []
  }))
  return {
    roomId: 17, roomNo: 'D1', status: 'SETTLED', playerMode: 3, mySeat: 0, myHand: [], seats, multiplier: 3, bidScore: 3,
    landlordSeat: 0, over: { resultLabel: '地主胜', bidScore: 3, multiplier: 3, bombTimes: 0, seats }, match: value
  }
}

test('多局对战显示进度和累计得分，按钮随进度变化', { timeout: 120000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('match-rounds')
  t.after(async () => { await browser.close(); await server.close() })
  for (const [game, build] of [['mahjong', mahjongRoom], ['ddz', ddzRoom]]) {
    const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, reducedMotion: 'reduce' })
    let room = build(match(2))
    await installPortalMotionFixtures(context, { baseUrl })
    await context.routeWebSocket('**/ws/game', (socket) => socket.send(JSON.stringify({ type: 'ready', data: { userId: 501 } })))
    await context.route('**/screen-api/api/game/**', (route) => {
      const path = new URL(route.request().url()).pathname
      if (path.endsWith('/rooms/17')) return route.fulfill({ json: { code: 200, data: room } })
      if (path.endsWith('/messages')) return route.fulfill({ json: { code: 200, data: { records: [] } } })
      return route.fallback()
    })
    const page = await context.newPage()
    page.setDefaultTimeout(30000)
    const open = async (value) => {
      room = build(value)
      await page.goto(`${baseUrl}/game/${game}/room/17`, { waitUntil: 'domcontentloaded' })
      await page.locator('.match-result-acts .is-primary').waitFor()
      return (await page.locator('.match-result-acts .is-primary').innerText()).trim()
    }
    assert.equal(await open(match(2)), '下一局')
    assert.match(await page.locator('.match-stage').innerText(), /第 2\/4 局/)
    assert.match(await page.locator('.match-result').innerText(), /累计 \+6[\s\S]*累计 -2/)
    if (process.env.MATCH_SHOT) await page.screenshot({ path: `${process.env.MATCH_SHOT}-${game}.png` })
    assert.equal(await open(match(2, { nextRoomId: 18 })), '进入下一局')
    assert.equal(await open(match(4, { finished: true })), '再来 4 局')
    assert.equal(await open(null), '再来一局')
    assert.doesNotMatch(await page.locator('.match-stage').innerText(), /第 .*局/)
    await context.close()
  }
})
