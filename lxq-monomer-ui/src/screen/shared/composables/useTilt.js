import { onBeforeUnmount, onMounted } from 'vue'
import { getMotionTheme } from '@/screen/shared/motion/theme'

/**
 * 科技态鼠标跟随倾斜。selector 为空时直接作用于 rootRef；否则在根容器内事件委托。
 * 只写 transform 所需变量与光标百分比，不触发布局读取以外的同步写入；写入统一进 rAF。
 */
export function useTilt(rootRef, options = {}) {
  const { selector = '', max = 5 } = options
  const ownedTargets = new Set()
  let finePointerQuery = null
  let reducedMotionQuery = null
  let activeTarget = null
  let frameId = 0
  let pending = null

  const canRun = (event) => (
    getMotionTheme() === 'tech'
    && finePointerQuery?.matches
    && !reducedMotionQuery?.matches
    && event?.pointerType !== 'touch'
  )

  function own(target) {
    if (!target || ownedTargets.has(target)) return
    ownedTargets.add(target)
    target.classList.add('fx-tilt-card')
    target.style.setProperty('--fx-perspective', '900px')
    target.style.setProperty('--tilt-x', '0deg')
    target.style.setProperty('--tilt-y', '0deg')
    target.style.setProperty('--mx', '50%')
    target.style.setProperty('--my', '50%')
  }

  function targetFrom(event) {
    const root = rootRef.value
    if (!root) return null
    if (!selector) return root
    const source = event.target instanceof Element ? event.target : null
    const target = source?.closest(selector)
    return target && root.contains(target) ? target : null
  }

  function reset(target = activeTarget) {
    if (!target) return
    if (frameId) cancelAnimationFrame(frameId)
    frameId = 0
    pending = null
    target.classList.remove('is-tilting')
    target.style.setProperty('--tilt-x', '0deg')
    target.style.setProperty('--tilt-y', '0deg')
    target.style.setProperty('--mx', '50%')
    target.style.setProperty('--my', '50%')
    if (target === activeTarget) activeTarget = null
  }

  function flush() {
    frameId = 0
    if (!pending) return
    const { target, tiltX, tiltY, mx, my } = pending
    pending = null
    target.classList.add('is-tilting')
    target.style.setProperty('--tilt-x', `${tiltX.toFixed(2)}deg`)
    target.style.setProperty('--tilt-y', `${tiltY.toFixed(2)}deg`)
    target.style.setProperty('--mx', `${mx.toFixed(2)}%`)
    target.style.setProperty('--my', `${my.toFixed(2)}%`)
  }

  function onPointerMove(event) {
    if (!canRun(event)) {
      reset()
      return
    }
    const target = targetFrom(event)
    if (!target) return
    if (activeTarget && activeTarget !== target) reset(activeTarget)
    activeTarget = target
    own(target)
    const rect = target.getBoundingClientRect()
    if (!rect.width || !rect.height) return
    const x = Math.max(0, Math.min(1, (event.clientX - rect.left) / rect.width))
    const y = Math.max(0, Math.min(1, (event.clientY - rect.top) / rect.height))
    pending = {
      target,
      tiltX: (0.5 - y) * max * 2,
      tiltY: (x - 0.5) * max * 2,
      mx: x * 100,
      my: y * 100
    }
    if (!frameId) frameId = requestAnimationFrame(flush)
  }

  function onPointerOut(event) {
    if (!activeTarget) return
    const related = event.relatedTarget instanceof Node ? event.relatedTarget : null
    if (related && activeTarget.contains(related)) return
    reset(activeTarget)
  }

  function onCapabilityChange() {
    if (!finePointerQuery?.matches || reducedMotionQuery?.matches) reset()
  }

  onMounted(() => {
    const root = rootRef.value
    if (!root) return
    finePointerQuery = window.matchMedia('(hover: hover) and (pointer: fine)')
    reducedMotionQuery = window.matchMedia('(prefers-reduced-motion: reduce)')
    root.style.setProperty('--fx-perspective', '900px')
    if (selector) root.querySelectorAll(selector).forEach(own)
    else own(root)
    root.addEventListener('pointermove', onPointerMove, { passive: true })
    root.addEventListener('pointerout', onPointerOut, { passive: true })
    root.addEventListener('pointerleave', onPointerOut, { passive: true })
    finePointerQuery.addEventListener?.('change', onCapabilityChange)
    reducedMotionQuery.addEventListener?.('change', onCapabilityChange)
  })

  onBeforeUnmount(() => {
    const root = rootRef.value
    if (frameId) cancelAnimationFrame(frameId)
    root?.removeEventListener('pointermove', onPointerMove)
    root?.removeEventListener('pointerout', onPointerOut)
    root?.removeEventListener('pointerleave', onPointerOut)
    root?.style.removeProperty('--fx-perspective')
    finePointerQuery?.removeEventListener?.('change', onCapabilityChange)
    reducedMotionQuery?.removeEventListener?.('change', onCapabilityChange)
    ownedTargets.forEach((target) => {
      target.classList.remove('fx-tilt-card', 'is-tilting')
      ;['--fx-perspective', '--tilt-x', '--tilt-y', '--mx', '--my'].forEach((name) => target.style.removeProperty(name))
    })
    ownedTargets.clear()
    pending = null
    activeTarget = null
  })
}
