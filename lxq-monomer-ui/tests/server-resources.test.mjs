import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installAdminMotionFixtures } from './motion-regression-admin.mjs'

let run
before(async () => { run = await startBrowserTestServer('server-resources') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function setVisible(page, visible) {
  await page.evaluate((visible) => {
    Object.defineProperty(document, 'visibilityState', {
      configurable: true, value: visible ? 'visible' : 'hidden'
    })
    document.dispatchEvent(new Event('visibilitychange'))
  }, visible)
}

const endpoint = '/dev-api/system/monitor/server'

function sampleResponse(cpu) {
  return {
    code: 200,
    data: {
      cpu: { total: cpu, cpuNum: 8 },
      mem: { total: 32, used: 16, usage: 50 },
      jvm: { total: 1024, used: 256, usage: 25 },
      diskInfos: [{ dirName: '/', usage: 60 }]
    }
  }
}

function needleAngle(pointer) {
  return pointer.evaluate(element => {
    const matrix = new DOMMatrix(getComputedStyle(element).transform)
    return Math.atan2(matrix.b, matrix.a) * 180 / Math.PI
  })
}

test('resource readings update on both admin pages and pause while the tab is hidden', async (t) => {
  const page = await run.browser.newPage({ reducedMotion: 'reduce' })
  t.after(() => page.close())
  await installAdminMotionFixtures(page.context())
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/**', (socket) => socket.close())
  await page.clock.install()
  let requests = 0
  let overviewRequests = 0
  let failed = false
  page.on('request', (request) => {
    if (new URL(request.url()).pathname === '/dev-api/system/operlog/list') overviewRequests += 1
  })
  await page.route((url) => url.pathname === endpoint, (route) => {
    requests += 1
    if (failed) return route.fulfill({ json: { code: 500 } })
    return route.fulfill({ json: sampleResponse(requests * 10) })
  })

  await page.goto(`${run.baseUrl}/admin/index`, { waitUntil: 'commit' })
  const systemCard = page.locator('.overview-small-card').filter({ has: page.getByRole('heading', { name: '系统', exact: true }) })
  const overviewCpu = systemCard.locator('.overview-reading strong')
  await overviewCpu.filter({ hasText: /^10%$/ }).waitFor()
  await page.clock.runFor(5200)
  await overviewCpu.filter({ hasText: /^20%$/ }).waitFor()
  assert.equal(overviewRequests, 1)

  await setVisible(page, false)
  await page.clock.runFor(12_000)
  assert.equal(requests, 2)
  await setVisible(page, true)
  await overviewCpu.filter({ hasText: /^30%$/ }).waitFor()

  await systemCard.getByRole('link', { name: '服务监控' }).click()
  const monitor = page.locator('.server-monitor')
  const gauge = monitor.locator('.resource-panel--cpu .dial-value')
  await gauge.filter({ hasText: /^40\s*%$/ }).waitFor()
  failed = true
  await page.clock.runFor(1200)
  await monitor.getByText('刷新失败，显示上次数据').waitFor()
  assert.match(await gauge.textContent(), /40\s*%/)
  const pointer = monitor.locator('.resource-panel--cpu .dial-pointer')
  assert.ok(Math.abs((await needleAngle(pointer)) + 27) < 1, '减少动态效果时指针直接停在当前真实读数')

  failed = false
  await page.clock.runFor(5200)
  await gauge.filter({ hasText: /^60\s*%$/ }).waitFor()
  assert.equal(requests, 6)
})

test('live resource samples animate through intermediate angles, pausing the sweep while hidden', async (t) => {
  const page = await run.browser.newPage({ reducedMotion: 'no-preference' })
  t.after(() => page.close())
  await installAdminMotionFixtures(page.context())
  await page.route('https://fonts.googleapis.com/**', (route) => route.fulfill({ contentType: 'text/css', body: '' }))
  await page.routeWebSocket('**/ws/**', (socket) => socket.close())
  await page.clock.install()
  let requests = 0
  let releaseSecond
  const secondSampleReady = new Promise(resolve => { releaseSecond = resolve })
  t.after(releaseSecond)
  await page.route(url => url.pathname === endpoint, async (route) => {
    requests += 1
    const usage = requests === 1 ? 10 : 80
    if (requests === 2) await secondSampleReady
    await route.fulfill({ json: sampleResponse(usage) })
  })
  await page.goto(`${run.baseUrl}/admin/monitor/server`, { waitUntil: 'commit' })
  const panel = page.locator('.resource-panel--cpu')
  const reading = panel.locator('.dial-value')
  const pointer = panel.locator('.dial-pointer')

  await reading.filter({ hasText: /^10\s*%$/ }).waitFor()
  await page.clock.runFor(800)
  assert.ok(Math.abs((await needleAngle(pointer)) + 108) < 1)
  const nextRequest = requests === 1
    ? page.waitForRequest(request => new URL(request.url()).pathname === endpoint, { timeout: 3000 })
    : Promise.resolve()
  await page.clock.runFor(400)
  await nextRequest
  await page.clock.pauseAt(new Date((await page.evaluate(() => Date.now())) + 1000))
  releaseSecond()
  await reading.filter({ hasText: /^80\s*%$/ }).waitFor()

  await page.clock.runFor(200)
  const firstAngle = await needleAngle(pointer)
  assert.ok(firstAngle > -108 && firstAngle < 81, `指针应位于两次采样之间，当前 ${firstAngle}`)

  await setVisible(page, false)
  await page.clock.runFor(900)
  assert.ok(Math.abs((await needleAngle(pointer)) - firstAngle) < 1, '隐藏时指针保持原位置')
  assert.equal(requests, 2)

  const resumed = page.waitForRequest(request => new URL(request.url()).pathname === endpoint)
  await setVisible(page, true)
  await resumed
  await page.clock.runFor(200)
  const secondAngle = await needleAngle(pointer)
  assert.ok(secondAngle > firstAngle && secondAngle < 81)
  await page.clock.runFor(600)
  assert.ok(Math.abs((await needleAngle(pointer)) - 81) < 1, '指针应停在最新真实读数')
  assert.equal(requests, 3)
})
