import { isArchivedFederationMirror } from '@/screen/entities/im/federation'
import { isBotMember } from '@/screen/entities/im/mentions'
import {
  grantImGroupAdmin,
  muteImGroupMember,
  removeImGroupMember,
  revokeImGroupAdmin,
  unmuteImGroupMember
} from '@/screen/entities/im/api'

/**
 * 群成员操作矩阵（2026-09-11 收缩后），群管理抽屉与聊天窗资料卡共用同一套权限：
 * - 禁言/解除禁言：群主可对任意非群主成员；管理员只能对普通成员
 * - 设/取消管理员、移出群聊：仅群主
 * - 目标是本人或群主时不提供任何操作
 *
 * @param myRole 本人角色（1群主 2管理员 3成员）
 * @param member 成员记录（userId/role/muted）
 * @param currentUserId 当前登录用户ID
 * @param federation 群联邦状态
 */
export function buildGroupMemberActions({ myRole, member, currentUserId, federation }) {
  const targetRole = Number(member.role)
  const mine = String(member.userId) === String(currentUserId)
  const mirror = federation?.role === 'mirror'
  const actions = []
  const bot = isBotMember(member)
  // 本站机器人在机器人设置里管理，其他站点的机器人和普通成员一样可以禁言、移出。
  if (mine || targetRole === 1 || (bot && !member.federationId) || federation?.kind === 'direct' || isArchivedFederationMirror(federation)
      || (mirror && member.federationId)) return actions
  if (myRole === 1 || (myRole === 2 && targetRole === 3)) {
    actions.push(member.muted
      ? { key: 'unmute', label: '解除禁言', pendingLabel: '解除中…', successLabel: '已解除禁言' }
      : { key: 'mute', label: '禁言', pendingLabel: '禁言中…', successLabel: '已禁言' })
  }
  if (myRole === 1 && !mirror) {
    if (!bot) actions.push(targetRole === 2
      ? { key: 'revoke-admin', label: '取消管理员', pendingLabel: '取消中…', successLabel: '已取消管理员' }
      : { key: 'grant-admin', label: '设为管理员', pendingLabel: '设置中…', successLabel: '已设为管理员' })
    actions.push({ key: 'remove', label: '移出群聊', pendingLabel: '移出中…', successLabel: '已移出群聊', danger: true })
  }
  return actions
}

/** 按矩阵 key 派发对应成员管理接口（调用方负责 busy 状态、名录刷新与提示）。 */
export async function executeGroupMemberAction(groupId, member, key, options) {
  if (key === 'remove') await removeImGroupMember(groupId, member.userId)
  else if (key === 'grant-admin') await grantImGroupAdmin(groupId, member.userId)
  else if (key === 'revoke-admin') await revokeImGroupAdmin(groupId, member.userId)
  else if (key === 'mute') await muteImGroupMember(groupId, member.userId, options)
  else if (key === 'unmute') await unmuteImGroupMember(groupId, member.userId)
  else throw new Error('未知群成员操作')
}
