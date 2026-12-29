import assert from 'node:assert/strict'
import { test } from 'node:test'
import { setTimeout as delay } from 'node:timers/promises'
import { startBrowserTestServer } from './browser-test-server.mjs'

test('收到 1012 后聊天与游戏自动重连，保留登录态和当前页面', { timeout: 60_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('release-reconnect')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage()
  const user = { userId: 501, userName: 'tester', nickName: '测试', emailVerified: '1' }
  await page.context().addCookies([{ name: 'Admin-Token', value: 'test-session', url: baseUrl }])
  const sockets = { chat: [], game: [] }
  for (const kind of Object.keys(sockets)) {
    await page.routeWebSocket('**/ws/' + kind, socket => {
      sockets[kind].push(socket)
      socket.send(JSON.stringify({ type: 'ready', data: { userId: user.userId } }))
    })
  }
  await page.route('https://**', route => route.abort())
  await page.route(/\/(?:screen-api|dev-api)\//, route => {
    const data = route.request().url().endsWith('/getInfo') ? { user, roles: ['common'], permissions: [] } : []
    return route.fulfill({ json: { code: 200, data } })
  })
  await page.goto(baseUrl + '/chat')
  await page.waitForFunction(async () => {
    const { useImStore } = await import('/src/screen/app/store/im.js')
    return useImStore().socketState === 'connected'
  })
  await page.evaluate(async () => {
    const { useGameStore } = await import('/src/screen/app/store/game.js')
    const game = useGameStore()
    if (game.socketState === 'disconnected') game.connect('test-session')
  })
  const connected = () => page.waitForFunction(async () => {
    const { useGameStore } = await import('/src/screen/app/store/game.js')
    const { useImStore } = await import('/src/screen/app/store/im.js')
    return [useGameStore(), useImStore()].every(store => store.socketState === 'connected')
  })
  await connected()
  const before = page.url()
  for (let round = 1; round <= 2; round++) {
    const initial = [sockets.chat.length, sockets.game.length]
    await Promise.all(Object.values(sockets).map(list => list.at(-1).close({ code: 1012 })))
    const deadline = Date.now() + 3000
    while (sockets.chat.length === initial[0] || sockets.game.length === initial[1]) {
      assert.ok(Date.now() < deadline, '应在 3 秒内重连两个通道')
      await delay(20)
    }
    await connected()
    assert.equal(page.url(), before)
    assert.equal((await page.context().cookies()).find(c => c.name === 'Admin-Token')?.value, 'test-session')
  }
})
