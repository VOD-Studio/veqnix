// 包名和表情名组成聊天记录中的稳定标记。旧版客户端也能直接读出含义。
const labels = { sun: '日常', prop: '特效', cat: '橘猫', puff: '云朵', mini: '表情' }

// 名称、图集、位置、动作、特效、特效延迟（毫秒）、检索别名
const entries = [
  ['偷笑', 'sun', 0, 'giggle', '', 210, ''],
  ['笑哭', 'sun', 1, 'laugh', 'tears', 210, ''],
  ['捂脸', 'sun', 2, 'nod', '', 210, ''],
  ['心动', 'sun', 3, 'pulse', 'love', 210, ''],
  ['吃瓜', 'sun', 4, 'chomp', '', 210, ''],
  ['偷乐', 'sun', 5, 'peek', '', 210, ''],
  ['赞', 'sun', 6, 'jump', 'sparkle', 210, ''],
  ['收到', 'sun', 7, 'nod', '', 210, ''],
  ['让我想想', 'sun', 8, 'peek', '', 210, ''],
  ['生气', 'sun', 9, 'shake', 'steam', 210, ''],
  ['委屈', 'sun', 10, 'sob', 'tears', 210, ''],
  ['酷', 'sun', 11, 'nod', 'sparkle', 210, ''],
  ['烟花', 'prop', 0, 'prop', 'fireworks', 570, ''],
  ['炸弹', 'prop', 1, 'prop', 'speed', 690, ''],
  ['礼花', 'prop', 2, 'prop', 'confetti', 350, ''],
  ['飞心', 'prop', 3, 'prop', 'love', 420, ''],
  ['爱你', 'puff', 0, 'pulse', 'love', 210, ''],
  ['你好', 'puff', 1, 'wave', 'sparkle', 210, ''],
  ['摇摆', 'puff', 2, 'dance', 'music', 210, ''],
  ['晚安', 'puff', 3, 'sleep', 'sleep', 210, ''],
  ['大哭', 'puff', 4, 'sob', 'tears', 210, ''],
  ['耍酷', 'puff', 5, 'nod', 'sparkle', 210, ''],
  ['冲鸭', 'puff', 6, 'fly', 'speed', 210, ''],
  ['庆祝', 'puff', 7, 'jump', 'confetti', 210, ''],
  ['送花', 'puff', 8, 'bow', 'petals', 210, ''],
  ['赶工', 'puff', 9, 'type', 'steam', 210, ''],
  ['害羞', 'puff', 10, 'peek', '', 210, ''],
  ['抱抱', 'puff', 11, 'wave', 'love', 210, ''],
  ['笑发财了', 'cat', 0, 'laugh', 'tears', 210, ''],
  ['啊？', 'cat', 1, 'shock', 'speed', 210, ''],
  ['好耶', 'cat', 2, 'jump', 'confetti', 210, ''],
  ['蹲一个', 'cat', 3, 'peek', '', 210, ''],
  ['吃瓜', 'cat', 4, 'chomp', '', 210, ''],
  ['我裂开了', 'cat', 5, 'crack', 'speed', 210, ''],
  ['拿捏', 'cat', 6, 'nod', 'sparkle', 210, ''],
  ['下班啦', 'cat', 7, 'run', 'speed', 210, ''],
  ['救命', 'cat', 8, 'sob', 'tears', 210, ''],
  ['栓Q', 'cat', 9, 'fall', 'steam', 210, ''],
  ['绝了', 'cat', 10, 'jump', 'sparkle', 210, ''],
  ['溜了', 'cat', 11, 'run', 'speed', 210, ''],
  ['微笑', 'seta', 0, 'nod', '', 215, ''],
  ['难过', 'seta', 1, 'sob', '', 215, ''],
  ['色', 'seta', 2, 'pulse', 'love', 215, '花痴喜欢'],
  ['发呆', 'seta', 3, 'shock', '', 215, ''],
  ['酷', 'seta', 4, 'nod', '', 215, ''],
  ['大哭', 'seta', 5, 'sob', 'tears', 215, '伤心流泪'],
  ['害羞', 'seta', 6, 'bow', '', 215, ''],
  ['闭嘴', 'seta', 7, 'shake', '', 215, '保密'],
  ['睡', 'seta', 8, 'sleep', 'sleep', 215, '晚安困'],
  ['捂眼哭', 'seta', 9, 'sob', 'tears', 215, '泪'],
  ['尴尬', 'seta', 10, 'shake', '', 215, ''],
  ['发怒', 'seta', 11, 'shake', 'steam', 215, '生气愤怒'],
  ['调皮', 'seta', 12, 'peek', '', 215, ''],
  ['呲牙', 'seta', 13, 'laugh', '', 215, '大笑牙齿'],
  ['惊讶', 'seta', 14, 'shock', '', 215, '吃惊'],
  ['撇嘴', 'seta', 15, 'nod', '', 215, ''],
  ['脸红', 'seta', 16, 'peek', '', 215, ''],
  ['抓狂', 'seta', 17, 'shake', 'steam', 215, ''],
  ['冷汗', 'seta', 18, 'shake', 'tears', 215, ''],
  ['偷笑', 'seta', 19, 'giggle', '', 215, ''],
  ['愉快', 'setb', 0, 'pulse', '', 215, '开心笑'],
  ['期待', 'setb', 1, 'peek', '', 215, ''],
  ['傲慢', 'setb', 2, 'peek', '', 215, ''],
  ['困', 'setb', 3, 'sleep', '', 215, ''],
  ['暴怒', 'setb', 4, 'shake', 'steam', 215, ''],
  ['憨笑', 'setb', 5, 'laugh', '', 215, '哈哈'],
  ['大兵', 'setb', 6, 'nod', '', 215, '绿帽头盔'],
  ['坏笑', 'setb', 7, 'giggle', '', 215, ''],
  ['疑问', 'setb', 8, 'shock', '', 215, '问号'],
  ['嘘', 'setb', 9, 'peek', '', 215, '安静'],
  ['晕', 'setb', 10, 'shake', 'sparkle', 215, ''],
  ['炸弹', 'setb', 11, 'shake', 'speed', 215, '爆炸'],
  ['骷髅', 'setb', 12, 'nod', '', 215, ''],
  ['敲打', 'setb', 13, 'fall', 'speed', 215, '敲头锅'],
  ['擦汗', 'setb', 14, 'nod', '', 215, ''],
  ['白眼', 'setb', 15, 'peek', '', 215, ''],
  ['抠鼻', 'setb', 16, 'peek', '', 215, ''],
  ['鼓掌', 'setb', 17, 'type', 'confetti', 215, '拍手'],
  ['尴尬笑', 'setb', 18, 'giggle', '', 215, ''],
  ['亲亲', 'setb', 19, 'pulse', 'love', 215, '亲吻'],
  ['阴险', 'setc', 0, 'giggle', '', 215, ''],
  ['失落', 'setc', 1, 'bow', '', 215, ''],
  ['快哭了', 'setc', 2, 'sob', 'tears', 215, ''],
  ['抱拳', 'setc', 3, 'nod', '', 215, ''],
  ['亲一下', 'setc', 4, 'pulse', '', 215, ''],
  ['可怜', 'setc', 5, 'sob', '', 215, '委屈'],
  ['笑脸', 'setc', 6, 'giggle', '', 215, ''],
  ['生病', 'setc', 7, 'nod', '', 215, '口罩'],
  ['惊恐', 'setc', 8, 'shock', '', 215, ''],
  ['破涕为笑', 'setc', 9, 'laugh', 'tears', 215, '笑哭'],
  ['恐惧', 'setc', 10, 'shake', '', 215, ''],
  ['叹气', 'setc', 11, 'bow', '', 215, ''],
  ['皱眉', 'setc', 12, 'nod', '', 215, ''],
  ['无语', 'setc', 13, 'peek', '', 215, ''],
  ['捂脸', 'setc', 14, 'nod', '', 215, '捂脸哭'],
  ['奸笑', 'setc', 15, 'giggle', '', 215, ''],
  ['机智', 'setc', 16, 'peek', '', 215, '思考'],
  ['嘿哈', 'setc', 17, 'wave', '', 215, ''],
  ['双赞', 'setc', 18, 'jump', 'sparkle', 215, '点赞'],
  ['吃瓜', 'setc', 19, 'chomp', '', 215, ''],
  ['加油', 'setd', 0, 'jump', 'speed', 215, ''],
  ['汗', 'setd', 1, 'fall', '', 215, ''],
  ['翻脸', 'setd', 2, 'shake', '', 215, ''],
  ['斜眼笑', 'setd', 3, 'peek', '', 215, ''],
  ['苦笑', 'setd', 4, 'laugh', '', 215, ''],
  ['狗头', 'setd', 5, 'peek', '', 215, 'doge柴犬狗子'],
  ['不看', 'setd', 6, 'nod', '', 215, ''],
  ['哇', 'setd', 7, 'jump', '', 215, ''],
  ['星星眼', 'setd', 8, 'pulse', 'sparkle', 215, ''],
  ['翻白眼', 'setd', 9, 'peek', '', 215, ''],
  ['裂开', 'setd', 10, 'crack', 'speed', 215, '我裂开了'],
  ['敬礼', 'setd', 11, 'nod', '', 215, '收到好的'],
  ['融化', 'setd', 12, 'fall', '', 215, ''],
  ['爱心脸', 'setd', 13, 'pulse', 'love', 215, ''],
  ['比心', 'setd', 14, 'pulse', 'love', 215, ''],
  ['强', 'setd', 15, 'jump', 'sparkle', 215, '点赞大拇指棒'],
  ['合十', 'setd', 16, 'bow', '', 215, '谢谢感谢祈祷'],
  ['玫瑰', 'setd', 17, 'bow', 'petals', 215, '花朵'],
  ['心碎', 'setd', 18, 'crack', '', 215, ''],
  ['爱心', 'setd', 19, 'pulse', 'love', 215, '心动红心']
]

