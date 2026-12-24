import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createMemoryHistory, createRouter } from 'vue-router'
import { installViewTransitions } from '../src/screen/shared/motion/viewTransition/index.js'
import { markSharedSource } from '../src/screen/shared/motion/viewTransition/intent.js'
import { MOMENT_AVATAR_NAME, MOMENT_SCOPE } from '../src/screen/shared/motion/viewTransition/scopes.js'
import { vShared } from '../src/screen/shared/motion/viewTransition/sharedElement.js'
import { startBrowserTestServer } from './browser-test-server.mjs'
import { installPortalMotionFixtures } from './motion-regression-portal.mjs'

const userId = 701
const moments = '/moments/701'
const transitionName = 'vt-moment-avatar'

function createElement() {
  const styles = new Map()
  return {
    isConnected: true,
    style: {
      getPropertyValue: (key) => styles.get(key) ?? '',
      getPropertyPriority: () => '',
      setProperty: (key, value) => styles.set(key, value),
      removeProperty: (key) => styles.delete(key),
    },
  }
}

test('the intent names only the clicked card, matching hero and clicked return avatar', async (t) => {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: ['/forum/:id', '/moments/:userId'].map((path) => ({ path, component: {} })),
  })
  const selectedPost = '/forum/91'
  const edge = { from: selectedPost, to: moments, returnInstance: 'comment:12' }
  const options = [
    { label: 'profile', instance: 'profile:701:0' },
    { label: 'comment', instance: edge.returnInstance },
    { label: 'duplicate', instance: 'post:91' },
    { label: 'hero' },
    { label: 'hero-copy', optOut: true },
    { label: 'different-user', id: 702, instance: edge.returnInstance },
  ].map(({ label, id = userId, ...value }) => [
    label, createElement(), { name: MOMENT_AVATAR_NAME, id, ...value },
  ])
  const named = () => options.filter(([, element]) => element.style.getPropertyValue('view-transition-name') === transitionName)
    .map(([label]) => label)
  const captures = []
  let finished
  let revealedCard = true
  const removeRender = router.afterEach((to, _from, failure) => {
    if (failure) return
    for (const [, element] of options) vShared.beforeUnmount(element)
    const scene = to.path === selectedPost ? ['comment', 'duplicate', 'different-user'] : ['hero', 'hero-copy']
    if (to.path === selectedPost && revealedCard) scene.push('profile')
    for (const [label, element, value] of options) {
      if (scene.includes(label)) vShared.mounted(element, { value, modifiers: {} })
    }
  })
  const uninstall = installViewTransitions(router, {
    documentElement: { dataset: {} },
    startViewTransition({ types, update }) {
      const call = [types, named()]
      captures.push(call)
      const updateCallbackDone = Promise.resolve().then(update)
      finished = updateCallbackDone.then(() => call.push(named()))
      return { updateCallbackDone, ready: finished, finished, skipTransition() {} }
    },
  })
  t.after(() => {
    uninstall()
    removeRender()
    for (const [, element] of options) vShared.beforeUnmount(element)
  })
  const history = async (forward) => {
    const committed = new Promise((resolve) => {
      const remove = router.afterEach(() => { remove(); resolve() })
    })
    if (forward) router.forward()
    else router.back()
    await committed
    await finished
  }

  await router.push(selectedPost)
  assert.deepEqual(captures, [])
  markSharedSource(MOMENT_AVATAR_NAME, userId, MOMENT_SCOPE, 'profile:701:0', edge)
  assert.deepEqual(named(), [])
  revealedCard = false
  await router.push(moments)
  await finished
  await history(false)
  await history(true)
  assert.deepEqual(captures, [
    [['morph'], ['profile'], ['hero']],
    [['morph'], ['hero'], ['comment']],
    [['fade'], [], []],
  ])
  assert.deepEqual(named(), [])

  await router.push('/moments/702')
  await finished
  assert.deepEqual(captures.at(-1), [['fade'], [], []])
})

