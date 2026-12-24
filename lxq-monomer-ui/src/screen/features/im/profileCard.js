import { reactive } from 'vue'
import { useImStore } from '@/screen/app/store/im'
import { getToken } from '@/screen/shared/api/token'

/**
 * 门户级资料卡单例（2026-09-21）：排行榜/论坛/游戏大厅/对局房间等公共位置
 * 点击用户头像弹出与聊天页同一张 ProfileCard。宿主组件挂在 SiteLayout，
 * 任意页面只需 `openProfileCard(userId, event)`，无需各自装配卡片实例。
 */
const state = reactive({ visible: false, loading: false, profile: null, x: 0, y: 0, trigger: null })
let request = 0

export function usePortalProfileCard() {
  return state
}

/**
 * 在点击坐标附近弹出用户资料卡。
 * 未登录（匿名论坛浏览）与虚拟用户（游戏机器人负数 ID）静默忽略。
 */
export async function openProfileCard(userId, event) {
  const id = Number(userId)
  if (!Number.isFinite(id) || id <= 0 || !getToken()) return
  const opening = ++request
  state.trigger = event?.currentTarget || null
  const box = event?.detail === 0 ? state.trigger?.getBoundingClientRect() : null
  state.x = box ? box.left + box.width / 2 : event?.clientX ?? window.innerWidth / 2
  state.y = box ? box.top + box.height / 2 : event?.clientY ?? 120
  state.visible = true
  state.loading = true
  state.profile = null
  try {
    const profile = await useImStore().loadUserProfile(id)
    if (opening === request && state.visible) state.profile = profile
  } catch {
    if (opening === request) state.visible = false
  } finally {
    if (opening === request) state.loading = false
  }
}
