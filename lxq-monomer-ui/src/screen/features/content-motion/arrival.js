import { isReducedMotion, onReducedMotionChange } from '@/screen/shared/motion/reducedMotion'
import { getMotionTheme } from '@/screen/shared/motion/theme'

const waiting = new Map()
const running = new Map()
const homeArrived = new WeakSet()
let observer
let unsubscribeMotion
let watchingVisibility = false

const inkFrames = [
  { opacity: .42, translate: '0 16px', scale: '.988' },
  { opacity: .95, translate: '0 -1px', scale: '1', offset: .73 },
  { opacity: 1, translate: '0 0', scale: '1' }
]
const techFrames = [
  { opacity: .46, translate: '0 10px' },
  { opacity: .8, translate: '0 4px', offset: .4 },
  { opacity: 1, translate: '0 0' }
]
const porcelainFrames = [
  { opacity: .7, translate: '0 4px' },
  { opacity: 1, translate: '0 0' }
]

function homeFrames(tech, intro) {
  const start = { opacity: .42, translate: `0 ${tech ? 10 : 16}px`, scale: '.988' }
  const end = { opacity: 1, translate: '0 0', scale: '1' }
  // Blur only the small first-screen elements. Long sections stay on the compositor.
  if (!tech && intro) {
    start.filter = 'blur(.65px)'
    end.filter = 'blur(0px)'
  }
  return [start, end]
}

function closeObserverIfIdle() {
  if (!waiting.size) {
    observer?.disconnect()
    observer = null
  }
  if (waiting.size || running.size) return
  unsubscribeMotion?.()
  unsubscribeMotion = undefined
  if (!watchingVisibility) return
  document.removeEventListener('visibilitychange', stopForVisibility)
  watchingVisibility = false
}

function stopArrival(element) {
  if (waiting.delete(element)) observer?.unobserve(element)
  const arrival = running.get(element)
  running.delete(element)
  arrival?.animation.cancel()
  element.removeEventListener('focusin', stopForFocus)
  delete element.dataset.contentArrival
  closeObserverIfIdle()
}

function stopForPreference(reduced) {
  if (!reduced) return
  for (const [element, arrival] of waiting) {
    if (arrival.home) homeArrived.add(element)
    stopArrival(element)
  }
  for (const element of running.keys()) stopArrival(element)
}

function stopForVisibility() {
  if (!document.hidden) return
  for (const [element, arrival] of running) {
    if (arrival.home) stopArrival(element)
  }
}

function stopForFocus(event) {
  const element = event.currentTarget
  if (waiting.get(element)?.home) homeArrived.add(element)
  stopArrival(element)
}

function play(element, { order, home, intro, phone }) {
  if (isReducedMotion() || element.contains(document.activeElement) || document.hidden) {
    stopArrival(element)
    return
  }
  const theme = getMotionTheme()
  const tech = theme === 'tech'
  const legacyMotion = {
    duration: tech ? 450 : 620,
    delay: order * (tech ? 34 : 45),
    easing: tech ? 'cubic-bezier(.18,.72,.3,1)' : 'cubic-bezier(.22,.68,.35,1)'
  }
  const porcelain = theme === 'porcelain'
  const frames = phone || porcelain ? porcelainFrames : home ? homeFrames(tech, intro) : tech ? techFrames : inkFrames
  const style = phone && getComputedStyle(element)
  const motion = phone ? {
    duration: parseFloat(style.getPropertyValue('--motion-duration-270ms')),
    delay: order * parseFloat(style.getPropertyValue('--motion-duration-35ms')),
    easing: style.getPropertyValue('--motion-ark-ease-fluid').trim()
  } : porcelain ? { duration: 180, delay: order * 24, easing: 'ease-out' } : legacyMotion
  element.dataset.contentArrival = theme
  const animation = element.animate(frames, { ...motion, fill: 'backwards' })
  running.set(element, { animation, home })
  element.addEventListener('focusin', stopForFocus)
  function finish() {
    if (running.get(element)?.animation === animation) stopArrival(element)
  }
  animation.finished.then(finish, finish)
}

function onIntersect(entries) {
  for (const entry of entries) {
    const element = entry.target
    const arrival = waiting.get(element)
    if (!arrival || !entry.isIntersecting || (arrival.home && entry.intersectionRatio < .08)) continue
    waiting.delete(element)
    observer?.unobserve(element)
    if (arrival.home) homeArrived.add(element)
    play(element, arrival)
  }
  closeObserverIfIdle()
}

function observe(element, arrival) {
  unsubscribeMotion ??= onReducedMotionChange(stopForPreference)
  waiting.set(element, { ...arrival, order: arrival.phone ? arrival.order : (Number(arrival.order) || 0) % 3 })
  observer ??= new IntersectionObserver(onIntersect, { threshold: .08, rootMargin: '0px 0px -28px' })
  observer.observe(element)
}

// Each element arrives once. Its layout and content are present before observation.
export const vContentArrival = {
  mounted(element, binding) {
    if (binding.value === false || !window.IntersectionObserver || !element.animate || isReducedMotion()) return
    const phone = document.documentElement.matches('html.portal-shell[data-app-input]') &&
      window.matchMedia('(max-width: 767px)').matches &&
      element.matches('.forum-card, .music-card, .music-tracks__row, .position-list__entry')
    const order = Number(binding.value) || 0
    if (phone && order >= 6) return
    observe(element, { order, phone })
  },
  beforeUnmount: stopArrival
}

function syncHomeArrival(element, { value: options }) {
  if (!options) {
    // The site footer persists as the router moves to and from the homepage.
    stopArrival(element)
    homeArrived.delete(element)
    return
  }
  if (options.paused || isReducedMotion() || element.contains(document.activeElement)) {
    stopArrival(element)
    homeArrived.add(element)
    return
  }
  if (homeArrived.has(element) || waiting.has(element) || !window.IntersectionObserver || !element.animate) return
  if (!watchingVisibility) {
    document.addEventListener('visibilitychange', stopForVisibility)
    watchingVisibility = true
  }
  element.addEventListener('focusin', stopForFocus)
  observe(element, { order: options.order, intro: options.intro, home: true })
}

export const vHomeArrival = {
  mounted: syncHomeArrival,
  updated: syncHomeArrival,
  beforeUnmount: stopArrival
}
