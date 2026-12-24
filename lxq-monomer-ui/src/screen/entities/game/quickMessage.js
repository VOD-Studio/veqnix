import { authApi } from '@/screen/shared/api/request'

/** 获取指定游戏已启用的聊天快捷消息。 */
export const fetchGameQuickMessages = (gameType) =>
  authApi.get(`/api/game/quick-messages/${encodeURIComponent(gameType)}`)
