import { test } from 'node:test'
import assert from 'node:assert/strict'
import { startBrowserTestServer } from './browser-test-server.mjs'

test('model usage, shared balance, online refresh, budget and mobile layout', async t => {
  const run = await startBrowserTestServer('model-usage')
  t.after(async () => { await run.browser.close(); await run.server.close() })
  const page = await run.browser.newPage({ viewport: { width: 1440, height: 900 } })
  const menu = [{ name: 'Forum', path: '/forum', component: 'Layout', meta: { title: '门户管理' },
    children: [{ name: 'Ai', path: 'ai', component: 'ParentView', meta: { title: 'AI助手' },
      children: [{ name: 'Model', path: 'model', component: 'ai/model/index', meta: { title: '模型配置' } }] }] }]
  const identity = { user: { userId: 1, userName: 'admin', nickName: '管理员', emailVerified: '1' }, roles: ['admin'], permissions: ['*:*:*'] }
  const report = {
    today: '2026-12-29', since: '2026-12-28 02:00', limits: { lowCny: 2, budgetCny: 0, budgetUsd: 0 },
    billing: { checked: '2026-12-29T01:10:00Z', balances: [{ account: 'DeepSeek #6', currency: 'CNY', total: 1.25, granted: 0, toppedUp: 1.25 }], openai: { error: '未配置组织管理密钥' } },
    alerts: ['余额已达提醒线'], entries: [{ day: '2026-12-29', provider: 'OpenAI', model: 'gpt-6.2-sol', tokens: 1500, input: 1200, cached: 100, output: 300, calls: 1, cost: 0.0052 }]
  }
  let refreshed = false
  let saved
  await page.context().addCookies([{ url: run.baseUrl, name: 'Admin-Token', value: 'fixture' }])
  await page.routeWebSocket('**/ws/**', s => s.close())
  await page.route(/\/(screen-api|dev-api)\//, route => {
    const url = new URL(route.request().url())
    const path = url.pathname
    let result = { data: [], rows: [], total: 0 }
    if (path.endsWith('/getInfo')) result = { ...identity, data: identity }
    if (path.endsWith('/getRouters')) result = { data: menu }
    if (path.endsWith('/model/usage')) {
      refreshed ||= url.searchParams.get('refresh') === 'true'
      result = { data: report }
    }
    if (path.endsWith('/usage/limits')) saved = route.request().postDataJSON()
    return route.fulfill({ json: { code: 200, ...result } })
  })
  await page.goto(run.baseUrl + '/admin/forum/ai/model', { waitUntil: 'commit' })
  const panel = page.locator('section.usage')
  await panel.getByText('¥1.25', { exact: true }).waitFor({ timeout: 45000 })
  assert.match(await panel.innerText(), /1,500/)
  await panel.locator('button').first().click()
  await panel.locator('button:not(.is-loading)').first().waitFor()
  await panel.getByText('统计与预算').click()
  await page.getByText('OpenAI gpt-6.2-sol').waitFor()
  assert.ok(refreshed)
  await page.getByText('近 30 天', { exact: true }).click()
  assert.equal(await page.locator('.bars div').count(), 30)
  await page.locator('.limits input').first().fill('5')
  await page.getByText('保存提醒').click()
  await page.getByText('预算提醒已保存').waitFor()
  assert.equal(saved.lowCny, 5)
  await page.setViewportSize({ width: 390, height: 844 })
  assert.ok(await page.locator('.detail').evaluate(el => el.scrollWidth <= el.clientWidth + 2))
})
