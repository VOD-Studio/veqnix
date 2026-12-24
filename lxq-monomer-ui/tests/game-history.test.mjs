import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const paths = {
  gomoku: '/api/game/history',
  ddz: '/api/game/ddz/history',
  nms: '/api/game/nms/history',
  werewolf: '/api/game/werewolf/history'
}

const emptyMessages = {
  gomoku: '还没有已结束的对局',
  ddz: '还没有已结算的对局',
  nms: '还没有已结算的对局，去大厅开一局吧',
  werewolf: '还没有已结算的对局，去大厅开一局吧'
}

test('对局历史区分加载失败与空记录，重试回到原页', async (t) => {
  const { server, baseUrl, browser } = await startBrowserTestServer('game-history')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ reducedMotion: 'reduce' })
  await page.context().addCookies([{ url: baseUrl, name: 'Admin-Token', value: 'game-history-fixture' }])
  await page.routeWebSocket('**/ws/**', () => {})
  const requested = new Map()
  let emptyGame = ''
  await page.route('**/screen-api/**', (route) => {
    const { pathname, searchParams } = new URL(route.request().url())
    const reply = (data) => route.fulfill({ json: { code: 200, data } })
    if (pathname === '/screen-api/system/user/getInfo') {
      return reply({ user: { userId: 41, nickName: '测试账号', emailVerified: '1' }, roles: ['common'] })
    }
    if (pathname === '/screen-api/api/game/rooms/44') {
      return reply({ roomId: 44, roomNo: '有效房间', ownerId: 41, status: 'WAITING', boardSize: 15 })
    }
    const game = Object.keys(paths).find(type => pathname === `/screen-api${paths[type]}`)
    if (!game) return reply([])

    const pageNum = Number(searchParams.get('pageNum'))
    if (emptyGame === game) return reply({ records: [], pageNum, hasMore: false, total: 0 })
    const pages = requested.get(game) || []
    const firstAttempt = !pages.includes(pageNum)
    pages.push(pageNum)
    requested.set(game, pages)
    if (firstAttempt) return route.fulfill({ status: 503, json: { code: 503, msg: '暂时无法访问' } })
    return reply({ records: [{ roomId: pageNum, roomNo: `测试房间-${pageNum}`, resultLabel: `测试房间-${pageNum}` }], pageNum, hasMore: pageNum < 2, total: 2 })
  })

  for (const game of Object.keys(paths)) {
    await page.goto(`${baseUrl}/game/${game}`)
    await page.getByText('暂无对战邀请', { exact: true }).waitFor()
    if (game === 'werewolf') {
      await page.getByRole('heading', { name: '狼人杀大厅' }).waitFor()
      await page.getByRole('button', { name: '创建房间' }).first().click()
      const dialog = page.getByRole('dialog', { name: '创建狼人杀房间' })
      await dialog.getByRole('button', { name: '6人', exact: true }).click()
      assert.match(await dialog.innerText(), /狼人 2 \+ 神职 2 \+ 平民 2/)
      await dialog.getByRole('button', { name: '取消' }).click()
    }
    await page.goto(`${baseUrl}/game/${game}/history`)
    const retry = page.getByRole('button', { name: '重试', exact: true })
    await page.getByText('对局记录暂时无法加载。', { exact: true }).waitFor()
    assert.equal(await page.getByText(emptyMessages[game], { exact: true }).count(), 0)
    await retry.click()
    const firstRecord = page.getByText('测试房间-1', { exact: false }).first()
    await firstRecord.waitFor()
    await page.getByRole('button', { name: '加载更多' }).click()
    await retry.waitFor()
    assert.equal(await firstRecord.count(), 1)
    await retry.click()
    await page.getByText('测试房间-2', { exact: false }).first().waitFor()
    assert.equal(await page.getByRole('button', { name: '加载更多' }).count(), 0)
    assert.deepEqual(requested.get(game), [1, 1, 2, 2])

    emptyGame = game
    await page.reload()
    await page.getByText(emptyMessages[game], { exact: true }).waitFor()
  }

  await t.test('五子棋无效房间链接结束加载，有效链接可正常打开', async () => {
    const detailRequests = []
    const recordRequest = (request) => {
      const pathname = new URL(request.url()).pathname
      if (pathname.startsWith('/screen-api/api/game/rooms/')) detailRequests.push(pathname)
    }
    page.on('request', recordRequest)
    try {
      await page.goto(`${baseUrl}/game/gomoku/room/invalid-room`)
      await page.getByText('房间链接无效，请返回大厅。').waitFor()
      assert.equal(await page.getByText('五子棋房间同步中…').count(), 0)
      assert.equal(await page.getByRole('button', { name: '重试', exact: true }).count(), 0)
      assert.deepEqual(detailRequests, [])
      await page.goto(`${baseUrl}/game/gomoku/room/44`)
      await page.getByText('房间 有效房间').waitFor()
      assert.deepEqual(detailRequests, ['/screen-api/api/game/rooms/44'])
      await page.evaluate(() => {
        history.pushState(history.state, '', '/game/gomoku/room/invalid-room')
        window.dispatchEvent(new PopStateEvent('popstate', { state: history.state }))
      })
      await page.getByText('房间链接无效，请返回大厅。').waitFor({ timeout: 3_000 })
      assert.equal(await page.getByText('房间 有效房间').count(), 0)
      assert.deepEqual(detailRequests, ['/screen-api/api/game/rooms/44'])
    } finally {
      page.off('request', recordRequest)
    }
  })
})
