import { $ } from './hud.js'
export function controls(audio, action) {
  const held = new Set(),
    pointers = new Map()
  let music = true,
    sfx = true,
    drag = null,
    orbit = 0
  const bindings = {
    KeyW: 'ride',
    ArrowUp: 'ride',
    KeyA: 'left',
    ArrowLeft: 'left',
    KeyS: 'brake',
    ArrowDown: 'brake',
    KeyD: 'right',
    ArrowRight: 'right',
    KeyE: 'steal',
    Space: 'kick',
    KeyF: 'kick',
    ShiftLeft: 'boost',
    ShiftRight: 'boost',
    KeyB: 'bell',
    Escape: 'pause',
    KeyP: 'pause',
    KeyM: 'music',
    KeyR: 'retry',
    Enter: 'enter'
  }
  const down = (k) => held.has(k) || Array.from(pointers.values()).includes(k)
  const local = (k, v) => {
    try {
      if (v === undefined) return localStorage.getItem(k)
      localStorage.setItem(k, v)
    } catch {}
  }
  function refresh() {
    audio.setMusic(music)
    audio.setSound(sfx)
    $('music').classList.toggle('off', !music)
    $('music').setAttribute('aria-pressed', music + '')
    $('tune').textContent = music ? '音乐开' : '音乐关'
    $('sfx').textContent = sfx ? '音效开' : '音效关'
    $('tune').setAttribute('aria-pressed', String(music))
    $('sfx').setAttribute('aria-pressed', String(sfx))
    $('tune').classList.toggle('off', !music)
    $('sfx').classList.toggle('off', !sfx)
  }
  music = local('vice_music') !== 'off'
  sfx = local('vice_sound') !== 'off'
  refresh()
  function soundPanel(open) {
    $('soundPanel').hidden = !open
    $('controls').setAttribute('aria-expanded', String(open))
    $('sheet').scrollTop = 0
    $(open ? 'tune' : 'controls').focus({preventScroll:true})
  }
  $('controls').onclick = () => soundPanel(true)
  $('backToPause').onclick = () => soundPanel(false)

  function press(k) {
    if (k === 'pause' && !$('soundPanel').hidden) {
      soundPanel(false)
      return
    }
    if (k === 'music' || k === 'tune') {
      music = !music
      local('vice_music', music ? 'on' : 'off')
      refresh()
      audio.play('select')
      return
    }
    if (k === 'sfx') {
      sfx = !sfx
      local('vice_sound', sfx ? 'on' : 'off')
      refresh()
      audio.play('select')
      return
    }
    if (k === 'bell') {
      audio.play('bell')
      return
    }
    action(k)
  }
  const show = () =>
    document
      .querySelectorAll('[data-key]')
      .forEach((el) => el.classList.toggle('active', down(el.dataset.key)))
  const touch = () => document.body.classList.add('touch')
  if (matchMedia('(pointer:coarse)').matches || (navigator.maxTouchPoints > 0 && innerWidth < 900)) touch()
  addEventListener(
    'pointerdown',
    (ev) => {
      audio.unlock()
      if (ev.pointerType === 'touch') touch()
    },
    { capture: true }
  )
  addEventListener('keydown', (ev) => {
    if (ev.ctrlKey || ev.metaKey || ev.altKey) return
    const k = bindings[ev.code]
    if (!k) return
    audio.unlock()
    if (
      (k === 'enter' || ev.code === 'Space') &&
      document.activeElement?.tagName === 'BUTTON' &&
      !$('overlay').hidden
    )
      return
    ev.preventDefault()
    if (ev.repeat) return
    held.add(k)
    press(k)
    show()
  })
  addEventListener('keyup', (e) => {
    const k = bindings[e.code]
    if (!k) return
    held.delete(k)
    show()
  })
  for (const k of ['music', 'pause', 'resume', 'reset', 'bell', 'sfx', 'tune']) {
    $(k).addEventListener('click', (e) => {
      audio.unlock()
      e.currentTarget.blur()
      press(k)
    })
  }
  for (const el of document.querySelectorAll('[data-key]')) {
    el.addEventListener('pointerdown', (e) => {
      e.preventDefault()
      e.stopPropagation()
      el.setPointerCapture(e.pointerId)
      let k = el.dataset.key
      pointers.set(e.pointerId, k)
      press(k)
      show()
    })
    el.addEventListener('click', (e) => {
      if (e.detail === 0) press(el.dataset.key)
    })
    el.addEventListener('lostpointercapture', (e) => {
      pointers.delete(e.pointerId)
      show()
    })
  }
  const screen = $('scene')
  screen.addEventListener('pointerdown', (e) => {
    screen.setPointerCapture(e.pointerId)
    if (e.button === 2) {
      press('steal')
      return
    }
    if (e.button === 1) {
      press('bell')
      return
    }
    drag = { id: e.pointerId, x: e.clientX, angle: orbit, moved: false, touch: e.pointerType === 'touch' }
  })
  screen.addEventListener('pointermove', (e) => {
    if (e.pointerId !== drag?.id) return
    const dx = e.clientX - drag.x
    if (Math.abs(dx) > 6) drag.moved = true
    if (drag.moved) orbit = drag.angle - (dx / Math.max(440, innerWidth)) * Math.PI * 1.92
  })
  const release = (e) => {
    if (pointers.delete(e.pointerId)) show()
    if (e.pointerId === drag?.id) {
      if (!drag.moved && !drag.touch && e.type === 'pointerup') press('kick')
      drag = null
    }
  }
  for (let t of ['pointerup', 'pointercancel']) addEventListener(t, release)
  addEventListener('contextmenu', (e) => e.preventDefault())
  function clear() {
    held.clear()
    pointers.clear()
    drag = null
    orbit = 0
    show()
  }
  addEventListener('blur', () => {
    clear()
    action('background')
  })
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) {
      clear()
      action('background')
    }
  })
  return {
    down,
    clear,
    getOrbit(dt) {
      if (!drag) orbit *= Math.exp(-dt * 6)
      return orbit
    }
  }
}