function observeTransitions() {
  const start = document.startViewTransition.bind(document)
  const calls = window.avatarTransitions = []
  const snapshot = () => [...document.querySelectorAll('[style]')].flatMap((element) => {
    if (getComputedStyle(element).viewTransitionName !== 'vt-moment-avatar') return []
    if (element.closest('.profile-card')) return ['profile']
    if (element.closest('.moments-hero')) return ['hero']
    if (element.closest('.chat-window__peer-avatar')) return ['chat-peer']
    if (element.closest('.post-detail__head')) return ['forum-author']
    if (element.closest('[data-comment-id]')) return [`comment:${element.closest('[data-comment-id]').dataset.commentId}`]
    return ['unknown']
  })
  document.startViewTransition = ({ types, update }) => {
    const call = { before: snapshot() }
    calls.push(call)
    const transition = start({ types, update: async () => {
      await update()
      call.after = snapshot()
    } })
    transition.ready.then(() => {
      call.types = [...transition.types]
      call.group = document.getAnimations().some((animation) =>
        animation.effect?.pseudoElement === '::view-transition-group(vt-moment-avatar)')
    }, (error) => { call.readyError = String(error) })
    transition.finished.then(() => { call.finished = true }, (error) => { call.finishedError = String(error) })
    return transition
  }
}

async function assertMorph(page, index, before, after) {
  await page.waitForFunction((index) => {
    const call = window.avatarTransitions[index]
    return call?.finished || call?.finishedError
  }, index)
  const result = await page.evaluate((index) => window.avatarTransitions[index], index)
  assert.deepEqual(result, { before: [before], after: [after], types: ['morph'], group: true, finished: true })
  assert.equal(await page.locator('[style*="view-transition-name: vt-moment-avatar"]').count(), 0)
}

test('real chat and forum avatars morph to a matching hero and reverse without duplicate names', { timeout: 150_000 }, async (t) => {
  const { browser, server, baseUrl } = await startBrowserTestServer('shared-avatar')
  t.after(async () => {
    await browser.close()
    await server.close()
  })
  async function pageWithFixtures(options) {
    const context = await browser.newContext(options)
    await installPortalMotionFixtures(context, { baseUrl })
    await context.addInitScript(observeTransitions)
    await context.route('https://fonts.googleapis.com/**', (route) => route.abort())
    await context.route('**/screen-api/api/im/conversation', (route) => route.fulfill({
      json: { code: 200, data: { conversationId: 101, peerUserId: userId, peerUserName: 'lin', peerNickName: '林清' } },
    }))
    await context.route('**/screen-api/forum/browse/posts/91/comments?*', (route) => route.fulfill({
      json: { code: 200, data: { records: [{ commentId: 12, userId, nickName: '林清', floor: 1, content: '同一作者的评论' }] } },
    }))
    return context.newPage()
  }
  const hero = (page) => page.locator('.moments-hero__portrait')
  const momentsButton = (page) => page.locator('.profile-card__moments')
  const chatAvatar = (page) => page.getByRole('button', { name: '查看对方资料' })

  const mobile = await pageWithFixtures({ viewport: { width: 390, height: 844 }, hasTouch: true })
  await mobile.goto(`${baseUrl}${moments}`)
  await hero(mobile).waitFor()
  assert.deepEqual(await mobile.evaluate(() => window.avatarTransitions), [])
  await mobile.getByRole('link', { name: '发消息' }).click()
  await chatAvatar(mobile).waitFor({ timeout: 30_000 })
  await mobile.waitForFunction(() => window.avatarTransitions[0]?.finished)
  await chatAvatar(mobile).click()
  await momentsButton(mobile).click()
  await hero(mobile).waitFor()
  await assertMorph(mobile, 1, 'profile', 'hero')
  assert.equal(await mobile.evaluate(() => matchMedia('(width: 390px)').matches
    && document.documentElement.scrollWidth <= document.documentElement.clientWidth), true)
  await mobile.goBack()
  await chatAvatar(mobile).waitFor()
  await assertMorph(mobile, 2, 'hero', 'chat-peer')
  await mobile.close()

  const desktop = await pageWithFixtures({ viewport: { width: 1440, height: 900 } })
  await desktop.goto(`${baseUrl}/forum/91`)
  const commentAvatar = desktop.locator('[data-comment-id="12"] .app-avatar--action')
  await commentAvatar.click()
  await momentsButton(desktop).click()
  await hero(desktop).waitFor()
  await assertMorph(desktop, 0, 'profile', 'hero')
  await desktop.goBack()
  await commentAvatar.waitFor()
  await assertMorph(desktop, 1, 'hero', 'comment:12')

  await desktop.emulateMedia({ reducedMotion: 'reduce' })
  await desktop.locator('.post-detail__head .app-avatar--action').click()
  await momentsButton(desktop).click()
  await hero(desktop).waitFor()
  assert.equal(await desktop.locator('[style*="view-transition-name: vt-moment-avatar"]').count(), 0)
  assert.equal(await desktop.evaluate(() => window.avatarTransitions.length), 2)
})
