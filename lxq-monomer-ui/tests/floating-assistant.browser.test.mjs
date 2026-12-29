import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

let run
before(async () => { run = await startBrowserTestServer('floating-assistant') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function assistantPage(t) {
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 } })
  t.after(() => page.close())
  await installPortalMotionFixtures(page.context(), { baseUrl: run.baseUrl })
  await page.route('https://fonts.googleapis.com/**', route => route.abort())
  await page.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'ink', appearance: 'system' })))
  return page
}

test('水墨主题的悬浮助手尺寸紧凑，切换主题和拖动后仍贴边可用', async (t) => {
  const page = await assistantPage(t)
  await page.goto(`${run.baseUrl}/chat`, { waitUntil: 'domcontentloaded' })
  const orb = page.locator('.floating-ai-orb')
  await page.locator('[data-conversation-id="101"]').waitFor()
  await orb.waitFor()
  const ink = await orb.boundingBox()
  assert.ok(ink.width >= 44 && ink.width <= 52 && ink.width === ink.height, JSON.stringify(ink))
  const available = await page.locator('.floating-ai-root').evaluate(el => el.clientWidth)
  assert.ok(ink.x + ink.width + 10 <= available, '助手、角标和外圈都应留在滚动条内侧')
  assert.ok((await orb.locator('svg').boundingBox()).width <= ink.width)
  assert.ok((await orb.locator('.floating-ai-orb__ring').boundingBox()).width <= ink.width + 4)

  for (const [label, width] of [['科技', 74], ['轻白', 46], ['水墨', ink.width]]) {
    await page.getByRole('button', { name: `切换为${label}主题` }).click()
    await page.waitForFunction(width => document.querySelector('.floating-ai-orb').offsetWidth === width, width)
    const box = await orb.boundingBox()
    assert.equal(box.x + box.width, ink.x + ink.width, label)
    assert.equal(box.y, ink.y, label)
  }
  await orb.hover()
  await page.mouse.down()
  await page.mouse.move(1, 1, { steps: 6 })
  await page.mouse.up()
  const left = await orb.boundingBox()
  assert.ok(left.x > 0 && left.x < ink.width && left.y > 0)
  assert.equal(await orb.getAttribute('aria-expanded'), 'false')
  await orb.click()
  const panel = page.getByRole('dialog', { name: '小云悬浮助手' })
  await panel.waitFor()
  assert.ok((await panel.boundingBox()).x >= left.x + left.width)
  const stable = await orb.evaluate(async (el) => {
    const { x, y, width } = el.getBoundingClientRect()
    const start = performance.now()
    do {
      await new Promise(resolve => requestAnimationFrame(resolve))
      const box = el.getBoundingClientRect()
      if (box.x !== x || box.y !== y || box.width !== width) return false
    } while (performance.now() - start < 400)
    return true
  })
  assert.ok(stable, '打开面板时助手不可缩放或移位')
  await orb.click()
  await panel.waitFor({ state: 'hidden' })
  await page.reload({ waitUntil: 'domcontentloaded' })
  await orb.waitFor()
  assert.deepEqual(await orb.boundingBox(), left)
})

test('助手历史中的知识库图片只请求大缩略图，点击后查看原图', async t => {
  const page = await assistantPage(t)
  const images = []
  await page.route('**/assistant/v1/sessions', route => route.fulfill({
    json: { code: 200, data: [{ id: 42, sessionName: '产品说明' }] }
  }))
  await page.route('**/assistant/v1/sessions/42/messages', route => route.fulfill({
    json: { code: 200, data: [{ id: 1, role: 'assistant',
      content: '<img alt="示意图" src="/statics/kb/diagram.png" srcset="/statics/kb/other.png" data-original="javascript:alert(1)">' }] }
  }))
  await page.context().route('**/kb/*.png*', route => {
    images.push(route.request().url().slice(run.baseUrl.length))
    return route.fulfill({ contentType: 'image/svg+xml', body: '<svg xmlns="http://www.w3.org/2000/svg" width="124" height="68"/>' })
  })
  await page.goto(run.baseUrl + '/chat', { waitUntil: 'domcontentloaded' })
  await page.locator('.floating-ai-orb').click()
  const diagram = page.getByAltText('示意图')
  await diagram.waitFor()
  await page.waitForFunction(image => image.complete, await diagram.elementHandle())
  assert.deepEqual(images, ['/screen-api/file/thumb/kb/diagram.png?size=l&v=2'])
  await diagram.click()
  await page.getByRole('dialog', { name: '图片预览' }).locator('img').waitFor({ timeout: 5000 })
  assert.deepEqual(images, ['/screen-api/file/thumb/kb/diagram.png?size=l&v=2', '/screen-api/file/statics/kb/diagram.png'])
})

test('未打开助手不加载消息渲染器，首次打开能阅读 Markdown 历史和流式回复', async (t) => {
  const page = await assistantPage(t)
  let rendererRequested = false
  page.on('request', request => {
    if (new URL(request.url()).pathname.endsWith('/AiMessageContent.vue')) rendererRequested = true
  })
  await page.route('**/assistant/v1/sessions', route => route.fulfill({
    json: { code: 200, data: [{ id: 42, sessionName: '项目周报' }] }
  }))
  await page.route('**/assistant/v1/sessions/42/messages', route => route.fulfill({
    json: { code: 200, data: [{ id: 1, role: 'assistant', content: '## 本周事项\n\n整理会议记录。' }] }
  }))
  await page.route('**/assistant/v1/stream', route => route.fulfill({
    contentType: 'text/event-stream',
    body: 'event: message\ndata: "**已整理**"\n\nevent: done\ndata: {}\n\n'
  }))
  await page.goto(`${run.baseUrl}/chat`, { waitUntil: 'domcontentloaded' })
  const orb = page.locator('.floating-ai-orb')
  await orb.waitFor()
  assert.equal(rendererRequested, false)
  let releaseRenderer
  const loaded = new Promise(resolve => { releaseRenderer = resolve })
  await page.route('**/AiMessageContent.vue*', async route => {
    await loaded
    await route.continue()
  })
  await orb.click()
  const panel = page.getByRole('dialog', { name: '小云悬浮助手' })
  try {
    await panel.getByText('## 本周事项', { exact: false }).waitFor()
  } finally {
    releaseRenderer()
  }
  await panel.getByRole('heading', { name: '本周事项' }).waitFor()
  assert.equal(rendererRequested, true)
  await panel.getByRole('textbox').fill('整理一下')
  await panel.getByRole('button', { name: '发送消息' }).click()
  await panel.locator('strong', { hasText: '已整理' }).waitFor()
})
