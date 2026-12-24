import request from '@/utils/request'

// 后台游戏管理（管理员审计：/api/game/admin/**，权限 game:record:list / game:record:query）

/** 对局记录分页（筛选：typeCode/playerKeyword/result/status/beginTime/endTime） */
export function listGameRecords(query) {
  return request({ url: '/api/game/admin/records', method: 'get', params: query })
}

/** 对局详情：基础信息 + 双方玩家 + 最终棋盘（finalBoard/finalBoardJson）+ 完整落子记录 */
export function getGameRecordDetail(roomId) {
  return request({ url: `/api/game/admin/records/${roomId}`, method: 'get' })
}

/** 牛马杀对局记录分页（筛选：status/result/playerKeyword/playerMode/beginTime/endTime） */
export function listNmsRecords(query) {
  return request({ url: '/api/game/admin/nms/records', method: 'get', params: query })
}

/** 牛马杀对局详情：基础信息 + 全员身份 + 完整审计时间线 */
export function getNmsRecordDetail(roomId) {
  return request({ url: `/api/game/admin/nms/records/${roomId}`, method: 'get' })
}

/** 红中麻将对局记录分页（筛选：status/result/includeHonors/playerKeyword/beginTime/endTime） */
export function listMahjongRecords(query) {
  return request({ url: '/api/game/admin/mahjong/records', method: 'get', params: query })
}

/** 红中麻将对局详情：基础信息 + 四家手牌全亮 + 完整审计时间线 */
export function getMahjongRecordDetail(roomId) {
  return request({ url: `/api/game/admin/mahjong/records/${roomId}`, method: 'get' })
}

/** 狼人杀对局记录分页（筛选：status/result/playerCount/playerKeyword/beginTime/endTime） */
export function listWerewolfRecords(query) {
  return request({ url: '/api/game/admin/werewolf/records', method: 'get', params: query })
}

/** 狼人杀对局详情：基础信息 + 全员亮身份 + 完整审计时间线 */
export function getWerewolfRecordDetail(roomId) {
  return request({ url: `/api/game/admin/werewolf/records/${roomId}`, method: 'get' })
}
