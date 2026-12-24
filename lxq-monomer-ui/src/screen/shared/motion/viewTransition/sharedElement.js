import { shallowRef, toValue, watch } from 'vue'
import { isReducedMotion } from '../reducedMotion.js'
import { useSharedIntent } from './intent.js'

const candidates = new Map()
const activeIntent = useSharedIntent()
const nameOwner = shallowRef(null)
let releaseName
let waitingImage

function matchesIntent(element, options) {
  const intent = activeIntent.value
  return element.isConnected && !options.optOut
    && options.name === intent.name && String(options.id) === intent.id
    && (options.instance == null || String(options.instance) === intent.instance)
}

function observeImage(image) {
  if (waitingImage?.element === image) return
  waitingImage?.cleanup()
  waitingImage = undefined
  if (!image) return
  const loading = image.getAttribute('loading')
  image.loading = 'eager'
  image.addEventListener('load', syncName)
  waitingImage = {
    element: image,
    cleanup() {
      image.removeEventListener('load', syncName)
      if (loading == null) image.removeAttribute('loading')
      else image.setAttribute('loading', loading)
    }
  }
}

function syncName() {
  const intent = activeIntent.value
  const match = intent && !isReducedMotion()
    ? [...candidates].find(([element, options]) => matchesIntent(element, options))
    : undefined
  const element = match?.[0]
  const pendingImage = element?.tagName === 'IMG' && !(element.complete && element.naturalWidth > 0)
  observeImage(pendingImage ? element : undefined)
  const next = pendingImage ? null : element ?? null
  if (next === nameOwner.value?.element && intent?.name === nameOwner.value?.name) return

  releaseName?.()
  releaseName = undefined
  nameOwner.value = null
  if (!next) return

  const properties = {
    'view-transition-name': `vt-${intent.name}`,
    'view-transition-class': 'portal-shared'
  }
  const savedProperties = Object.keys(properties).map((key) => (
    [key, next.style.getPropertyValue(key), next.style.getPropertyPriority(key)]
  ))
  for (const [key, value] of Object.entries(properties)) next.style.setProperty(key, value)
  releaseName = () => {
    for (const [key, value, priority] of savedProperties) {
      if (value) next.style.setProperty(key, value, priority)
      else next.style.removeProperty(key)
    }
  }
  nameOwner.value = { name: intent.name, element: next }
}

watch(activeIntent, syncName, { flush: 'sync' })

function register(element, options) {
  if (options) candidates.set(element, options)
  else candidates.delete(element)
  if (activeIntent.value) syncName()
}

// A ref for a native DOM element. Pass reactive options as a ref or getter.
export function useSharedElement(options) {
  const element = shallowRef(null)
  watch([element, () => toValue(options)], ([next, nextOptions], _, onCleanup) => {
    if (!next) return
    register(next, nextOptions)
    onCleanup(() => register(next, null))
  }, { deep: true, flush: 'post' })
  return element
}

// Use optOut in the options or v-shared.off on repeated/secondary elements.
function updateDirective(element, { value, modifiers }) {
  register(element, modifiers.off ? null : value)
}

export const vShared = {
  mounted: updateDirective,
  updated: updateDirective,
  beforeUnmount: (element) => register(element, null)
}

export function getSharedElement(name) {
  const owner = nameOwner.value
  return owner?.name === name && owner.element.isConnected ? owner.element : null
}

export function getSharedInstance(element, name, id) {
  const candidate = candidates.get(element)
  if (candidate?.name === name && String(candidate.id) === String(id) && !candidate.optOut) {
    return candidate.instance
  }
}

export function waitForSharedElement(name, timeoutMs, previous) {
  const getDestination = () => {
    const element = getSharedElement(name)
    return element !== previous ? element : null
  }
  const element = getDestination()
  const activation = activeIntent.value
  if (element || activation?.name !== name) return Promise.resolve(element)
  return new Promise((resolve) => {
    const stop = watch([nameOwner, activeIntent], ([, intent]) => {
      const target = getDestination()
      if (intent !== activation) finish(null)
      else if (target) finish(target)
    }, { flush: 'sync' })
    const timeout = setTimeout(() => finish(null), timeoutMs)
    function finish(target) {
      clearTimeout(timeout)
      stop()
      resolve(target)
    }
  })
}
