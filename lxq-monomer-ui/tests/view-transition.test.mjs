import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createMemoryHistory, createRouter, isNavigationFailure, NavigationFailureType } from 'vue-router'
import { installViewTransitions } from '../src/screen/shared/motion/viewTransition/index.js'
import { markSharedSource } from '../src/screen/shared/motion/viewTransition/intent.js'
import { matchPattern } from '../src/screen/shared/motion/viewTransition/patterns.js'
import { JOB_SCOPE } from '../src/screen/shared/motion/viewTransition/scopes.js'
import { vShared } from '../src/screen/shared/motion/viewTransition/sharedElement.js'

function createTestRouter(paths) {
  return createRouter({
    history: createMemoryHistory(),
    routes: paths.map((path) => ({ path, component: {} })),
  })
}

function createSharedElement() {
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

test('starts a fade after the route chunk loads and lets the update callback commit it', async () => {
  const events = []
  const document = {
    documentElement: { dataset: {} },
    startViewTransition({ types, update }) {
      events.push(['capture-old', types, router.currentRoute.value.path])
      const updateCallbackDone = Promise.resolve().then(update)
      const ready = updateCallbackDone.then(() => {
        events.push(['capture-new', types, router.currentRoute.value.path])
      })
      settled = ready
      return { updateCallbackDone, ready, finished: ready, skipTransition() {} }
    }
  }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: {} },
      { path: '/jobs', component: async () => { events.push('loaded'); return {} } },
    ]
  })
  let settled
  const uninstall = installViewTransitions(router, document)
  try {
    await router.push('/')
    assert.deepEqual(events, [])
    await router.push('/jobs')
    await settled
    assert.deepEqual(events, [
      'loaded',
      ['capture-old', ['fade'], '/'],
      ['capture-new', ['fade'], '/jobs'],
    ])
    assert.deepEqual(document.documentElement.dataset, {})
  } finally {
    uninstall()
  }
})

test('shares only the clicked instance and the matching detail element in either direction', async (t) => {
  const router = createTestRouter(['/jobs', '/job/:id', '/forum'])
  const source = createSharedElement()
  const duplicate = createSharedElement()
  const unrelated = createSharedElement()
  const detail = createSharedElement()
  const optedOut = createSharedElement()
  const listItems = [
    [source, { name: 'job-mark', id: 42, instance: 'results:42' }],
    [duplicate, { name: 'job-mark', id: 42, instance: 'featured:42' }],
    [unrelated, { name: 'job-mark', id: 51, instance: 'results:51' }],
  ]
  const detailItems = [[optedOut, { name: 'job-mark', id: 42, optOut: true }], [detail, { name: 'job-mark', id: 42 }]]
  const allItems = [...listItems, ...detailItems]
  const namedElements = () => allItems.map(([element]) => element.style.getPropertyValue('view-transition-name'))
  const captures = []
  let finished
  const uninstall = installViewTransitions(router, {
    documentElement: { dataset: {} },
    startViewTransition({ types, update }) {
      captures.push([types, ...namedElements()])
      const updateCallbackDone = Promise.resolve().then(update)
      const ready = updateCallbackDone.then(() => captures.push([...namedElements()]))
      finished = ready
      return { updateCallbackDone, ready, finished, skipTransition() {} }
    },
  })
  const removeRender = router.afterEach((to, _from, failure) => {
    if (failure) return
    allItems.forEach(([element]) => vShared.beforeUnmount(element))
    const items = to.path === '/jobs' ? listItems : to.path === '/job/42' ? detailItems : []
    items.forEach(([element, value]) => vShared.mounted(element, { value, modifiers: {} }))
  })
  t.after(() => {
    removeRender()
    uninstall()
    allItems.forEach(([element]) => vShared.beforeUnmount(element))
  })

  await router.push('/jobs')
  markSharedSource('job-mark', 42, JOB_SCOPE, 'results:42')
  assert.deepEqual(namedElements(), ['', '', '', '', ''])
  await router.push('/job/42')
  await finished

  const returned = new Promise((resolve) => {
    const remove = router.afterEach((to) => {
      if (to.path !== '/jobs') return
      remove()
      resolve()
    })
  })
  router.back()
  await returned
  await finished
  assert.deepEqual(captures, [
    [['morph'], 'vt-job-mark', '', '', '', ''],
    ['', '', '', '', 'vt-job-mark'],
    [['morph'], '', '', '', '', 'vt-job-mark'],
    ['vt-job-mark', '', '', '', ''],
  ])
  assert.deepEqual(namedElements(), ['', '', '', '', ''])

  await router.push('/forum')
  await finished
  await router.push('/jobs')
  await finished
  await router.push('/job/42')
  await finished
  assert.deepEqual(captures.at(-2), [['fade'], '', '', '', '', ''])
})

