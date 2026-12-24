import request from '@/utils/request'

// ========== 后台斗地主审计 + 全游戏战绩排行（/api/game/admin/**，权限 game:record:* / game:stats:*） ==========

/** 斗地主对局记录分页（筛选：status/result/playerKeyword/playerMode/beginTime/endTime） */
export function listDdzRecords(query) {
  return request({ url: '/api/game/admin/ddz/records', method: 'get', params: query })
}

/** 斗地主对局详情（座位/角色/胜负 + 完整动作时间线 + 原始发牌数据） */
export function getDdzRecordDetail(roomId) {
  return request({ url: `/api/game/admin/ddz/records/${roomId}`, method: 'get' })
}

/** 战绩排行分页（gameType：ddz/gomoku；sortBy：winRate 默认/winGames/totalGames） */
export function listGameStats(query) {
  return request({ url: '/api/game/admin/stats', method: 'get', params: query })
}
