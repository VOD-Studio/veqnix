let active

export function cancelActiveViewTransition() {
  const current = active
  active = undefined
  current?.cancel()
}

export function beginViewTransition(cancel) {
  cancelActiveViewTransition()
  const current = { cancel }
  active = current
  return () => {
    if (active === current) active = undefined
  }
}
