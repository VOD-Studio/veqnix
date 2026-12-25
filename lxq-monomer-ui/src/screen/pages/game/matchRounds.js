/** 多局对战的文案，单局房间没有 match。 */

/** 「第 2/8 局」 */
export const matchText = (match) => (match ? `第 ${match.round}/${match.rounds} 局` : '')

/** 结算后主按钮：没打完是下一局，打完或单局是再来 */
export const rematchText = (match) => {
  if (!match) return '再来一局'
  if (match.nextRoomId) return '进入下一局'
  return match.finished ? `再来 ${match.rounds} 局` : '下一局'
}

/** 某个座位的累计得分文案 */
export const totalText = (match, seatNo) => {
  const score = match?.scores?.find((item) => item.seatNo === seatNo)?.score
  return score == null ? '' : `累计 ${score > 0 ? '+' : ''}${score}`
}
