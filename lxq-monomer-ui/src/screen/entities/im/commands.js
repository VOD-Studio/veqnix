import { publicMentionName } from './mentions.js'

/**
 * 光标前是否正在输入机器人命令：`/` 须在消息开头，前面只允许有 @ 提及。
 * 路径、日期和网址里的斜杠不触发。
 *
 * @param before   光标前的文本
 * @param mentions 已插入的提及，含 userId/start/end
 * @returns {{start:number, query:string, mentioned:string[]}|null}
 */
export function commandTrigger(before, mentions = []) {
  const start = before.lastIndexOf('/')
  if (start < 0) return null
  const query = before.slice(start + 1)
  if (/\s/.test(query)) return null
  const leading = mentions.filter((item) => item.end <= start).sort((a, b) => b.start - a.start)
  const rest = leading.reduce((text, item) => text.slice(0, item.start) + text.slice(item.end), before.slice(0, start))
  if (rest.trim()) return null
  return { start, query, mentioned: leading.map((item) => String(item.userId)) }
}

/** 按名称、别名和说明筛选。已经 @ 了某个机器人时只列它的命令。 */
export function matchCommands(bots, members, { query, mentioned }) {
  const key = query.toLowerCase()
  const candidates = []
  bots.forEach(({ userId, commands }) => {
    const member = members.find((item) => String(item.userId) === String(userId))
    if (!member || (mentioned.length && !mentioned.includes(String(userId)))) return
    commands.forEach((command) => {
      const names = [command.name, ...(command.aliases || [])].map((name) => name.toLowerCase())
      const rank = names.some((name) => name.startsWith(key)) ? 0
        : names.some((name) => name.includes(key)) ? 1
          : String(command.description || '').toLowerCase().includes(key) ? 2 : -1
      if (rank >= 0) candidates.push({ key: `${userId}/${command.name}`, member, command, rank })
    })
  })
  return candidates.sort((a, b) => a.rank - b.rank)
}

/** 命令行的说明文字：用途、别名和来自哪个机器人。 */
export function commandDescription({ member, command }) {
  const aliases = (command.aliases || []).map((name) => `/${name}`).join(' ')
  return [command.description, aliases, command.source, publicMentionName(member)].filter(Boolean).join(' · ')
}
