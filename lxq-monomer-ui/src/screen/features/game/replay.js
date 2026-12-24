// 棋盘前端工具：与后端 GameRuleService 的棋盘编码一致（二维数组 0 空 1 黑 2 白）。
// 回放不需要规则判定——按 move 顺序在 (x,y) 放 color 即可；最终棋盘用于快速展示与校验。

/** 空棋盘 N×N */
export function emptyBoard(size = 15) {
  return Array.from({ length: size }, () => Array.from({ length: size }, () => 0))
}

/** 深拷贝棋盘（避免回放污染传入的最终棋盘） */
export function cloneBoard(board) {
  return (board || []).map((row) => [...(row || [])])
}

/**
 * 按步数顺序把 moves 逐步应用到棋盘上。
 * moves: [{ x, y, color }]（moveNo 升序，由调用方保证/排序）
 */
export function applyMoves(board, moves, upTo = Infinity) {
  const next = cloneBoard(board)
  const list = [...(moves || [])].sort((a, b) => (a.moveNo || 0) - (b.moveNo || 0))
  let applied = 0
  for (const move of list) {
    if (applied >= upTo) break
    const row = next[move.y]
    if (row && move.x >= 0 && move.x < next.length && move.y >= 0 && move.y < next.length) {
      row[move.x] = move.color
      applied += 1
    }
  }
  return next
}

/** 最后一手坐标（高亮用） */
export function lastMoveOf(moves) {
  const list = [...(moves || [])].sort((a, b) => (a.moveNo || 0) - (b.moveNo || 0))
  return list.length ? list[list.length - 1] : null
}
