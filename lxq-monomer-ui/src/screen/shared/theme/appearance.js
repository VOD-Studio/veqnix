const PREVIOUS_APPEARANCE_KEY = 'lxq-portal-appearance:v1'
export const SYSTEM_DARK_QUERY = '(prefers-color-scheme: dark)'
const THEME_STORAGE_KEY = 'lxq-portal-theme'

// The Android shell still uses its existing palette, including on its legacy routes.
const appShell = /\bYunmenhuApp\b/.test(globalThis.navigator?.userAgent || '')
export const APPEARANCE_STORAGE_KEY = appShell ? PREVIOUS_APPEARANCE_KEY : 'lxq-portal-appearance:v2'
export const PORTAL_THEMES = [
  ...(appShell ? [] : [{ value: 'cloud', label: '云朵' }]),
  { value: 'porcelain', label: '轻白' },
  { value: 'ink', label: '水墨' },
  { value: 'tech', label: '科技' }
]
const DEFAULT_PREFERENCES = { theme: PORTAL_THEMES[0].value, appearance: 'light' }

function isTheme(value) {
  return PORTAL_THEMES.some((option) => option.value === value)
}

export function normalizeTheme(value) {
  return isTheme(value) ? value : DEFAULT_PREFERENCES.theme
}

export function nextPortalTheme(value) {
  const index = PORTAL_THEMES.findIndex((option) => option.value === value)
  return PORTAL_THEMES[(index + 1) % PORTAL_THEMES.length]
}

export function normalizeAppearance(value) {
  return value === 'light' || value === 'dark' ? value : 'system'
}

export function readStorage(key) {
  try {
    return globalThis.localStorage?.getItem(key) ?? null
  } catch {
    return null
  }
}

export function writeStorage(key, value) {
  try {
    globalThis.localStorage?.setItem(key, value)
  } catch { /* 当前会话仍可切换。 */ }
}

function readRecord(key) {
  try {
    const value = JSON.parse(readStorage(key))
    if (isTheme(value?.theme)) return { theme: value.theme, appearance: normalizeAppearance(value.appearance) }
  } catch { /* Ignore malformed preferences. */ }
  return null
}

export function readAppearancePreferences() {
  // Keep the parser-blocking script in index.html in sync with the same preference contract.
  const current = readRecord(APPEARANCE_STORAGE_KEY)
  if (current) return current

  // Web v2 starts on Cloud once. Import only brightness, leaving App and old tabs' keys intact.
  const previous = appShell ? null : readRecord(PREVIOUS_APPEARANCE_KEY)
  const legacy = readStorage(THEME_STORAGE_KEY)
  if (!previous && !isTheme(legacy)) return { ...DEFAULT_PREFERENCES }
  const preferences = {
    theme: appShell ? legacy : DEFAULT_PREFERENCES.theme,
    appearance: previous?.appearance ?? 'system'
  }
  writeAppearancePreferences(preferences)
  return preferences
}

export function writeAppearancePreferences(preferences) {
  writeStorage(APPEARANCE_STORAGE_KEY, JSON.stringify(preferences))
  if (appShell) writeStorage(THEME_STORAGE_KEY, preferences.theme)
}

export function resolveAppearance({ theme, appearance }, systemDark) {
  return theme === 'tech' || appearance === 'dark' || (appearance === 'system' && systemDark) ? 'dark' : 'light'
}

export function syncAppearance(preferences, systemDark, root = globalThis.document?.documentElement) {
  const resolved = resolveAppearance(preferences, systemDark)
  if (!root || (appShell && root.dataset.liquid)) return resolved
  if (!appShell && preferences.theme === 'ink') root.dataset.yundu = ''
  else delete root.dataset.yundu
  if (preferences.theme === 'ink') delete root.dataset.portalTheme
  else root.dataset.portalTheme = preferences.theme
  root.dataset.appearance = preferences.appearance
  root.dataset.resolvedAppearance = resolved
  return resolved
}
