/**
 * 历史回放：把会话内全部 Agent 操作卡片（含已执行/取消/超时/失败）挂回对应回合的消息上。
 * 有绑定的操作按消息 ID 或任务的操作标识对位。旧记录可选择按创建时间近似对位。
 * 找不到对应消息时追加一条仅含卡片的消息。
 *
 * @param messages 消息数组（元素须含 role / createTime，可变对象，会就地挂 action 字段）
 * @param actions  后端返回的会话操作列表（元素含 actionToken / createdAt / status / changes）
 * @param options 是否允许无绑定的旧记录按时间近似对位
 */
export function attachActionsToMessages(messages, actions, { allowTimeMatch = true } = {}) {
  const ordered = [...(actions || [])].sort(
    (a, b) => (Date.parse(a.createdAt || '') || 0) - (Date.parse(b.createdAt || '') || 0)
  )
  const byToken = new Map()
  const byId = new Map()
  for (const message of messages) {
    if (message.role !== 'assistant') continue
    if (message.actionToken && !byToken.has(message.actionToken)) byToken.set(message.actionToken, message)
    if (message.id != null) byId.set(String(message.id), message)
  }
  let cursor = 0
  for (const action of ordered) {
    const linked = action.messageId != null ? byId.get(String(action.messageId)) : byToken.get(action.actionToken)
    if (linked && !linked.action && (!linked.actionToken || linked.actionToken === action.actionToken)) {
      linked.action = action
      continue
    }
    const created = Date.parse(action.createdAt || '') || 0
    let target = null
    while (allowTimeMatch && action.messageId == null && cursor < messages.length) {
      const message = messages[cursor]
      cursor += 1
      if (message.role === 'assistant' && !message.jobId && !message.action && !message.actionToken &&
          (Date.parse(message.createTime || '') || 0) >= created) {
        target = message
        break
      }
    }
    if (target) target.action = action
    else messages.push({ localId: `action-${action.actionToken}`, role: 'assistant', content: '', done: true, action })
  }
  return messages
}

/**
 * 历史回放：解析 ai_message.steps_json 为步骤数组 [{seq,text,ts}]。
 * 脏数据（空串/非法 JSON/非数组）一律降级为空数组——思考面板据此自动隐藏。
 * 门户 AiAssistant.vue 与后台 ai/chat 共用。
 */
export function parseStepsJson(stepsJson) {
  if (!stepsJson) return []
  try {
    const list = JSON.parse(stepsJson)
    if (!Array.isArray(list)) return []
    return list
      .filter((s) => s && typeof s.text === 'string' && s.text)
      .map((s) => ({ text: s.text, ts: Number(s.ts) || 0 }))
  } catch {
    return []
  }
}
