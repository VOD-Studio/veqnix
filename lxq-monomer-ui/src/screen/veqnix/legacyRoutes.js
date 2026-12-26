import { inApp } from '@/screen/shared/native'

/**
 * 在 App（YunmenhuApp UA）内交还给旧门户布局与旧页面实现的路由名集合。
 * 游戏中心、游戏大厅、牌桌、结算和战绩统一由 VeqnixAppShell + Vx* 页面承接。
 * 这里仅保留还没有完成新壳层迁移的页面，避免同一条游戏流程出现两套视觉和交互语言。
 */
export const LEGACY_APP_ROUTES = new Set([
  'PortalChat',
  'AiAssistant',
  'ScreeningFlow',
  'MyResumes'
])

export function isLegacyAppRouteName(name) {
  return Boolean(name && LEGACY_APP_ROUTES.has(String(name)))
}

export function useLegacyLayout(route) {
  return inApp && isLegacyAppRouteName(route?.name)
}
