import { onMounted, onUnmounted, ref } from 'vue'

const COMPACT_AFTER_PX = 80
const SCROLL_DELTA_PX = 6

export function useScrollCompact() {
  const compact = ref(false)
  let frame = null
  let turningPoint = 0

  function update() {
    frame = null
    const y = Math.max(0, window.scrollY)
    if (compact.value) {
      turningPoint = Math.max(y, turningPoint)
      if (y === 0 || turningPoint - y >= SCROLL_DELTA_PX) {
        compact.value = false
        turningPoint = y
      }
    } else {
      turningPoint = Math.min(y, turningPoint)
      if (y >= COMPACT_AFTER_PX && y - turningPoint >= SCROLL_DELTA_PX) {
        compact.value = true
        turningPoint = y
      }
    }
  }

  function schedule() {
    if (frame === null) frame = window.requestAnimationFrame(update)
  }

  onMounted(() => {
    window.addEventListener('scroll', schedule, { passive: true })
    schedule()
  })

  onUnmounted(() => {
    window.removeEventListener('scroll', schedule)
    if (frame !== null) window.cancelAnimationFrame(frame)
  })

  return compact
}
