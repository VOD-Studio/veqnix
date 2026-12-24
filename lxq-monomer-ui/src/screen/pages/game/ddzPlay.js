// 与 DdzRuleEngine.parse 的解析顺序一致。只为当前手牌提供即时反馈，最终判定仍由服务端完成。
export function rankOf(card) {
  const seq = card % 54
  return seq < 52 ? Math.floor(seq / 4) + 3 : seq - 36
}

const runs = [
  { type: '顺子', copies: 1, min: 5 },
  { type: '连对', copies: 2, min: 3 },
  { type: '飞机', copies: 3, min: 2 }
]
const bombs = ['炸弹', '八张炸弹', '王炸', '四王炸']

export function combo(cards) {
  const n = cards?.length
  if (!n || new Set(cards).size !== n) return null
  const counts = Array(18).fill(0)
  for (const card of cards) {
    if (!Number.isInteger(card) || card < 0 || card > 107) return null
    counts[rankOf(card)]++
  }
  const ranks = counts.map((c, i) => c ? i : 0).filter(Boolean)
  const high = ranks.at(-1)
  const result = (type, rank = high) => type ? { type, rank, size: n } : null
  if (ranks[0] === 16 && high === 17) {
    return result(n === 2 ? '王炸' : n === 4 ? '四王炸' : null)
  }
  if (ranks.length === 1) return result(({ 1:'单张', 2:'对子', 3:'三张', 4:'炸弹', 8:'八张炸弹' })[n])
  if (ranks.length === 2 && counts.includes(3) && (n === 4 || n === 5)) {
    return result(n === 4 ? '三带一' : '三带二', counts.indexOf(3))
  }
  if (high <= 14 && high - ranks[0] + 1 === ranks.length) {
    const run = runs.find(r => ranks.length >= r.min && ranks.every(i => counts[i] === r.copies))
    if (run) return result(run.type)
  }
  // 机身从长到短，翅膀可包含机身剩下的牌。
  for (const group of [4, 5]) {
    const length = n / group
    if (length < 2 || !Number.isInteger(length)) continue
    for (let start = 3; start + length <= 15; start++) {
      const rest = counts.slice()
      for (let i = start; i < start + length; i++) rest[i] -= 3
      if (rest.some(c => c < 0 || (group === 5 && c % 2))) continue
      return result(group === 4 ? '飞机带单' : '飞机带对', start + length - 1)
    }
  }
  const four = counts.findIndex(c => c >= 4)
  if (four >= 0 && n === 6) return result('四带二', four)
  if (four >= 0 && n === 8 && counts.every(c => c % 2 === 0)) return result('四带两对', four)
  return null
}

// 快照按座号排序，不能取数组末尾当作上家。
export function targetFor(room) {
  if (!room?.myTurn || room.mustLead) return null
  for (let i = 1; i < room.playerMode; i++) {
    const seat = (room.mySeat + room.playerMode - i) % room.playerMode
    const action = room.lastActions?.find(a => a.seatNo === seat)
    if (action && !action.pass && action.cards?.length) return combo(action.cards)
  }
  return null
}

export function playError(cards, target) {
  const play = combo(cards)
  if (!play) return '牌型不成立'
  if (!target) return ''
  const power = bombs.indexOf(play.type)
  const previous = bombs.indexOf(target.type)
  if (power > previous || (power >= 2 && power === previous)) return ''
  if (power < previous) return '压不过上手'
  if (play.type !== target.type || play.size !== target.size) return '需出' + target.size + '张' + target.type
  return play.rank > target.rank ? '' : '压不过上手'
}

// 点首尾或滑过整段时才补牌；跟牌优先匹配上手，首出按跨度选择最少张数。
export function completeRun(hand, picked, target) {
  if (picked.length < 2) return picked
  const low = Math.min(...picked.map(rankOf))
  const high = Math.max(...picked.map(rankOf))
  if (low === high || high > 14) return picked
  const length = high - low + 1
  for (const { type, copies, min } of runs) {
    if (length < min || (target && (type !== target.type || length * copies !== target.size))) continue
    const chosen = new Set()
    for (let i = low; i <= high; i++) {
      const same = hand.filter(card => rankOf(card) === i)
      if (same.length < copies) break
      const preferred = same.filter(card => card === picked[0] || card === picked.at(-1))
      const others = same.filter(card => !preferred.includes(card))
      for (const card of preferred.concat(others).slice(0, copies)) chosen.add(card)
    }
    if (chosen.size === length * copies) return hand.filter(card => chosen.has(card))
  }
  return picked
}
