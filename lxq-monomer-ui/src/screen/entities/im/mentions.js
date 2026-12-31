// 本站机器人使用 -2，归属站同步来的机器人使用正数影子 ID 和服务端 bot 标记。
// 普通成员的昵称和联邦地址均不作为机器人身份证明。
export function isBotMember(member) {
  return member?.bot === true || Number(member?.userId) === -2 || Number(member?.role) === 4
}

export function publicMentionName(member) {
  const groupNickname = member.groupNickname?.trim() || member.groupNickName?.trim()
  if (!member.federationId) return groupNickname || member.nickName || member.userName || `用户${member.userId}`
  return [groupNickname, member.nickName, member.userName].find(name =>
    name && name !== member.federationId && !/^(https?:\/\/|[0-9a-f-]{36}$)/i.test(name)) || '跨站成员'
}

// 旧接口将昵称也放进 remark，新接口用 customRemark 区分同名备注和昵称兜底。
export function hasCustomRemark(person) {
  const remark = person?.remark?.trim()
  return Boolean(remark && (person.customRemark ?? (remark !== (person.nickName || person.userName))))
}

export function groupMemberName(member, remarks) {
  if (isBotMember(member)) return publicMentionName(member)
  const remark = (member.customRemark === true || !remarks.loaded) && hasCustomRemark(member)
    ? member.remark.trim() : ''
  return remarks.displayNameOf(member.userId, remark || publicMentionName(member))
}

export function groupNameById(members, remarks, userId, fallback = '') {
  const member = members?.find(entry => String(entry.userId) === String(userId))
  return member ? groupMemberName(member, remarks) : remarks.displayNameOf(userId, fallback)
}

// 仅用于当前查看者。发送时 publicMentionText 会按已记录的区间换回公开称呼。
export function mentionLabel(member, remarks) {
  return '@' + groupMemberName(member, remarks)
}

export function displayedMention(mention, token, members, remarks) {
  const bot = Number(mention.userId) === -2
  if (!bot && !(Number(mention.userId) > 0)) return token
  const member = members?.find(entry => String(entry.userId) === String(mention.userId))
  if (bot && !member) return token
  return mentionLabel(member || mention, remarks)
}

// 旧跨站引用可能只剩协议快照。仅替换当前群可核对的完整地址，不把引用当作新的提及。
export function quotedMentionText(text, federation, members, remarks) {
  if (!federation || !text?.includes('@') || !members?.length) return text
  const domain = federation.myAddress?.split('@')[1] || (federation.role === 'owner' && federation.federationId?.split('@')[1])
  const addresses = new Map()
  for (const member of members) {
    let address = member.federationId
    if (!address && Number(member.userId) === -2 && federation.role === 'owner' && federation.federationId) {
      address = 'lxq-bot-' + federation.federationId
    } else if (!address && domain && Number(member.userId) > 0) {
      address = member.userId + '@' + domain
    }
    if (address) addresses.set(address.toLowerCase(), member)
  }
  return text.replace(/(^|[^\w.%+-])@([a-z0-9._-]{1,64}@[a-z0-9.-]*[a-z0-9](?::\d+)?)(?![\w-]|\.[\w-]|:\d)/gi,
    (match, before, address) => {
      const member = addresses.get(address.toLowerCase())
      return member ? before + mentionLabel(member, remarks) : match
    })
}

export function groupPreviewText(text, type, mentions, members, remarks) {
  if (![1, 5].includes(Number(type))) return text
  const parts = splitMessageMentions(text, mentions, (mention, token) =>
    displayedMention(mention, token, members, remarks))
  return parts ? parts.map(part => part.text).join('') : text
}

// Textarea、字符串切片和服务端的区间都使用 UTF-16 下标，end 不包含在提及内。
function matchesDraftMention(text, mention) {
  return typeof mention?.label === 'string' && mention.label.startsWith('@') && mention.label.length > 1
    && Number.isInteger(mention.start) && Number.isInteger(mention.end) && mention.start >= 0
    && mention.end <= text.length && text.slice(mention.start, mention.end) === mention.label
}

export function restoreDraftMentions(text, mentions = []) {
  if (!Array.isArray(mentions)) return []
  return mentions.flatMap((mention) => {
    if (matchesDraftMention(text, mention)) return [mention]
    if (!mention || mention.start != null || !mention.nickName) return []
    const label = mention.label || `@${mention.nickName}`
    const start = text.indexOf(label)
    if (start < 0 || start !== text.lastIndexOf(label)) return []
    return [{ ...mention, label, start, end: start + label.length }]
  })
}

export function moveDraftMentions(before, after, mentions, edit) {
  if (!mentions.length) return mentions
  let start = edit?.start ?? 0
  let end = edit?.end ?? before.length
  const delta = after.length - before.length
  if (start === end && delta < 0 && edit?.inputType?.startsWith('delete')) {
    if (edit.inputType.endsWith('Backward')) start = Math.max(0, start + delta)
    else end = Math.min(before.length, end - delta)
  }
  if (!edit || end + delta < start || !after.startsWith(before.slice(0, start)) || !after.endsWith(before.slice(end))) {
    // 自动更正、撤销等输入事件不一定提供实际改动区间。
    start = 0
    end = before.length
    let afterEnd = after.length
    while (start < Math.min(end, afterEnd) && before[start] === after[start]) start += 1
    while (end > start && afterEnd > start && before[end - 1] === after[afterEnd - 1]) {
      end -= 1
      afterEnd -= 1
    }
  }
  return mentions.flatMap((mention) => {
    if (mention.end <= start) return [mention]
    if (mention.start < end) return []
    const moved = { ...mention, start: mention.start + delta, end: mention.end + delta }
    return matchesDraftMention(after, moved) ? [moved] : []
  })
}

