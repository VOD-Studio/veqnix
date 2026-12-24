import { computed, isRef, onBeforeUnmount, onMounted, ref, unref, watch } from 'vue'

function numericValue(source) {
  const value = Number(unref(source))
  return Number.isFinite(value) ? value : 0
}

function easeOutExpo(progress) {
  return progress === 1 ? 1 : 1 - 2 ** (-10 * progress)
}

export function useCountUp(source, options = {}) {
  const {
    duration = 1200,
    decimals = 0,
    separator = ',',
    prefix = '',
    suffix = '',
    onlyOnce = true,
    auto = true,
    enabled = true
  } = options

  const targetRef = ref(null)
  const current = ref(numericValue(source))
  const displayValue = computed(() => {
    const fixed = Number(current.value).toFixed(decimals)
    const [integer, fraction] = fixed.split('.')
    const grouped = separator ? integer.replace(/\B(?=(\d{3})+(?!\d))/g, separator) : integer
    return `${prefix}${fraction === undefined ? grouped : `${grouped}.${fraction}`}${suffix}`
  })

  let observer = null
  let frameId = null
  let motionQuery = null
  let isIntersecting = false
  let hasPlayed = false

  const isEnabled = () => Boolean(unref(enabled))
  const reduceMotion = () => Boolean(motionQuery?.matches)

  function stop() {
    if (frameId !== null) cancelAnimationFrame(frameId)
    frameId = null
  }

  function showFinal() {
    stop()
    current.value = numericValue(source)
  }

  function start(explicitTarget) {
    const target = explicitTarget === undefined ? numericValue(source) : Number(explicitTarget)
    if (!Number.isFinite(target)) return
    if (!isEnabled() || reduceMotion() || (onlyOnce && hasPlayed)) {
      current.value = target
      return
    }

    stop()
    const from = 0
    const startedAt = performance.now()
    current.value = from
    const step = (time) => {
      const progress = Math.min(1, (time - startedAt) / Math.max(duration, 1))
      current.value = from + (target - from) * easeOutExpo(progress)
      if (progress < 1) {
        frameId = requestAnimationFrame(step)
      } else {
        frameId = null
        current.value = target
        // 异步数据常以 0 占位；等真实指标到达后仍应有一次完整入场。
        if (target !== 0) hasPlayed = true
      }
    }
    frameId = requestAnimationFrame(step)
  }

  function reset() {
    stop()
    hasPlayed = false
    current.value = 0
  }

  function handleMotionChange() {
    if (reduceMotion()) showFinal()
    else if (isIntersecting && isEnabled() && !hasPlayed) start()
  }

  onMounted(() => {
    motionQuery = window.matchMedia?.('(prefers-reduced-motion: reduce)') || null
    motionQuery?.addEventListener?.('change', handleMotionChange)
    if (!auto || !targetRef.value || !('IntersectionObserver' in window)) {
      isIntersecting = true
      if (isEnabled()) start()
      else showFinal()
      return
    }
    observer = new IntersectionObserver((entries) => {
      isIntersecting = Boolean(entries[0]?.isIntersecting)
      if (isIntersecting && isEnabled() && (!onlyOnce || !hasPlayed)) start()
    }, { threshold: 0.25 })
    observer.observe(targetRef.value)
    if (!isEnabled()) showFinal()
  })

  watch(() => numericValue(source), (value) => {
    if (!isEnabled()) {
      current.value = value
    } else if (isIntersecting) {
      if (onlyOnce && hasPlayed) current.value = value
      else start(value)
    }
  })

  if (isRef(enabled) || typeof enabled === 'function') {
    watch(() => Boolean(unref(enabled)), (active) => {
      if (!active) showFinal()
      else if (isIntersecting && (!onlyOnce || !hasPlayed)) start()
    })
  }

  onBeforeUnmount(() => {
    stop()
    observer?.disconnect()
    motionQuery?.removeEventListener?.('change', handleMotionChange)
  })

  return {
    targetRef,
    current,
    displayValue,
    start,
    reset
  }
}
