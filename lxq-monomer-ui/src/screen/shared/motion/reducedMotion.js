const REDUCED_MOTION_QUERY = '(prefers-reduced-motion: reduce)'

function getPreference() {
  return typeof window === 'undefined' ? undefined : window.matchMedia?.(REDUCED_MOTION_QUERY)
}

export function isReducedMotion() {
  return Boolean(getPreference()?.matches)
}

// Notify on changes only. Call isReducedMotion() for the initial preference.
export function onReducedMotionChange(fn) {
  const query = getPreference()
  if (!query) return () => {}

  const onChange = (event) => fn(event.matches)
  if (query.addEventListener) {
    query.addEventListener('change', onChange)
    return () => query.removeEventListener('change', onChange)
  }

  query.addListener?.(onChange)
  return () => query.removeListener?.(onChange)
}

// Cancel animations on the supplied root, its descendants and their pseudo-elements.
export function stopAnimations(root) {
  for (const animation of root?.getAnimations?.({ subtree: true }) ?? []) {
    animation.cancel()
  }
}
