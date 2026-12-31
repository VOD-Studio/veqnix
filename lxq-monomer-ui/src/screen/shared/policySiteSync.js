import { readAppearancePreferences, syncAppearance, SYSTEM_DARK_QUERY } from './theme/appearance.js'

const EMAIL_PATTERN = /^[^\s@]{1,64}@[^\s@]{1,190}\.[^\s@]{2,32}$/

async function syncPolicySiteInfo() {
  if (typeof globalThis.fetch !== 'function') return
  const base = (import.meta.env?.VITE_SCREEN_BASE_API || '/screen-api').replace(/\/+$/, '')
  try {
    const response = await globalThis.fetch(`${base}/system/site/public`, { credentials: 'omit' })
    if (!response.ok) return
    const body = await response.json()
    const data = body?.data
    if (!data || typeof data !== 'object') return

    const siteName = typeof data.siteName === 'string' ? data.siteName.trim() : ''
    if (siteName) {
      for (const el of document.querySelectorAll('[data-site-name]')) {
        el.textContent = siteName
      }
      const brand = document.querySelector('a.brand')
      if (brand) brand.setAttribute('aria-label', `返回 ${siteName}首页`)
      const pageTitle = document.querySelector('main h1')?.textContent?.trim()
      if (pageTitle) document.title = `${pageTitle} · ${siteName}`
    }

    const email = typeof data.contactEmail === 'string' ? data.contactEmail.trim() : ''
    if (email && EMAIL_PATTERN.test(email)) {
      for (const link of document.querySelectorAll('a[data-site-contact]')) {
        link.href = `mailto:${email}`
        link.textContent = email
      }
    }
  } catch {
    // 保留静态页默认回退文案，不影响脱机或无脚本浏览。
  }
}

const preferences = readAppearancePreferences()
if ((preferences.theme === 'cloud' || (preferences.theme === 'ink' && !/\bYunmenhuApp\b/.test(globalThis.navigator?.userAgent || ''))) && globalThis.document?.documentElement) {
  const system = globalThis.matchMedia?.(SYSTEM_DARK_QUERY)
  const render = () => syncAppearance(preferences, system?.matches)
  render()
  if (preferences.appearance === 'system') system?.addEventListener('change', render)
  const mark = document.querySelector('a.brand img')
  if (mark) mark.src = preferences.theme === 'ink' ? '/images/yundu/cat.svg' : '/images/cloud/mark.svg'
}
syncPolicySiteInfo()
