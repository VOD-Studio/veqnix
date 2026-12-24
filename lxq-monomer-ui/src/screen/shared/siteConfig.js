import { reactive } from 'vue'

/**
 * 公开站点配置（从 GET /system/site/public 惰性加载，无敏感项）。
 * 离线、测试夹具或接口不可用时自动保持默认值，不阻断页面渲染。
 */
export const publicSiteConfig = reactive({
  siteName: 'LXQ 云门户',
  publicOrigin: (import.meta.env?.VITE_SITE_ORIGIN || '').replace(/\/+$/, ''),
  contactEmail: 'contact@example.com',
  signatureLabel: '站长签名',
  loaded: false
})

let inflight = null

export function loadPublicSiteConfig() {
  if (publicSiteConfig.loaded) return Promise.resolve(publicSiteConfig)
  if (inflight) return inflight
  const base = (import.meta.env?.VITE_SCREEN_BASE_API || '/screen-api').replace(/\/+$/, '')
  if (typeof globalThis.fetch !== 'function') return Promise.resolve(publicSiteConfig)
  inflight = globalThis.fetch(`${base}/system/site/public`, { credentials: 'omit' })
    .then((res) => (res.ok ? res.json() : null))
    .then((body) => {
      const data = body?.data
      if (data && typeof data === 'object') {
        if (typeof data.siteName === 'string' && data.siteName.trim()) publicSiteConfig.siteName = data.siteName.trim()
        if (typeof data.publicOrigin === 'string' && data.publicOrigin.trim()) {
          publicSiteConfig.publicOrigin = data.publicOrigin.trim().replace(/\/+$/, '')
        }
        if (typeof data.contactEmail === 'string' && data.contactEmail.trim()) publicSiteConfig.contactEmail = data.contactEmail.trim()
        if (typeof data.signatureLabel === 'string' && data.signatureLabel.trim()) {
          publicSiteConfig.signatureLabel = data.signatureLabel.trim()
        }
        publicSiteConfig.loaded = true
      }
      return publicSiteConfig
    })
    .catch(() => publicSiteConfig)
    .finally(() => { inflight = null })
  return inflight
}
