import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { startBrowserTestServer } from './browser-test-server.mjs'

const progressSelector = '#portal-route-progress'
let run

before(async () => { run = await startBrowserTestServer('route-progress') })
after(async () => {
  await run?.browser.close()
  await run?.server.close()
})

async function open(t, reducedMotion = 'no-preference') {
  const page = await run.browser.newPage({ reducedMotion })
  t.after(() => page.close())
  await page.route('https://fonts.googleapis.com/**', (route) => route.abort())
  await page.route(/\/(?:screen-api|dev-api)\//, (route) => route.fulfill({ json: { code: 200, data: [] } }))
  await page.addInitScript(() => {
    const start = document.startViewTransition.bind(document)
    document.startViewTransition = (options) => {
      const transition = start(options)
      transition.ready.then(() => {
        const root = document.documentElement
        const bar = document.querySelector('#portal-route-progress')
        window.progressSnapshot = {
          name: bar && getComputedStyle(bar).viewTransitionName,
          oldOpacity: getComputedStyle(root, '::view-transition-old(portal-progress)').opacity,
          newAnimation: getComputedStyle(root, '::view-transition-new(portal-progress)').animationName,
        }
      }, () => {})
      return transition
    }
  })
  await page.goto(`${run.baseUrl}/`, { waitUntil: 'commit' })
  await page.locator('#home-title').waitFor({ timeout: 45_000 })
  await page.locator('#lxq-boot').waitFor({ state: 'detached' })
  await page.locator(`${progressSelector}:is(.is-visible, .is-complete)`).waitFor({ state: 'detached' })
  return page
}

async function holdChunk(page, pageComponent) {
  let markRequested
  let release
  const requested = new Promise((resolve) => { markRequested = resolve })
  const ready = new Promise((resolve) => { release = resolve })
  await page.route((url) => url.pathname.endsWith(`/${pageComponent}.vue`) && !url.search, async (route) => {
    markRequested()
    await ready
    await route.continue()
  })
  return { requested, release }
}

test('the 2px bar covers the lazy route chunk and fades once independently of the page transition', { timeout: 45_000 }, async (t) => {
  const page = await open(t)
  const jobs = await holdChunk(page, 'PositionList')
  await page.locator('.home-editorial__links a[href="/jobs"]').click()
  try {
    await jobs.requested
    const bar = page.locator(`${progressSelector}.is-visible:not(.is-complete)`)
    await bar.waitFor()
    assert.equal(new URL(page.url()).pathname, '/')
    assert.deepEqual(await bar.evaluate((element) => {
      const style = getComputedStyle(element)
      return { top: style.top, height: style.height, fade: style.transitionDuration }
    }), { top: '0px', height: '2px', fade: '0.2s' })
  } finally {
    jobs.release()
  }
  await page.waitForURL('**/jobs')
  await page.locator(`${progressSelector}.is-complete`).waitFor()
  await page.waitForFunction(() => window.progressSnapshot)
  assert.deepEqual(await page.evaluate(() => window.progressSnapshot), {
    name: 'portal-progress', oldOpacity: '0', newAnimation: 'none',
  })
  await page.locator(progressSelector).waitFor({ state: 'detached' })
})

test('cancellation of an earlier lazy route leaves the newer route progress active', { timeout: 45_000 }, async (t) => {
  const page = await open(t, 'reduce')
  const jobs = await holdChunk(page, 'PositionList')
  const forum = await holdChunk(page, 'ForumListPage')
  try {
    await page.evaluate(async () => {
      const { default: router } = await import('/src/router/index.js')
      window.firstNavigation = router.push('/jobs')
    })
    await jobs.requested
    await page.evaluate(async () => {
      const { default: router } = await import('/src/router/index.js')
      window.secondNavigation = router.push('/forum')
    })
    await forum.requested
    jobs.release()
    assert.equal(await page.evaluate(async () => Boolean(await window.firstNavigation)), true)

    const bar = page.locator(`${progressSelector}.is-visible:not(.is-complete)`)
    assert.equal(await bar.count(), 1)
    assert.equal(await bar.evaluate((element) => getComputedStyle(element, '::before').transform), 'none')
  } finally {
    jobs.release()
    forum.release()
  }
  assert.equal(await page.evaluate(async () => Boolean(await window.secondNavigation)), false)
  await page.waitForURL('**/forum')
  await page.locator(progressSelector).waitFor({ state: 'detached' })
})
