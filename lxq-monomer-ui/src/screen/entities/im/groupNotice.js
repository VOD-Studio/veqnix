export const GROUP_NOTICE_MESSAGE_TYPE = 12

const MEMBER_ACTIONS = new Set(['created', 'member_joined', 'member_left', 'member_removed'])

const ACTION_TAGS = {
  created: '建群',
  member_joined: '入群',
  member_left: '退群',
  member_removed: '移出',
  member_muted: '禁言',
  member_unmuted: '解禁',
  admin_granted: '管理员',
  admin_revoked: '管理员',
  announcement_updated: '群公告',
  member_nickname_updated: '群昵称',
  renamed: '群名称',
  avatar_updated: '群头像',
  owner_transferred: '群主转让',
  federation_enabled: '跨站群',
  federation_disabled: '跨站群',
  bot_updated: '群机器人'
}

export function parseGroupNotice(rawContent) {
  if (!rawContent) return null
  try {
    const data = typeof rawContent === 'string' ? JSON.parse(rawContent) : rawContent
    if (!data || typeof data.action !== 'string') return null
    return {
      action: data.action,
      actorId: data.actorId ?? null,
      actorName: String(data.actorName || ''),
      targetId: data.targetId ?? null,
      targetName: String(data.targetName || ''),
      detail: String(data.detail || '')
    }
  } catch {
    return null
  }
}

export function groupNoticeTag(action) {
  return ACTION_TAGS[action] || '动态'
}

export function groupNoticeCategory(action) {
  return MEMBER_ACTIONS.has(action) ? 'member' : 'manage'
}

export function formatGroupNotice(rawContent, { currentUserId = null, resolveName = null } = {}) {
  const notice = parseGroupNotice(rawContent)
  if (!notice) return typeof rawContent === 'string' && rawContent.trim() ? rawContent : '[群动态]'

  const pickName = (userId, fallback) => {
    if (userId != null && currentUserId != null && String(userId) === String(currentUserId)) {
      return '你'
    }
    if (typeof resolveName === 'function' && userId != null) {
      const resolved = resolveName(userId, fallback)
      if (resolved) return resolved
    }
    return fallback || '群成员'
  }

  const actor = notice.actorId != null || notice.actorName ? pickName(notice.actorId, notice.actorName) : ''
  const target = notice.targetId != null || notice.targetName ? pickName(notice.targetId, notice.targetName) : ''
  const detail = notice.detail

  switch (notice.action) {
    case 'created':
      return `${actor || '群主'} 创建了群聊${detail ? `「${detail}」` : ''}`
    case 'member_joined':
      if (actor && target && String(notice.actorId) !== String(notice.targetId)) {
        return `${actor} 邀请 ${target} 加入了群聊`
      }
      return `${target || actor || '新成员'} 加入了群聊`
    case 'member_left':
      return `${target || actor || '群成员'} 退出了群聊`
    case 'member_removed':
      return actor ? `${actor} 将 ${target || '成员'} 移出了群聊` : `${target || '成员'} 被移出了群聊`
    case 'member_muted': {
      const base = actor ? `${actor} 禁言了 ${target || '成员'}` : `${target || '成员'} 已被禁言`
      return detail ? `${base}（原因：${detail}）` : base
    }
    case 'member_unmuted':
      return actor ? `${actor} 解除了 ${target || '成员'} 的禁言` : `${target || '成员'} 已解除禁言`
    case 'admin_granted':
      return actor ? `${actor} 将 ${target || '成员'} 设为管理员` : `${target || '成员'} 成为群管理员`
    case 'admin_revoked':
      return actor ? `${actor} 取消了 ${target || '成员'} 的管理员身份` : `${target || '成员'} 已不再是管理员`
    case 'announcement_updated':
      return detail ? `${actor || '管理员'} 修改了群公告：${detail}` : `${actor || '管理员'} 清空了群公告`
    case 'member_nickname_updated':
      return detail ? `${actor || '成员'} 将群昵称修改为「${detail}」` : `${actor || '成员'} 清除了群昵称`
    case 'renamed':
      return `${actor || '管理员'} 将群名称修改为「${detail || '未命名'}」`
    case 'avatar_updated':
      return `${actor || '管理员'} 更换了群头像`
    case 'owner_transferred':
      return `${actor || '原群主'} 将群主转让给了 ${target || '新群主'}`
    case 'federation_enabled':
      return `${actor || '群主'} 开启了跨站群聊`
    case 'federation_disabled':
      return `${actor || '群主'} 关闭了跨站群聊`
    case 'bot_updated':
      return detail ? `${actor || '管理员'} ${detail}` : `${actor || '管理员'} 更新了群机器人设置`
    default:
      return detail || '[群动态]'
  }
}
