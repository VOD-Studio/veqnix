import { readonly, shallowRef } from 'vue'
import { isReducedMotion } from '../reducedMotion.js'
import { matchesAny, routePath } from './patterns.js'

let markedIntent = null
const activeIntent = shallowRef(null)
const exposedIntent = readonly(activeIntent)

export function useSharedIntent() {
  return exposedIntent
}

export function markSharedSource(name, id, scope, instance, edge) {
  if (id == null || isReducedMotion()) return
  markedIntent = {
    name,
    id: String(id),
    scope,
    instance: instance == null ? undefined : String(instance),
    edge
  }
}

export function isSharedLinkClick(event) {
  return !event.defaultPrevented && (event.button == null || event.button === 0)
    && !event.altKey && !event.ctrlKey && !event.metaKey && !event.shiftKey
}

export function intentCovers(intent, from, to) {
  if (!intent) return false
  const params = { id: intent.id, userId: intent.id }
  return matchesAny(intent.scope, routePath(from), params) && matchesAny(intent.scope, routePath(to), params)
}

export function reconcileIntent(from, to) {
  const intent = markedIntent
  const edge = intent?.edge
  if (edge && from === to) return null
  if (!intentCovers(intent, from, to)) markedIntent = null
  else if (edge && from === edge.to && to === edge.from) {
    // A card closes after departure. Return once to the avatar that opened it.
    markedIntent = null
    return edge.returnInstance == null ? null : { ...intent, instance: edge.returnInstance }
  } else if (edge && (from !== edge.from || to !== edge.to)) markedIntent = null
  return markedIntent
}

export function activateSharedIntent(intent) {
  const activation = isReducedMotion() ? null : { ...intent }
  activeIntent.value = activation
  return () => {
    if (activeIntent.value === activation) activeIntent.value = null
  }
}
