import { nextTick } from 'vue'
import { isReducedMotion } from './reducedMotion.js'
import { beginViewTransition } from './viewTransition/active.js'

let activeRipple

export function getPendingAppearance() {
  return activeRipple?.preferences
}

export function cancelAppearanceRipple() {
  activeRipple?.skip(false)
}

// apply 可用于按钮切换和系统主题变化，负责同步写入外观。
export function animateAppearanceRipple({ trigger, preferences, apply }) {
  if (activeRipple) {
    cancelAppearanceRipple()
    apply()
    return
  }
  if (typeof globalThis.document?.startViewTransition !== 'function' || document.hidden || isReducedMotion()) {
    apply()
    return
  }

  const root = document.documentElement
  let edge
  let transition
  let applied = false
  const ripple = { preferences, skip }
  let release
  try {
    release = beginViewTransition(skip)
  } catch {
    apply()
    return
  }
  activeRipple = ripple

  function applyOnce() {
    if (applied) return
    applied = true
    apply()
  }

  function cleanup() {
    if (activeRipple !== ripple) return
    activeRipple = undefined
    release()
    if (edge) {
      edge.remove()
      root.style.removeProperty('--appearance-ripple-x')
      root.style.removeProperty('--appearance-ripple-y')
      root.style.removeProperty('--appearance-ripple-end')
    }
    root.removeAttribute('data-appearance-ripple')
    root.classList.remove('appearance-ripple-freeze')
  }

  function skip(commit = true) {
    if (activeRipple !== ripple) return
    try {
      transition?.skipTransition()
    } catch { /* 跳过失败时仍提交主题并清理。 */ }
    try {
      if (commit) applyOnce()
    } finally {
      cleanup()
    }
  }

  root.setAttribute('data-appearance-ripple', preferences.theme)
  root.classList.add('appearance-ripple-freeze')
  if (preferences.theme !== 'porcelain') {
    const bounds = trigger?.getBoundingClientRect?.()
    const x = bounds ? bounds.left + bounds.width / 2 : window.innerWidth / 2
    const y = bounds ? bounds.top + bounds.height / 2 : window.innerHeight / 2
    const radius = Math.hypot(Math.max(x, window.innerWidth - x), Math.max(y, window.innerHeight - y))
    edge = document.createElement('div')
    edge.className = 'appearance-ripple-edge'
    edge.setAttribute('aria-hidden', 'true')
    root.style.setProperty('--appearance-ripple-x', `${x}px`)
    root.style.setProperty('--appearance-ripple-y', `${y}px`)
    root.style.setProperty('--appearance-ripple-end', `${radius}px`)
  }

  try {
    transition = document.startViewTransition({
      types: ['appearance'],
      async update() {
        if (activeRipple !== ripple) return
        applyOnce()
        if (edge) document.body.append(edge)
        await nextTick()
      }
    })
    transition.ready.then(() => {
      if (activeRipple === ripple) root.classList.remove('appearance-ripple-freeze')
    }, () => skip())
    transition.updateCallbackDone?.catch(() => {})
    transition.finished.then(cleanup, () => skip())
  } catch {
    skip()
  }
}
