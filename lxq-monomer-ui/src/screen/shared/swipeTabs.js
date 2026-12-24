import { inApp } from '@/screen/shared/native'

// Let Android keep its edge gesture, vertical scrolling and native media controls.
const listeners = new WeakMap()
export const vSwipeTabs = {
  mounted(root, { value: selector }) {
    if (!inApp) return
    const controller = new AbortController()
    listeners.set(root, controller)
    const options = { passive: true, signal: controller.signal }
    let start
    root.addEventListener('touchstart', event => {
      start = null
      const touch = event.touches[0]
      if (event.touches.length !== 1 || innerWidth > 767 || touch.clientX < 26 || touch.clientX > innerWidth - 26) return
      if (event.target.closest('input,textarea,[contenteditable],dialog,video,img,.imgstack,[role=slider],.media-grid')) return
      for (let el = event.target; el && el !== root; el = el.parentElement) {
        if (el.scrollWidth > el.clientWidth && /auto|scroll/.test(getComputedStyle(el).overflowX)) return
      }
      start = { x: touch.clientX, y: touch.clientY, time: event.timeStamp }
    }, options)
    root.addEventListener('touchmove', event => {
      if (start && Math.abs(event.touches[0].clientY - start.y) > 36) start = null
    }, options)
    root.addEventListener('touchcancel', () => { start = null }, options)
    root.addEventListener('touchend', event => {
      const origin = start
      start = null
      if (!origin || event.timeStamp - origin.time > 550 || document.querySelector('dialog[open]')) return
      const dx = event.changedTouches[0].clientX - origin.x
      if (Math.abs(dx) < 60 || Math.abs(dx) < 2 * Math.abs(event.changedTouches[0].clientY - origin.y)) return
      const tabs = [...root.querySelectorAll(`${selector} button`)]
      const current = tabs.findIndex(tab => tab.matches('[aria-pressed=true],[aria-selected=true]'))
      if (current >= 0) tabs[current + (dx < 0 ? 1 : -1)]?.click()
    }, options)
  },
  unmounted(root) { listeners.get(root)?.abort() }
}
