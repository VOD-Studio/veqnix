import { nextTick } from 'vue'
import { isReducedMotion, onReducedMotionChange } from '../reducedMotion.js'
import { beginViewTransition, cancelActiveViewTransition } from './active.js'
import { activateSharedIntent, reconcileIntent } from './intent.js'
import { resolveViewTransitionTypes } from './rules.js'
import { getSharedElement, waitForSharedElement } from './sharedElement.js'
import { phoneTabs } from '../../data/mobileNav.js'

function tabIndex(route) {
  const query = route.query || {}
  if (route.path === '/me' && query.tab) return -1
  if (route.path === '/chat' && (query.user || query.userId || query.groupId || query.conversationId)) return -1
  return phoneTabs.findIndex(tab => tab.path === route.path)
}

const CAPTURE_TIMEOUT = 500
const SHARED_ELEMENT_TIMEOUT = 300

export function installViewTransitions(router, document = globalThis.document) {
  if (!document) return () => {}

  const root = document.documentElement
  let activeRoute

  const removeBeforeEach = router.beforeEach(() => activeRoute?.cancel())
  const stopWatchingMotion = onReducedMotionChange((reduce) => {
    if (reduce) cancelActiveViewTransition()
  })

  // Vue Router resolves lazy route components and runs the entry guards before beforeResolve.
  const removeBeforeResolve = router.beforeResolve((to, from) => {
    if (to.path !== from.path) cancelActiveViewTransition()
    const intent = reconcileIntent(from.path, to.path)
    const types = resolveViewTransitionTypes({ to, from, intent })
    if (!types || isReducedMotion() || document.visibilityState === 'hidden') return

    const appFade = root.dataset.appInput && types[0] === 'fade'
    const start = appFade ? tabIndex(from) : -1
    const end = appFade ? tabIndex(to) : -1
    // 底栏切页由新旧视图共同横滑，页面内部不再重复播放入场动画。
    if (start >= 0 && end >= 0 && document.defaultView?.matchMedia('(max-width: 767px)').matches) {
      to.meta.appTabDirection = end > start ? 'forward' : 'back'
    }
    const tabDirection = to.meta.appTabDirection
    if (typeof document.startViewTransition !== 'function') {
      if (tabDirection) to.meta.appTabFallback = true
      return
    }

    let allowCommit
    let reportCommit
    const commitGate = new Promise((resolve) => { allowCommit = resolve })
    const committed = new Promise((resolve) => { reportCommit = resolve })
    const navigation = { to, reportCommit, cancel }
    const release = beginViewTransition(cancel)
    let captureTimer
    let transition
    let clearSharedNames
    let sharedSource
    activeRoute = navigation

    function cleanup() {
      clearTimeout(captureTimer)
      clearSharedNames?.()
      release()
      if (activeRoute === navigation) {
        delete root.dataset.portalRouteTransition
        delete root.dataset.appTabDirection
        delete root.dataset.appNavDirection
        activeRoute = undefined
      }
    }

    function cancel() {
      if (activeRoute !== navigation) return
      if (tabDirection && router.currentRoute.value !== to) to.meta.appTabFallback = true
      allowCommit()
      reportCommit(false)
      try {
        transition?.skipTransition()
      } catch { /* 跳过失败时仍然放行路由并清理。 */ }
      cleanup()
    }

    async function update() {
      clearTimeout(captureTimer)
      allowCommit()
      if (!await committed) return
      await nextTick()
      if (!clearSharedNames || activeRoute !== navigation) return

      // The morph target may be rendered by a view's data request after its first DOM update.
      const target = await waitForSharedElement(intent.name, SHARED_ELEMENT_TIMEOUT, sharedSource)
      if (target || activeRoute !== navigation) return
      clearSharedNames()
      root.dataset.portalRouteTransition = 'fade'
      transition?.types?.delete?.('morph')
      transition?.types?.add?.('fade')
    }

    try {
      if (types[0] === 'morph') {
        clearSharedNames = activateSharedIntent(intent)
        sharedSource = getSharedElement(intent.name)
        if (!sharedSource) {
          clearSharedNames()
          clearSharedNames = undefined
          types[0] = 'fade'
        }
      }
      root.dataset.portalRouteTransition = types[0]
      if (tabDirection) {
        root.dataset.appTabDirection = tabDirection
      } else if (appFade) {
        if (start >= 0 && end < 0) {
          root.dataset.appNavDirection = 'push'
        } else if (start < 0 && end >= 0) {
          root.dataset.appNavDirection = 'pop'
        } else if (to.path.startsWith(from.path + '/')) {
          root.dataset.appNavDirection = 'push'
        } else if (from.path.startsWith(to.path + '/')) {
          root.dataset.appNavDirection = 'pop'
        }
      }
      captureTimer = setTimeout(cancel, CAPTURE_TIMEOUT)
      // 旧版 Android WebView 只支持回调形式。底栏方向由 CSS 控制，无需 types。
      transition = document.startViewTransition(tabDirection ? update : { types, update })
      if (tabDirection) to.meta.appTabFinished = transition.finished.catch(() => {})
      transition.updateCallbackDone.catch(cancel)
      transition.ready.catch(cancel)
      transition.finished.then(cleanup, cancel)
    } catch {
      cancel()
    }
    return commitGate
  })

  const removeAfterEach = router.afterEach((to, _from, failure) => {
    if (activeRoute?.to !== to) return
    if (failure) activeRoute.cancel()
    else activeRoute.reportCommit(true)
  })
  const removeOnError = router.onError((_error, to) => {
    if (activeRoute?.to === to) activeRoute.cancel()
  })

  return () => {
    activeRoute?.cancel()
    removeBeforeEach()
    removeBeforeResolve()
    removeAfterEach()
    removeOnError()
    stopWatchingMotion()
  }
}
