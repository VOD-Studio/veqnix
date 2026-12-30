import { ref, watch } from 'vue'
import { faceByToken, splitFaces, spriteStyle } from './catalog'
import { propArt } from './props'
import { tracks } from './tracks'
import './props.css'
import './faces.css'

const prefKey = 'im-face-motion'
export const motionEnabled = ref(true)
try { motionEnabled.value = localStorage.getItem(prefKey) !== 'off' } catch { /* session only */ }
const reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
const running = new Map()
const scenes = new Map()
const alternate = import.meta.glob('./art/*2.webp', { eager: true, import: 'default', query: '?url' })
const loaded = new Map()

// 弱网下保持第一帧可见，第二帧解码成功才切换。只请求实际播放过的图集。
function loadFrame(sheet) {
  if (loaded.has(sheet)) return loaded.get(sheet)
  const image = new Image()
  image.src = alternate['./art/' + sheet + '2.webp']
  const ready = image.decode().then(() => image.src, () => {
    loaded.delete(sheet)
    return null
  })
  loaded.set(sheet, ready)
  return ready
}

function stop(el) {
  const state = running.get(el)
  if (!state) return
  state.animations.forEach(animation => animation.cancel())
  clearTimeout(state.timer)
  el.classList.remove('is-playing')
  running.delete(el)
}

function stopScene(host) {
  const state = scenes.get(host)
  if (!state) return
  clearTimeout(state.timer)
  state.cancel?.()
  state.shake?.cancel()
  scenes.delete(host)
}

function stopAll() {
  running.forEach((_, el) => stop(el))
  scenes.forEach((_, host) => stopScene(host))
}
watch(motionEnabled, enabled => {
  try { localStorage.setItem(prefKey, enabled ? 'on' : 'off') } catch { /* session only */ }
  if (!enabled) stopAll()
})
reduced.addEventListener?.('change', stopAll)

function playScene(el, face, host) {
  stopScene(host)
  const state = { anchor: el }
  scenes.set(host, state)
  const module = import('./effects').catch(() => null)
  state.timer = setTimeout(async () => {
    const fx = await module
    if (scenes.get(host) !== state) return
    if (!fx || !el.isConnected || !host.clientWidth) return stopScene(host)
    state.cancel = fx.playFX(host, el, face.fx)
    if (face.name === '炸弹') {
      const area = host.querySelector('.chat-window__messages') || el
      state.shake = area.animate([0, -5, 6, -4, 3, -1, 0].map(x => ({
        transform: 'translate(' + x + 'px,' + (-x * .45) + 'px)'
      })), { duration: 330 })
    }
    state.timer = setTimeout(() => stopScene(host), 2500)
  }, face.delay)
}

export function playFace(el, effects = false) {
  const face = faceByToken(el?.dataset.face)
  if (!face || !motionEnabled.value || reduced.matches || !el.animate || !el.isConnected) return
  stop(el)
  const animations = []
  const [duration, changes, frames] = tracks[face.motion] || [1600]
  if (frames) {
    animations.push(el.animate(frames.map(([offset, y, r = 0, x = 0]) => ({
      offset, transform: 'translate(' + x + '%,' + y + '%) rotate(' + r + 'deg)'
    })), duration))
    const keys = changes.map((offset, index) => ({ offset, opacity: index % 2, easing: 'steps(1, end)' }))
    if (keys[0].offset > 0) keys.unshift({ offset: 0, opacity: 1, easing: 'steps(1, end)' })
    keys.push({ offset: 1, opacity: 1 })
    loadFrame(face.sheet).then(url => {
      if (!url || running.get(el)?.animations !== animations || !el.isConnected) return
      el.lastElementChild.style.backgroundImage = 'url("' + url + '")'
      for (const [index, sprite] of Array.from(el.children).entries()) {
        const cycle = sprite.animate(index ? keys.map(k => ({ ...k, opacity: 1 - k.opacity })) : keys, duration)
        cycle.currentTime = animations[0].currentTime
        animations.push(cycle)
      }
    })
  } else {
    void el.offsetWidth
  }
  el.classList.add('is-playing')
  running.set(el, { animations, timer: setTimeout(() => stop(el), duration + 30) })
  const host = effects && el.closest('.chat-window__history-area, .im-face-preview')
  if (host && face.fx) playScene(el, face, host)
}

// Only packaged artwork can reach the SVG helper. Message text is always inserted as text nodes.
function paint(el, face) {
  if (!face || el.dataset.face === face.token) return
  dispose(el)
  el.classList.add('im-face')
  el.dataset.face = face.token
  el.dataset.sheet = face.sheet
  el.dataset.cell = face.cell
  if (face.sheet === 'prop') {
    el.innerHTML = propArt(face.cell)
  } else {
    const sprite = el.ownerDocument.createElement('span')
    Object.assign(sprite.style, spriteStyle(face))
    el.replaceChildren(sprite, sprite.cloneNode())
  }
}

function dispose(el) {
  stop(el)
  scenes.forEach((state, host) => { if (state.anchor === el) stopScene(host) })
}
export const vFace = {
  mounted: (el, binding) => paint(el, binding.value),
  updated: (el, binding) => paint(el, binding.value),
  beforeUnmount: dispose
}

const rendered = new WeakMap()
function bindText(el, binding) {
  const { text, animate } = binding.value
  const previous = rendered.get(el)
  if (previous?.text !== text) {
    previous?.items.forEach(dispose)
    const items = []
    rendered.set(el, { text, items })
    if (!text?.includes('·')) return
    const doc = el.ownerDocument
    const walker = doc.createTreeWalker(el, 4)
    const nodes = []
    while (walker.nextNode()) {
      const node = walker.currentNode
      if (node.data.includes('·') && !node.parentElement.closest('a,code,pre,button,.message-row__mention')) nodes.push(node)
    }
    for (const node of nodes) {
      const parts = splitFaces(node.data)
      if (!parts.some(p => p.face)) continue
      const fragment = doc.createDocumentFragment()
      for (const { text: part, face } of parts) {
        if (!face) { fragment.append(part); continue }
        const button = doc.createElement('button')
        button.type = 'button'
        button.className = 'im-face-replay'
        button.title = '重播' + face.name
        button.setAttribute('aria-label', button.title)
        const icon = doc.createElement('span')
        paint(icon, face)
        const label = doc.createElement('span')
        label.textContent = part
        button.append(icon, label)
        button.onclick = event => { event.stopPropagation(); playFace(icon, true) }
        fragment.append(button)
        items.push(icon)
      }
      node.replaceWith(fragment)
    }
  }
  if (animate && !binding.oldValue?.animate) {
    const items = rendered.get(el).items.slice(0, 6)
    items.forEach((item, idx) => playFace(item, idx === items.length - 1))
  }
}

// Mount only on v-text or sanitized v-html leaves, never on Vue-managed child components.
export const vFaceText = {
  mounted: bindText,
  updated: bindText,
  beforeUnmount(el) { rendered.get(el)?.items.forEach(dispose); rendered.delete(el) }
}
