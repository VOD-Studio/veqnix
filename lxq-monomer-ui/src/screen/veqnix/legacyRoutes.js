import { inApp } from '@/screen/shared/native'

/**
 * 在 App（YunmenhuApp UA）内交还给旧门户布局与旧页面实现的路由名集合。
 * 覆盖重度业务领域：聊天（全部形态）、智能助手、五款游戏牌桌与战绩、筛选流程、我的简历。
 * 其余页面继续由 VeqnixAppShell + Vx* 页面承接。
 */
export const LEGACY_APP_ROUTES = new Set([
  'PortalChat',
  'AiAssistant',
  'PortalGameRoom',
  'PortalDdzRoom',
  'PortalMahjongRoom',
  'PortalNmsRoom',
  'PortalWerewolfRoom',
  'PortalGameHistory',
  'PortalDdzHistory',
  'PortalMahjongHistory',
  'PortalNmsHistory',
  'PortalWerewolfHistory',
  'ScreeningFlow',
  'MyResumes'
])

export function isLegacyAppRouteName(name) {
  return Boolean(name && LEGACY_APP_ROUTES.has(String(name)))
}

export function useLegacyLayout(route) {
  return inApp && isLegacyAppRouteName(route?.name)
}