export const faces = entries.map(([name, sheet, cell, motion, fx, delay, tags]) => {
  const pack = sheet.startsWith('set') ? 'mini' : sheet
  const token = '[' + labels[pack] + '·' + name + ']'
  return { name, sheet, cell, motion, fx, delay, pack, token,
    inline: pack === 'sun' || pack === 'mini', keywords: (token + tags).toLowerCase() }
})
const lookup = new Map(faces.map(face => [face.token, face]))
export const faceByToken = token => lookup.get(token)

export function splitFaces(text) {
  const parts = []
  let cursor = 0
  for (const match of text.matchAll(/\[[^\[\]\s]{2}·[^\[\]\s]{1,10}\]/gu)) {
    const face = lookup.get(match[0])
    if (!face) continue
    if (match.index > cursor) parts.push({ text: text.slice(cursor, match.index) })
    parts.push({ face, text: face.token, start: match.index })
    cursor = match.index + face.token.length
  }
  if (cursor < text.length) parts.push({ text: text.slice(cursor) })
  return parts
}

// 小表情四张图集的各列、各行中心点（原图 1402 × 1122）。
const centers = {
  seta: [[164,430,700,966,1236],[170,436,697,957]],
  setb: [[158,430,697,966,1234],[174,441,696,957]],
  setc: [[153,428,700,973,1247],[173,442,705,965]],
  setd: [[155,429,699,968,1241],[166,441,706,969]]
}

export function spriteStyle({ sheet, cell }) {
  const grid = centers[sheet]
  if (!grid) return { backgroundPosition: (cell % 4 * 100 / 3) + '% ' + (Math.floor(cell / 4) * 50) + '%' }
  let x = grid[0][cell % 5], y = grid[1][Math.floor(cell / 5)]
  const side = sheet === 'setb' && cell === 13 ? 252 : 262
  if (sheet === 'setb') y = ({ 8:426, 9:453, 13:692 })[cell] ?? y
  if (sheet === 'setd' && cell === 0) { x = 167; y = 150 }
  if (sheet === 'setd' && cell === 17) x = 689
  return {
    backgroundSize: (140200 / side) + '% ' + (112200 / side) + '%',
    backgroundPosition: (100 * (x - side/2) / (1402 - side)) + '% ' + (100 * (y - side/2) / (1122 - side)) + '%'
  }
}
