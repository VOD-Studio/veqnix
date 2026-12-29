import { computed, onScopeDispose, ref } from 'vue'
import { defineStore } from 'pinia'
import { animateAppearanceRipple, cancelAppearanceRipple, getPendingAppearance } from '@/screen/shared/motion/appearanceRipple'
import {
  SYSTEM_DARK_QUERY,
  nextPortalTheme,
  normalizeAppearance,
  normalizeTheme,
  readAppearancePreferences,
  readStorage,
  resolveAppearance,
  syncAppearance,
  writeAppearancePreferences,
  writeStorage
} from '@/screen/shared/theme/appearance'
import '@/screen/app/styles/appearance-ripple.css'

const AMBIENT_PAUSE_KEY = 'lxq-ambient-paused'
const DECORATION_STORAGE_KEY = 'lxq-portal-decoration'

function normalizeDecoration(value) {
  return value === 'off' || value === 'on' ? value : 'auto'
}

export const useThemeStore = defineStore('portal-theme', () => {
  const stored = readAppearancePreferences()
  const system = globalThis.window?.matchMedia?.(SYSTEM_DARK_QUERY)
  const theme = ref(stored.theme)
  const appearance = ref(stored.appearance)
  const resolvedAppearance = ref(syncAppearance(stored, system?.matches))
  const ambientPaused = ref(readStorage(AMBIENT_PAUSE_KEY) === '1')
  const decoration = ref(normalizeDecoration(readStorage(DECORATION_STORAGE_KEY)))
  const isTech = computed(() => theme.value === 'tech')
  const isInk = computed(() => theme.value === 'ink')
  const isCloud = computed(() => theme.value === 'cloud')
  const isPorcelain = computed(() => theme.value === 'porcelain')
  const isDark = computed(() => resolvedAppearance.value === 'dark')
  const nextThemeLabel = computed(() => nextPortalTheme(theme.value).label)

  function desiredPreferences() {
    return getPendingAppearance() ?? { theme: theme.value, appearance: appearance.value }
  }

  function applyPreferences(next, persist) {
    const changed = next.theme !== theme.value || next.appearance !== appearance.value
    theme.value = next.theme
    appearance.value = next.appearance
    resolvedAppearance.value = syncAppearance(next, system?.matches)
    if (persist || changed) writeAppearancePreferences(next)
  }

  function changePreferences(next, { animated = false, trigger, persist = true } = {}) {
    const changesColors = next.theme !== theme.value || resolveAppearance(next, system?.matches) !== resolvedAppearance.value
    if (animated && changesColors) {
      animateAppearanceRipple({ trigger, preferences: next, apply: () => applyPreferences(next, persist) })
    } else {
      cancelAppearanceRipple()
      applyPreferences(next, persist)
    }
  }

  function setTheme(value) {
    changePreferences({ ...desiredPreferences(), theme: normalizeTheme(value) })
  }

  function setThemeAnimated(value, event) {
    changePreferences({ ...desiredPreferences(), theme: normalizeTheme(value) }, { animated: true, trigger: event?.currentTarget })
  }

  function toggle() {
    setTheme(nextPortalTheme(desiredPreferences().theme).value)
  }

  function toggleAnimated(event, { classic = false } = {}) {
    const current = desiredPreferences().theme
    // 旧版门户顶栏仍按轻白、水墨、科技循环。四种主题都可以在外观设置中选择。
    setThemeAnimated(classic && current === 'tech' ? 'porcelain' : nextPortalTheme(current).value, event)
  }

  function changeAppearance(value, animated, event) {
    const desired = desiredPreferences()
    if (desired.theme === 'tech') return
    changePreferences({ ...desired, appearance: normalizeAppearance(value) }, { animated, trigger: event?.currentTarget })
  }

  function setAppearance(value) {
    changeAppearance(value, false)
  }

  function setAppearanceAnimated(value, event) {
    changeAppearance(value, true, event)
  }

  function onSystemAppearance() {
    const desired = desiredPreferences()
    if (desired.theme !== 'tech' && desired.appearance === 'system') changePreferences(desired, { animated: true, persist: false })
  }

  if (system?.addEventListener) system.addEventListener('change', onSystemAppearance)
  else system?.addListener?.(onSystemAppearance)
  onScopeDispose(() => {
    if (system?.removeEventListener) system.removeEventListener('change', onSystemAppearance)
    else system?.removeListener?.(onSystemAppearance)
    cancelAppearanceRipple()
  })

  function setDecoration(value) {
    decoration.value = normalizeDecoration(value)
    writeStorage(DECORATION_STORAGE_KEY, decoration.value)
  }

  function toggleAmbient() {
    ambientPaused.value = !ambientPaused.value
    writeStorage(AMBIENT_PAUSE_KEY, ambientPaused.value ? '1' : '0')
  }

  return {
    theme, appearance, resolvedAppearance, ambientPaused, decoration, isTech, isInk, isCloud, isPorcelain, isDark, nextThemeLabel,
    setTheme, setThemeAnimated, toggle, toggleAnimated, setAppearance, setAppearanceAnimated, setDecoration, toggleAmbient
  }
})
