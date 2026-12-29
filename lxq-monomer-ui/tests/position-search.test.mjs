import assert from 'node:assert/strict'
import { test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

for (const theme of ['cloud', 'ink']) test(`${theme} 机会刊榜单可重试且不干扰职位列表按描述筛选`, async (t) => {
  const { server, baseUrl, browser } = await startBrowserTestServer('position-search')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  const page = await browser.newPage({ reducedMotion: 'reduce' })
  const compact = theme === 'cloud'
  if (!compact) await page.addInitScript(() => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: 'ink', appearance: 'system' })))
  const positions = [
    { id: 41, name: '平面设计师', category: '设计', requiredSkills: '排版', requirements: '负责公共艺术展览的物料制作' },
    { id: 42, name: '视觉设计师', category: '设计', requiredSkills: '插画', requirements: '为演出场馆设计海报', company: '云杉科技', companySize: '100-499 人', city: '杭州', workMode: 'HYBRID' }
  ]
  let rankingRequests = 0
  let enabledRequests = 0
  const detailRequests = []
  await page.route('**/screen-api/**', (route) => {
    const { pathname: path } = new URL(route.request().url())
    if (path === '/screen-api/resume/api/positions/popular') {
      if (++rankingRequests === 1) return route.fulfill({ status: 503, json: { message: '榜单暂时无法加载' } })
      return route.fulfill({ json: [{ ...positions[1], applicationCount: 17 }, { ...positions[0], applicationCount: 5 }] })
    }
    if (path.startsWith('/screen-api/resume/api/positions/enabled/')) {
      const id = Number(path.split('/').at(-1))
      detailRequests.push(id)
      const position = positions.find((item) => item.id === id)
      return position ? route.fulfill({ json: position }) : route.fulfill({ status: 404 })
    }
    if (path === '/screen-api/resume/api/positions/enabled') enabledRequests++
    const data = path === '/screen-api/resume/api/positions/enabled' ? positions : { code: 200, data: {} }
    return route.fulfill({ json: data })
  })

  await page.goto(`${baseUrl}/jobs`)
  await page.locator('[data-job-id="42"]').waitFor()
  const retry = page.getByRole('button', { name: compact ? '加载失败，重试' : '重试', exact: true })
  await retry.waitFor()
  if (!compact) await page.getByText('榜单暂时无法加载。', { exact: true }).waitFor()
  await page.getByRole('searchbox', { name: '搜索职位或技能关键词' }).fill('杭州')
  await page.locator('[data-job-id="42"]').getByText('云杉科技 · 杭州', { exact: true }).waitFor()
  assert.deepEqual(await page.locator('[data-job-id]').evaluateAll(rows => rows.map(row => row.dataset.jobId)), ['42'])
  await page.getByRole('searchbox', { name: '搜索职位或技能关键词' }).fill('公共艺术展览')
  assert.deepEqual(await page.locator('[data-job-id]').evaluateAll(rows => rows.map(row => row.dataset.jobId)), ['41'])
  await retry.click()
  await page.getByText('17 次投递', { exact: true }).first().waitFor()
  assert.equal(rankingRequests, 2)
  assert.deepEqual(await page.locator('[data-job-id]').evaluateAll(rows => rows.map(row => row.dataset.jobId)), ['41'])
  const ranking = page.locator('#popular-positions')
  const results = page.getByRole('region', { name: '职位列表' })
  const [rankingPosition, headingPosition, resultsPosition] = await Promise.all([
    ranking.boundingBox(),
    page.getByRole('heading', { name: '机会刊' }).boundingBox(),
    results.boundingBox(),
  ])
  if (compact) {
    assert.ok(rankingPosition.x >= resultsPosition.x + resultsPosition.width)
    assert.ok(rankingPosition.y > headingPosition.y)
  } else {
    assert.ok(rankingPosition.y < resultsPosition.y)
    assert.ok(Math.abs(rankingPosition.x - headingPosition.x) < 2)
  }
  await page.getByRole('link', { name: '浏览职位' }).click()
  await page.waitForURL(/#position-results$/)
  await page.locator('[data-job-id="41"]').click()
  await page.getByText('负责公共艺术展览的物料制作').waitFor()
  assert.deepEqual(detailRequests, [41])
  assert.equal(enabledRequests, 1)
  await page.goBack()
  await page.locator('[data-job-id="41"]').waitFor()
  assert.deepEqual(await page.locator('[data-job-id]').evaluateAll(rows => rows.map(row => row.dataset.jobId)), ['41'])
  assert.equal(await page.getByRole('searchbox', { name: '搜索职位或技能关键词' }).inputValue(), '公共艺术展览')
  await page.goto(`${baseUrl}/job/999`)
  await page.getByRole('status').getByText('职位不存在或已下线', { exact: true }).waitFor()
})

test('机会刊搜索通过鼠标和 Tab 聚焦时沿搜索容器显示提示', async (t) => {
  const { server, baseUrl, browser } = await startBrowserTestServer('position-search')
  t.after(async () => {
    await browser.close()
    await server.close()
  })

  for (const theme of ['cloud', 'porcelain', 'ink', 'tech']) {
    await t.test(theme, async (themeTest) => {
      const page = await browser.newPage({ reducedMotion: 'reduce' })
      themeTest.after(() => page.close())
      await page.addInitScript((mode) => localStorage.setItem('lxq-portal-appearance:v2', JSON.stringify({ theme: mode, appearance: 'system' })), theme)
      await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
      await page.route('**/screen-api/**', (route) => route.fulfill({ json: [] }))
      await page.goto(`${baseUrl}/jobs`, { waitUntil: 'domcontentloaded' })

      const search = page.getByRole('searchbox', { name: '搜索职位或技能关键词' })
      const unfocusedBorder = await search.evaluate(input => getComputedStyle(input.form).borderTopColor)
      assert.equal(await page.locator('html').getAttribute('data-portal-theme'), theme === 'ink' ? null : theme)

      async function assertSearchFocus() {
        await page.waitForFunction(
          ({ input, idleBorder, theme }) => {
            const style = getComputedStyle(input.form)
            return theme === 'cloud'
              ? style.outlineStyle === 'solid' && parseFloat(style.outlineWidth) >= 2
              : style.borderTopColor !== idleBorder
          },
          { input: await search.elementHandle(), idleBorder: unfocusedBorder, theme },
          { timeout: 3000 }
        )
        const focus = await search.evaluate((input) => {
          const container = getComputedStyle(input.form)
          return {
            active: document.activeElement === input,
            outline: getComputedStyle(input).outlineStyle,
            radius: parseFloat(container.borderTopLeftRadius),
          }
        })
        assert.equal(focus.active, true)
        assert.equal(focus.outline, 'none')
        assert.ok(focus.radius > 0)
      }

      await search.click()
      await assertSearchFocus()

      await page.getByRole('link', { name: '浏览职位' }).focus()
      await page.keyboard.press('Shift+Tab')
      await assertSearchFocus()
    })
  }
})
