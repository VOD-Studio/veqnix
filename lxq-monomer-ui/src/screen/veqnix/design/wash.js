// 与 veqnix-UED-handoff/theme/wash.js 完全一致的流动晕染算法。
// 每帧算一张 30 × 65 的小图，再放大加模糊 14。
import { rgb } from './theme'

export const ORBITS = [
  [0.75, 0.12, 0.55, 0.34, 0.53, 0.41, 0.3, 0.36],
  [0.2, 0.45, 0.5, 0.42, 0.37, 0.47, 2.1, 0.36],
  [0.6, 0.8, 0.55, 0.4, 0.45, 0.33, 4, 0.36],
  [0.15, 0.95, 0.5, 0.45, 0.41, 0.51, 5.2, 0.34],
  [0.95, 0.55, 0.5, 0.42, 0.49, 0.39, 1.2, 0.34]
]

export function washConfig(wash) {
  return {
    base: rgb(wash[0]),
    spots: ORBITS.map((a, i) => ({
      x: a[0], y: a[1], ax: a[2], ay: a[3],
      fx: a[4], fy: a[5], p: a[6], r: a[7],
      c: rgb(wash[i + 1]), w: 5
    }))
  }
}

export function paintWash(px, W, H, t, C) {
  const n = C.spots.length
  const cx = []
  const cy = []
  for (let i = 0; i < n; i++) {
    const s = C.spots[i]
    cx[i] = s.x + s.ax * Math.sin(t * s.fx + s.p) + s.ax * 0.45 * Math.sin(t * s.fy * 0.61 + s.p * 2.3)
    cy[i] = s.y + s.ay * Math.cos(t * s.fy + s.p * 1.7) + s.ay * 0.4 * Math.sin(t * s.fx * 0.53 + s.p)
  }
  for (let j = 0, k = 0; j < H; j++) {
    const z = Math.max(0, Math.min(1, ((j + 0.5) / H - 0.30) / 0.21))
    const fade = 1 - z * z * (3 - 2 * z)
    for (let i = 0; i < W; i++, k += 4) {
      const x = (i + 0.5) / W
      const y = (j + 0.5) / W
      const u = x + 0.17 * Math.sin(3.1 * y + t * 0.23) + 0.07 * Math.sin(6.3 * y - 2.2 * x - t * 0.31)
      const v = y + 0.19 * Math.sin(3.7 * x - t * 0.19 + 1.3) + 0.08 * Math.sin(5.9 * x + 3.1 * y + t * 0.27)
      let r = C.base[0]
      let g = C.base[1]
      let b = C.base[2]
      let sum = 1
      for (let q = 0; q < n; q++) {
        const s = C.spots[q]
        const dx = (u - cx[q]) / s.r
        const dy = (v - cy[q]) / s.r
        const w = fade * s.w * Math.exp(-(dx * dx + dy * dy))
        r += w * s.c[0]
        g += w * s.c[1]
        b += w * s.c[2]
        sum += w
      }
      px[k] = r / sum
      px[k + 1] = g / sum
      px[k + 2] = b / sum
      px[k + 3] = 255
    }
  }
}
