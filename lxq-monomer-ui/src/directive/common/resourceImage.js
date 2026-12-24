const records = new WeakMap()

function setState(el, state) {
  const host = el.parentElement
  el.classList.add('fx-resource-image')
  el.classList.toggle('is-resource-loading', state === 'loading')
  el.classList.toggle('is-resource-loaded', state === 'loaded')
  el.classList.toggle('is-resource-error', state === 'error')
  if (!host) return
  host.classList.add('fx-resource-host')
  host.classList.toggle('has-resource-loading', state === 'loading')
  host.classList.toggle('has-resource-error', state === 'error')
}

function settleCachedImage(el) {
  if (!el.complete) return
  setState(el, el.naturalWidth > 0 ? 'loaded' : 'error')
}

function mount(el, binding) {
  const options = binding.value || {}
  if (!el.hasAttribute('loading')) el.loading = options.lazy === false ? 'eager' : 'lazy'
  if (!el.hasAttribute('decoding')) el.decoding = 'async'
  const onLoad = () => setState(el, 'loaded')
  const onError = () => setState(el, 'error')
  records.set(el, { onLoad, onError, host: el.parentElement, src: el.getAttribute('src') })
  el.addEventListener('load', onLoad)
  el.addEventListener('error', onError)
  setState(el, 'loading')
  queueMicrotask(() => settleCachedImage(el))
}

export default {
  mounted: mount,
  updated(el) {
    const record = records.get(el)
    const src = el.getAttribute('src')
    if (!record || record.src === src) return
    record.src = src
    setState(el, 'loading')
    queueMicrotask(() => settleCachedImage(el))
  },
  unmounted(el) {
    const record = records.get(el)
    if (record) {
      el.removeEventListener('load', record.onLoad)
      el.removeEventListener('error', record.onError)
      records.delete(el)
    }
    record?.host?.classList.remove('has-resource-loading', 'has-resource-error')
  }
}
