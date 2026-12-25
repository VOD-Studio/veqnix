import { computed, onScopeDispose, ref } from 'vue'
import { defineStore } from 'pinia'
import { makeTheme, VEQNIX_PRESETS } from '../design/theme'
import { inApp, nativeRequest } from '@/screen/shared/native'

export const VEQNIX_THEME_KEY = 'veqnix-theme:v1'
const SYSTEM_DARK_QUERY = '(prefers-color-scheme: dark)'

function readSaved() {
  try {
    const raw = JSON.parse(localStorage.getItem(VEQNIX_THEME_KEY) || '{}')
    return {
      seed: /^#[0-9a-f]{6}$/i.test(raw.seed || '') ? raw.seed.toUpperCase() : '#1E6FE8',
      mode: ['light', 'dark', 'system'].includes(raw.mode) ? raw.mode : 'system',
      solidGlass: Boolean(raw.solidGlass)
    }
  } catch {
    return { seed: '#1E6FE8', mode: 'system', solidGlass: false }
  }
}

function saveState(state) {
  try {
    localStorage.setItem(VEQNIX_THEME_KEY, JSON.stringify(state))
  } catch { /* ignore storage errors */ }
}

export const useVeqnixThemeStore = defineStore('veqnix-theme', () => {
  const initial = readSaved()
  const seed = ref(initial.seed)
  const mode = ref(initial.mode)
  const solidGlass = ref(initial.solidGlass)
  const forceDark = ref(false) // 狼人杀夜晚牌桌固定深色（SPEC / SCREENS）
  const mq = globalThis.window?.matchMedia?.(SYSTEM_DARK_QUERY)
  const systemDark = ref(Boolean(mq?.matches))

  const isDark = computed(() => {
    if (forceDark.value) return true
    if (mode.value === 'dark') return true
    if (mode.value === 'light') return false
    return systemDark.value
  })

  const tokens = computed(() => makeTheme(seed.value, isDark.value))
  const lightTokens = computed(() => makeTheme(seed.value, false))
  const darkTokens = computed(() => makeTheme(seed.value, true))

  const presetName = computed(() => {
    const found = VEQNIX_PRESETS.find((p) => p.seed.toUpperCase() === seed.value.toUpperCase())
    return found ? found.name : seed.value
  })

  function applyToDocument() {
    if (!inApp || typeof document === 'undefined') return
    const root = document.documentElement
    const t = tokens.value
    root.dataset.veqnixApp = '1'
    root.dataset.veqnixMode = isDark.value ? 'dark' : 'light'
    if (solidGlass.value) root.dataset.veqnixSolidGlass = '1'
    else delete root.dataset.veqnixSolidGlass

    for (const key in t) {
      if (key === 'wash' || key === 'adj') continue
      root.style.setProperty(`--${key}`, t[key])
    }
    root.style.colorScheme = isDark.value ? 'dark' : 'light'

    // 同步原生状态栏/导航栏底色与图标明暗
    const bg = t.bg
    let meta = document.querySelector('meta[name="theme-color"]')
    if (!meta) {
      meta = document.createElement('meta')
      meta.name = 'theme-color'
      document.head.append(meta)
    }
    meta.content = bg
    nativeRequest('theme', { color: bg, dark: isDark.value }).catch(() => {})
  }

  function setSeed(nextSeed, persist = true) {
    if (!/^#[0-9a-f]{6}$/i.test(nextSeed || '')) return
    seed.value = nextSeed.toUpperCase()
    if (persist) saveState({ seed: seed.value, mode: mode.value, solidGlass: solidGlass.value })
    applyToDocument()
  }

  function setMode(nextMode) {
    if (!['light', 'dark', 'system'].includes(nextMode)) return
    mode.value = nextMode
    saveState({ seed: seed.value, mode: mode.value, solidGlass: solidGlass.value })
    applyToDocument()
  }

  function setSolidGlass(val) {
    solidGlass.value = Boolean(val)
    saveState({ seed: seed.value, mode: mode.value, solidGlass: solidGlass.value })
    applyToDocument()
  }

  function setForceDark(val) {
    if (forceDark.value === Boolean(val)) return
    forceDark.value = Boolean(val)
    applyToDocument()
  }

  const onMediaChange = (e) => {
    systemDark.value = Boolean(e.matches)
    if (mode.value === 'system') applyToDocument()
  }
  if (mq?.addEventListener) mq.addEventListener('change', onMediaChange)
  else mq?.addListener?.(onMediaChange)
  onScopeDispose(() => {
    if (mq?.removeEventListener) mq.removeEventListener('change', onMediaChange)
    else mq?.removeListener?.(onMediaChange)
  })

  return {
    seed, mode, solidGlass, forceDark, isDark,
    tokens, lightTokens, darkTokens, presetName,
    applyToDocument, setSeed, setMode, setSolidGlass, setForceDark
  }
})
