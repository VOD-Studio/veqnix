const PORTAL_PROGRESS_ID = 'portal-route-progress'
// Keep these in step with .portal-route-progress in base.css.
const COMPLETE_MS = 150
const FADE_MS = 200
const isAdminRoute = (path = '') => path === '/admin' || path.startsWith('/admin/')
const prefersReducedMotion = () => window.matchMedia?.('(prefers-reduced-motion: reduce)').matches

let installed = false
let activeTarget
let value = 0
let advanceFrame
let advanceTimer
let fadeTimer
let resetTimer

function element() {
  let node = document.getElementById(PORTAL_PROGRESS_ID)
  if (node) return node
  node = document.createElement('div')
  node.id = PORTAL_PROGRESS_ID
  node.className = 'portal-route-progress'
  node.setAttribute('aria-hidden', 'true')
  document.body.appendChild(node)
  return node
}

function paint(node, nextValue) {
  value = nextValue
  node.style.setProperty('--portal-route-progress', String(nextValue))
}

function stopTimers() {
  window.cancelAnimationFrame(advanceFrame)
  window.clearInterval(advanceTimer)
  window.clearTimeout(fadeTimer)
  window.clearTimeout(resetTimer)
}

function start(to) {
  const alreadyLoading = Boolean(activeTarget)
  activeTarget = to
  if (alreadyLoading) return

  stopTimers()
  const node = element()
  node.classList.remove('is-complete')
  node.classList.add('is-visible')
  if (prefersReducedMotion()) return

  paint(node, 0.06)
  advanceFrame = window.requestAnimationFrame(() => paint(node, 0.24))
  advanceTimer = window.setInterval(() => {
    // Leave room at the end until the route chunk resolves.
    paint(node, Math.min(0.8, value + Math.max(0.012, (0.8 - value) * 0.18)))
    if (value >= 0.8) window.clearInterval(advanceTimer)
  }, 180)
}

function finish(immediate = false) {
  const node = document.getElementById(PORTAL_PROGRESS_ID)
  stopTimers()
  activeTarget = undefined
  if (!node) return
  if (immediate || prefersReducedMotion()) {
    node.remove()
    return
  }
  node.classList.add('is-complete')
  paint(node, 1)
  fadeTimer = window.setTimeout(() => node.classList.remove('is-visible'), COMPLETE_MS)
  resetTimer = window.setTimeout(() => node.remove(), COMPLETE_MS + FADE_MS)
}

function finishTarget(to) {
  if (!activeTarget) return
  const redirectOrigin = activeTarget.redirectedFrom ?? activeTarget
  if (to === activeTarget || to.redirectedFrom === redirectOrigin) finish(isAdminRoute(to.path))
}

export function isPortalNavigationPending() {
  return Boolean(activeTarget)
}

export function installPortalRouteProgress(router) {
  if (installed || typeof document === 'undefined') return
  installed = true
  router.beforeEach((to) => {
    // Vue Router runs global beforeEach before loading entering route components.
    if (isAdminRoute(to.path)) finish(true)
    else start(to)
  })
  router.afterEach(finishTarget)
  router.onError((_error, to) => finishTarget(to))
}
