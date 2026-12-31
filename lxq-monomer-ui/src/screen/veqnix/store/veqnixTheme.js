import { computed, onScopeDispose, ref } from 'vue'
import { defineStore } from 'pinia'
import { glassTheme, ORIGINAL_SEED } from '../design/glassTheme'
import { VEQNIX_PRESETS } from '../design/theme'
import { inApp, nativeRequest } from '@/screen/shared/native'

export const VEQNIX_THEME_KEY = 'veqnix-theme:v1'
const LEGACY_APPEARANCE_KEY = 'lxq-portal-appearance:v1'
const LEGACY_AMBIENT_KEY = 'lxq-ambient-paused'
const SYSTEM_DARK_QUERY = '(prefers-color-scheme: dark)'

function isLowEndDevice() {
  if (typeof navigator === 'undefined') return false
  const mem = Number(navigator.deviceMemory || 0)
  const cores = Number(navigator.hardwareConcurrency || 0)
  if (mem > 0 && mem <= 4) return true
  if (cores > 0 && cores <= 4 && /Android/i.test(navigator.userAgent || '')) return true
  return false
}

function readSaved() {
  let raw = null
  try {
    const str = localStorage.getItem(VEQNIX_THEME_KEY)
    if (str) raw = JSON.parse(str)
  } catch { /* ignore storage errors */ }

  let mode = 'system'
  if (raw && ['light', 'dark', 'system'].includes(raw.mode)) {
    mode = raw.mode
  } else {
    // 一次性从旧门户偏好迁移明暗模式（只读不回写旧键）
    try {
      const legacy = JSON.parse(localStorage.getItem(LEGACY_APPEARANCE_KEY) || 'null')
      if (legacy?.theme === 'tech') mode = 'dark'
      else if (['light', 'dark', 'system'].includes(legacy?.appearance)) mode = legacy.appearance
    } catch { /* ignore */ }
  }

  let ambientPaused = false
  if (raw && typeof raw.ambientPaused === 'boolean') {
    ambientPaused = raw.ambientPaused
  } else {
    try {
      ambientPaused = localStorage.getItem(LEGACY_AMBIENT_KEY) === '1'
    } catch { /* ignore */ }
  }

  const solidGlass = raw && typeof raw.solidGlass === 'boolean'
    ? raw.solidGlass
    : isLowEndDevice()

  const seed = /^#[0-9a-f]{6}$/i.test(raw?.seed || '') ? raw.seed.toUpperCase() : ORIGINAL_SEED

  const scope = raw?.scope === 'wall' ? 'wall' : 'all'
  const texture = Number.isFinite(raw?.texture) ? Math.min(100, Math.max(0, raw.texture)) : 100
  return { seed, mode, solidGlass, ambientPaused, scope, texture }
}

function saveState(state) {
  try {
    localStorage.setItem(VEQNIX_THEME_KEY, JSON.stringify(state))
  } catch { /* ignore storage errors */ }
}

