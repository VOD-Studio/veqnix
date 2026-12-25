import { inApp } from '@/screen/shared/native'

/**
 * 在 App（YunmenhuApp UA）内交还给旧门户布局与旧页面实现的路由名集合。
 * 提示词 1 先建好分流基础设施（初始为空集，用于验证壳层懒加载隔离）；
 * 提示词 2 起写入需要交还的重度业务路由。
 */
export const LEGACY_APP_ROUTES = new Set([])

export function isLegacyAppRouteName(name) {
  return Boolean(name && LEGACY_APP_ROUTES.has(String(name)))
}

export function useLegacyLayout(route) {
  return inApp && isLegacyAppRouteName(route?.name)
}
