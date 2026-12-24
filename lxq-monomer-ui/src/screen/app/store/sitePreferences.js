import { defineStore } from 'pinia'
import { computed, reactive, ref, toRefs } from 'vue'
import feedback from '@/utils/feedback'

export const SITE_PREFERENCES_KEY = 'lxq-site-preferences:v1'

// 设置面板与非组件通知入口共用同一份有效偏好。未能保存的选择仅在当前页生效。
const current = reactive({
  desktopNotifyEnabled: true,
  desktopNotifyDetailMode: 'full',
  microphoneEnabled: true
})
const unsaved = reactive({})

function readStored() {
  const raw = localStorage.getItem(SITE_PREFERENCES_KEY)
  if (raw === null) return {}
  try {
    const value = JSON.parse(raw)
    if (value && typeof value === 'object' && !Array.isArray(value)) return value
  } catch { /* 损坏的偏好在下次成功保存时修复 */ }
  return { desktopNotifyDetailMode: 'hidden' }
}

function applyPreferences(stored) {
  const previous = current.desktopNotifyDetailMode
  const prefs = { ...stored, ...unsaved }
  current.desktopNotifyEnabled = prefs.desktopNotifyEnabled !== false
  current.microphoneEnabled = prefs.microphoneEnabled !== false
  // 旧版本没有此字段，保留完整预览。读失败或遇到未知值时一律隐藏。
  current.desktopNotifyDetailMode = prefs.desktopNotifyDetailMode === undefined ||
    prefs.desktopNotifyDetailMode === 'full' ? 'full' : 'hidden'
  if (previous !== current.desktopNotifyDetailMode && current.desktopNotifyDetailMode === 'hidden') {
    globalThis.dispatchEvent?.(new Event('portal:hide-notifications'))
  }
  return current
}

export function readSitePreferences() {
  try {
    return applyPreferences(readStored())
  } catch {
    return applyPreferences({ ...current, desktopNotifyDetailMode: 'hidden' })
  }
}

function savePreference(key, value) {
  try {
    // storage 事件可能尚未到达，不能把本页旧快照覆盖到其他标签页的新设置上。
    const next = { ...readStored(), [key]: value }
    localStorage.setItem(SITE_PREFERENCES_KEY, JSON.stringify(next))
    delete unsaved[key]
    applyPreferences(next)
    return true
  } catch {
    const privacy = key === 'desktopNotifyDetailMode'
    unsaved[key] = privacy ? 'hidden' : value
    readSitePreferences()
    feedback.warning(privacy
      ? '无法保存通知设置，本页已隐藏消息内容。请允许浏览器存储后重试，其他标签页可能仍显示内容。'
      : '无法保存设置，此次更改仅在本页生效。')
    return false
  }
}

if (typeof window !== 'undefined') {
  window.addEventListener('storage', event => {
    if (event.key === SITE_PREFERENCES_KEY || event.key === null) readSitePreferences()
  })
}

export const useSitePreferencesStore = defineStore('sitePreferences', () => {
  const settingsOpen = ref(false)
  return {
    ...toRefs(readSitePreferences()),
    privacyUnsaved: computed(() => unsaved.desktopNotifyDetailMode === 'hidden'),
    settingsOpen,
    openSettings() { settingsOpen.value = true },
    closeSettings() { settingsOpen.value = false },
    setDesktopNotifyEnabled(enabled) { return savePreference('desktopNotifyEnabled', Boolean(enabled)) },
    setDesktopNotifyDetailMode(mode) { return savePreference('desktopNotifyDetailMode', mode === 'full' ? 'full' : 'hidden') },
    setMicrophoneEnabled(enabled) { return savePreference('microphoneEnabled', Boolean(enabled)) }
  }
})