export const useVeqnixThemeStore = defineStore('veqnix-theme', () => {
  const initial = readSaved()
  const seed = ref(initial.seed)
  const scope = ref(initial.scope)
  const texture = ref(initial.texture)
  const mode = ref(initial.mode)
  const solidGlass = ref(initial.solidGlass)
  const ambientPaused = ref(initial.ambientPaused)
  const washPaused = ref(false)
  const forceDark = ref(false) // 狼人杀夜晚牌桌固定深色（SPEC / SCREENS）
  const mq = globalThis.window?.matchMedia?.(SYSTEM_DARK_QUERY)
  const systemDark = ref(Boolean(mq?.matches))

  let bootCached = false
  const appliedKeys = new Set()
  let previousThemeColor = null
  let createdMeta = false

  const isDark = computed(() => {
    if (forceDark.value) return true
    if (mode.value === 'dark') return true
    if (mode.value === 'light') return false
    return systemDark.value
  })

  const tokens = computed(() => glassTheme(seed.value, isDark.value, scope.value, texture.value, solidGlass.value))
  const lightTokens = computed(() => glassTheme(seed.value, false, scope.value, texture.value, solidGlass.value))
  const darkTokens = computed(() => glassTheme(seed.value, true, scope.value, texture.value, solidGlass.value))

  const presetName = computed(() => {
    if (seed.value === ORIGINAL_SEED) return '蓝紫水晶'
    const found = VEQNIX_PRESETS.find((p) => p.seed.toUpperCase() === seed.value.toUpperCase())
    return found ? found.name : seed.value
  })

  function persist() {
    bootCached = true
    saveState({
      seed: seed.value,
      boot: { light: lightTokens.value.bg, dark: darkTokens.value.bg, action: tokens.value.solid },
      scope: scope.value,
      texture: texture.value,
      mode: mode.value,
      solidGlass: solidGlass.value,
      ambientPaused: ambientPaused.value
    })
  }

  function applyTokensToRoot(root, t, dark) {
    root.dataset.liquid = scope.value
    root.dataset.veqnixMode = dark ? 'dark' : 'light'
    root.dataset.appearance = mode.value
    root.dataset.resolvedAppearance = dark ? 'dark' : 'light'
    if (solidGlass.value) root.dataset.veqnixSolidGlass = '1'
    else delete root.dataset.veqnixSolidGlass

    for (const key in t) {
      if (key === 'wash' || key === 'adj') continue
      const prop = `--${key}`
      root.style.setProperty(prop, t[key])
      appliedKeys.add(prop)
    }
    root.style.colorScheme = dark ? 'dark' : 'light'
  }

  function applyToDocument({ notifyNative = true, markShell = true } = {}) {
    if (!inApp || typeof document === 'undefined') return
    const root = document.documentElement
    const t = tokens.value
    if (markShell && !root.dataset.veqnixLegacy) root.dataset.veqnixApp = '1'
    applyTokensToRoot(root, t, isDark.value)

    // 同步原生状态栏/导航栏底色与图标明暗
    if (!bootCached && notifyNative && !forceDark.value) persist()
    const bg = t.bg
    let meta = document.querySelector('meta[name="theme-color"]')
    if (!meta) {
      meta = document.createElement('meta')
      meta.name = 'theme-color'
      document.head.append(meta)
      createdMeta = true
    } else if (previousThemeColor === null) {
      previousThemeColor = meta.content
    }
    meta.content = bg
    if (notifyNative) {
      nativeRequest('theme', { color: bg, dark: isDark.value, accent: t.solid, card: t.card, solidGlass: solidGlass.value, wall: seed.value, texture: texture.value, temporary: forceDark.value }).catch(() => {})
    }
  }

  /**
   * 仅更新 CSS 变量（调色盘拖动中使用），不频繁通知原生、不触发持久化。
   */
  function previewSeed(nextSeed) {
    if (!/^#[0-9a-f]{6}$/i.test(nextSeed || '')) return
    seed.value = nextSeed.toUpperCase()
    if (!inApp || typeof document === 'undefined') return
    applyTokensToRoot(document.documentElement, tokens.value, isDark.value)
  }

  /**
   * 壳层卸载时清理写入到 html 上的所有内联变量与属性，避免污染顶层路由（/resume/share 等）。
   */
  function clearFromDocument({ keepMode = false } = {}) {
    if (typeof document === 'undefined') return
    if (keepMode) return
    const root = document.documentElement
    delete root.dataset.liquid
    delete root.dataset.veqnixApp
    delete root.dataset.veqnixSolidGlass
    delete root.dataset.veqnixMode
    delete root.dataset.resolvedAppearance
    delete root.dataset.appearance
    for (const prop of appliedKeys) {
      root.style.removeProperty(prop)
    }
    appliedKeys.clear()
    root.style.removeProperty('--lxq-boot-action')
    root.style.removeProperty('--lxq-boot-bg')
    root.style.removeProperty('--lxq-boot-fg')
    root.style.removeProperty('color-scheme')
    const meta = document.querySelector('meta[name="theme-color"]')
    if (meta) {
      if (createdMeta) {
        meta.remove()
        createdMeta = false
      } else if (previousThemeColor !== null) {
        meta.content = previousThemeColor
      }
    }
    previousThemeColor = null
  }

  function setSeed(nextSeed, persistFlag = true) {
    if (!/^#[0-9a-f]{6}$/i.test(nextSeed || '')) return
    seed.value = nextSeed.toUpperCase()
    if (persistFlag) persist()
    applyToDocument({ notifyNative: persistFlag })
  }

  function setScope(value) {
    if (!['wall', 'all'].includes(value)) return
    scope.value = value
    persist()
    applyToDocument()
  }

  function setTexture(value, commit = true) {
    if (!Number.isFinite(value)) return
    texture.value = Math.min(100, Math.max(0, value))
    if (commit) persist()
    applyToDocument({ notifyNative: commit })
  }

  function resetGlass() {
    scope.value = 'all'
    texture.value = 100
    setSeed(ORIGINAL_SEED)
  }

  function setMode(nextMode) {
    if (!['light', 'dark', 'system'].includes(nextMode)) return
    mode.value = nextMode
    persist()
    applyToDocument()
  }

  function setSolidGlass(val) {
    solidGlass.value = Boolean(val)
    persist()
    applyToDocument()
  }

  function setAmbientPaused(val) {
    ambientPaused.value = Boolean(val)
    persist()
  }

  function setWashPaused(val) {
    washPaused.value = Boolean(val)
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
    scope, texture, setScope, setTexture, resetGlass,
    seed, mode, solidGlass, ambientPaused, washPaused, forceDark, isDark,
    tokens, lightTokens, darkTokens, presetName,
    applyToDocument, previewSeed, clearFromDocument,
    setSeed, setMode, setSolidGlass, setAmbientPaused, setWashPaused, setForceDark
  }
})
