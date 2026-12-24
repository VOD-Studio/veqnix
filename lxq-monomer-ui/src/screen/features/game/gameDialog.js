const triggers = new WeakMap()

function keepFocus(event) {
  if (event.key !== 'Tab') return
  const dialog = event.currentTarget
  const items = [...dialog.querySelectorAll('button, input, select, textarea, summary, a[href], [tabindex]')]
    .filter(item => item.tabIndex >= 0 && !item.matches(':disabled') && item.getClientRects().length)
  const first = items[0] || dialog
  const last = items.at(-1) || dialog
  if (event.target === dialog || event.target === (event.shiftKey ? first : last)) {
    event.preventDefault()
    const next = event.shiftKey ? last : first
    next.focus()
  }
}

export const vGameDialog = {
  mounted(dialog) {
    triggers.set(dialog, document.activeElement)
    dialog.addEventListener('keydown', keepFocus)
    dialog.focus({ preventScroll: true })
  },
  unmounted(dialog) {
    dialog.removeEventListener('keydown', keepFocus)
    const trigger = triggers.get(dialog)
    if (trigger?.isConnected && document.activeElement === document.body) trigger.focus({ preventScroll: true })
    triggers.delete(dialog)
  }
}