test('skips query and hash changes and both workspaces, and commits after a native exception', async (t) => {
  const router = createTestRouter(['/jobs', '/forum', '/admin', '/admin/index', '/admin/system/user', '/hr', '/hr/positions'])
  const calls = []
  const document = {
    documentElement: { dataset: {} },
    startViewTransition({ types }) {
      calls.push(types)
      throw new TypeError('View Transition options unavailable')
    },
  }
  t.after(installViewTransitions(router, document))
  for (const url of ['/jobs?kw=a', '/jobs?kw=b', '/jobs?kw=b#results', '/admin', '/admin/index', '/admin/system/user', '/hr', '/hr/positions', '/forum']) {
    await router.push(url)
    assert.equal(router.currentRoute.value.fullPath, url)
  }
  assert.deepEqual(calls, [])
  await router.push('/jobs')
  assert.equal(router.currentRoute.value.path, '/jobs')
  assert.deepEqual(calls, [['fade']])
  assert.deepEqual(document.documentElement.dataset, {})
})

test('a second navigation skips a pending capture and can finish normally', async (t) => {
  const router = createTestRouter(['/', '/jobs', '/forum'])
  let notifyStarted
  const started = new Promise((resolve) => { notifyStarted = resolve })
  let skipped = 0
  const document = {
    documentElement: { dataset: {} },
    startViewTransition({ update }) {
      if (!skipped) {
        notifyStarted()
        const pending = new Promise(() => {})
        return {
          updateCallbackDone: pending, ready: pending, finished: pending,
          skipTransition() { skipped += 1 },
        }
      }
      const complete = Promise.resolve().then(update)
      return { updateCallbackDone: complete, ready: complete, finished: complete, skipTransition() {} }
    },
  }
  t.after(installViewTransitions(router, document))
  await router.push('/')
  const interrupted = router.push('/jobs')
  await started
  await router.push('/forum')
  assert.equal(isNavigationFailure(await interrupted, NavigationFailureType.cancelled), true)
  assert.equal(skipped, 1)
  assert.equal(router.currentRoute.value.path, '/forum')
})

test('a missing native update callback does not strand the router guard', { timeout: 3000 }, async (t) => {
  const router = createTestRouter(['/', '/jobs'])
  let skipped = 0
  const document = {
    documentElement: { dataset: {} },
    startViewTransition() {
      const pending = new Promise(() => {})
      return {
        updateCallbackDone: pending, ready: pending, finished: pending,
        skipTransition() { skipped += 1 },
      }
    },
  }
  t.after(installViewTransitions(router, document))
  await router.push('/')
  await router.push('/jobs')
  assert.equal(router.currentRoute.value.path, '/jobs')
  assert.equal(skipped, 1)
  assert.deepEqual(document.documentElement.dataset, {})
})

test('matches route parameters and trailing subtree patterns by segment', () => {
  assert.equal(matchPattern('/forum/$id', '/forum/18', { id: '18' }), true)
  assert.equal(matchPattern('/forum/:id', '/forum/18', { id: '19' }), false)
  assert.equal(matchPattern('/admin/*', '/admin/system/user'), true)
  assert.equal(matchPattern('/admin/*', '/administrator'), false)
})