// 手输完整 @称呼时只接受唯一身份，重名或范围冲突时保留选择器绑定，不猜目标。
export function resolveTypedMentions(text, tracked, members, remarks) {
  const result = [...tracked]
  if (!text.includes('@')) return result
  const identities = new Map()
  for (const member of members) {
    const aliases = [groupMemberName(member, remarks), publicMentionName(member), member.nickName, member.federationId]
    for (const alias of new Set(aliases)) {
      if (!alias || /^(所有人|全体成员|all|everyone)$/i.test(alias)) continue
      const key = '@' + alias
      if (!identities.has(key)) identities.set(key, member)
      else if (identities.get(key)?.userId !== member.userId) identities.set(key, null)
    }
  }
  const labels = [...identities.keys()].sort((a, b) => b.length - a.length)
  for (let start = text.indexOf('@'); start !== -1; start = text.indexOf('@', start + 1)) {
    if (/[A-Za-z0-9._%+\-]/.test(text[start - 1] || '')) continue
    const label = labels.find(token => text.startsWith(token, start)
      && (!text[start + token.length] || /[\s@，。！？、,.!?：:]/.test(text[start + token.length])))
    const member = identities.get(label)
    if (!member) continue
    const end = start + label.length
    if (result.some(item => item.start < end && start < item.end)) continue
    result.push({ userId: member.userId, nickName: publicMentionName(member), label, start, end })
  }
  // 普通聊天只保留用户手选的提及，避免字面 @文本意外通知其他人。
  const botMentioned = result.some(item => members.some(m => isBotMember(m) && String(m.userId) === String(item.userId)))
  return botMentioned ? result.sort((a, b) => a.start - b.start) : [...tracked]
}

export function publicMentionText(text, draftMentions) {
  const leading = text.length - text.trimStart().length
  const result = rewriteMentions(text, draftMentions, item => `@${item.nickName}`, leading)
  return { text: result.text.trimEnd(), mentions: result.mentions.map(({ userId, nickName, start, end }) =>
    ({ userId, nickName, start, end })) }
}

// 撤回重编时展示自己的备注，保留公开昵称用于再次发送。
export function editableMentionText(text, draftMentions, members, remarks) {
  return rewriteMentions(text, draftMentions, item =>
    mentionLabel(members.get(String(item.userId)) || item, remarks))
}

function rewriteMentions(text, draftMentions, labelOf, leading = 0) {
  const parts = []
  const mentions = []
  let length = 0
  let cursor = leading
  const ranges = draftMentions.filter((item) => matchesDraftMention(text, item)).sort((a, b) => a.start - b.start)
  for (const item of ranges) {
    const { userId, nickName, start, end } = item
    if (start < cursor) continue
    const before = text.slice(cursor, start)
    const token = labelOf(item)
    parts.push(before, token)
    const tokenStart = length + before.length
    length = tokenStart + token.length
    mentions.push({ userId, nickName, label: token, start: tokenStart, end: length })
    cursor = end
  }
  parts.push(text.slice(cursor))
  return { text: parts.join(''), mentions }
}

export function splitMessageMentions(text, mentions, display, offset = 0) {
  if (!text || !Array.isArray(mentions) || !mentions.length) return null
  const ranges = []
  for (const mention of mentions) {
    if (!mention?.nickName) continue
    if (Number.isInteger(mention.start) && Number.isInteger(mention.end)) {
      const start = mention.start - offset
      const end = mention.end - offset
      if (start >= 0 && end > start + 1 && end <= text.length && text[start] === '@') {
        ranges.push({ start, end, mention, positioned: true })
      }
      continue
    }
    const token = `@${mention.nickName}`
    for (let start = text.indexOf(token); start >= 0; start = text.indexOf(token, start + token.length)) {
      const end = start + token.length
      if (/[\w.%+\-]/.test(text[start - 1] || '') || /[\w@]/.test(text[end] || '')) continue
      ranges.push({ start, end, mention, positioned: false })
    }
  }
  if (!ranges.length) return null
  const ordered = ranges.filter((range) => range.positioned || !ranges.some((other) =>
    (other.positioned && range.start < other.end && other.start < range.end)
      || (range.start === other.start && range.end === other.end && range.mention.userId !== other.mention.userId)))
  if (!ordered.length) return null
  ordered.sort((a, b) => a.start - b.start || b.end - a.end)
  const segments = []
  let cursor = 0
  for (const { start, end, mention } of ordered) {
    if (start < cursor) continue
    if (start > cursor) segments.push({ text: text.slice(cursor, start) })
    segments.push({ text: display(mention, text.slice(start, end)), mention })
    cursor = end
  }
  if (cursor < text.length) segments.push({ text: text.slice(cursor) })
  return segments
}
