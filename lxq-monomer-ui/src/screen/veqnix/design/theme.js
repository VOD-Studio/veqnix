// 与 veqnix-UED-handoff/theme/theme.js 完全一致的 OKLCH 配色引擎。
// 一个主色 + 浅色/深色 → 整套颜色。全部在 OKLCH 里算。

const cl = (v, a, b) => Math.min(b, Math.max(a, v))
const lin = (v) => (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4))
const gam = (v) => (v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055)

export const rgb = (h) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16))
export const hex = (c) => '#' + c.map((v) => Math.round(cl(v, 0, 255)).toString(16).padStart(2, '0')).join('').toUpperCase()

export const toLch = (h) => {
  const [r, g, b] = rgb(h).map((v) => lin(v / 255))
  const l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
  const m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
  const s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
  const L = 0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s
  const A = 1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s
  const B = 0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s
  return [L, Math.hypot(A, B), ((Math.atan2(B, A) * 180) / Math.PI + 360) % 360]
}

const raw = (L, C, H) => {
  const A = C * Math.cos((H * Math.PI) / 180)
  const B = C * Math.sin((H * Math.PI) / 180)
  const l = (L + 0.3963377774 * A + 0.2158037573 * B) ** 3
  const m = (L - 0.1055613458 * A - 0.0638541728 * B) ** 3
  const s = (L - 0.0894841775 * A - 1.291485548 * B) ** 3
  return [
    4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
    -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
    -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s
  ]
}

export const lch = (L, C, H) => {
  let c = C
  let v = raw(L, c, H)
  while (c > 0 && v.some((x) => x < -0.0005 || x > 1.0005)) {
    c -= 0.004
    v = raw(L, Math.max(c, 0), H)
  }
  return hex(v.map((x) => gam(cl(x, 0, 1)) * 255))
}

const lum = (h) => {
  const [r, g, b] = rgb(h).map((v) => lin(v / 255))
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

export const contrast = (a, b) => {
  const x = lum(a)
  const y = lum(b)
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05)
}

const pale = (H, s, v) => {
  const c = rgb(lch(0.9, 0.06, H))
  const hi = Math.max(...c)
  const lo = Math.min(...c)
  return hex(c.map((x) => 255 * v * (1 - s * (hi === lo ? 0 : (hi - x) / (hi - lo)))))
}

const tri = (h) => rgb(h).join(',')

export function makeTheme(seed, dark) {
  const validSeed = /^#[0-9a-f]{6}$/i.test(seed || '') ? seed.toUpperCase() : '#1E6FE8'
  const [l0, c0, h0] = toLch(validSeed)
  const H = c0 < 0.02 ? 255 : h0
  const L = cl(l0, 0.54, 0.85)
  const C = c0 < 0.02 ? 0.045 : cl(c0, 0.07, 0.2)
  const adj = l0 < 0.5
    ? '太深了，已经帮你调亮一点'
    : l0 > 0.87
      ? '太浅了，已经帮你调深一点'
      : c0 > 0.235
        ? '太艳了，已经帮你调柔一点'
        : c0 < 0.05
          ? '颜色太淡，已经帮你加一点彩度'
          : ''
  const d = (a) => ((a - H + 540) % 360) - 180
  const to = Math.abs(d(100)) < Math.abs(d(195)) ? d(100) : d(195)
  const k = Math.sign(to) * Math.min(1, Math.abs(to) / 30)
  const h = (n) => (H + k * n + 360) % 360
  const warm = H < 118 || H > 325
  const yl = L > 0.765
  const deep = (bg, l, c) => {
    let v = l
    let o = lch(v, c, H)
    while (contrast(o, bg) < 5.2 && v > 0.1 && v < 0.99) {
      v += dark ? 0.01 : -0.01
      o = lch(v, c, H)
    }
    return o
  }
  const a2 = lch(L, C, H)
  const t = { seed: a2, adj }
  t.badge = warm ? '#7CCBF7' : '#FFB08A'
  t.badgeT = '#14181F'
  t.ok = '#18A957'
  if (!dark) {
    Object.assign(t, {
      bg: pale(H, 0.024, 0.982),
      ink: '#151A22',
      sub: '#525B69',
      off: '#2C3642',
      card: '#FFFFFF',
      up: '#FFFFFF',
      fill: pale(H, 0.046, 0.955),
      sh: '54,57,62',
      sw: '#C9D0DA',
      err: '#C2282B',
      scrim: '18,24,32'
    })
    t.btn = lch(yl ? 0.94 : 0.922, yl ? 0.07 : Math.min(0.046, C * 0.27), h(4))
    t.btnT = deep(t.btn, 0.45, C * 0.82)
    t.on = t.btnT
    t.own = lch(yl ? 0.935 : 0.915, yl ? 0.075 : Math.min(0.05, C * 0.3), h(4))
    t.solid = lch(Math.min(L, 0.56), C, H)
    t.solidT = '#FFFFFF'
    if (L > 0.62) {
      t.solid = lch(cl(L, 0.79, 0.87), Math.min(C, yl ? 0.155 : 0.115), h(4))
      t.solidT = lch(0.27, 0.06, H)
    } else if (contrast('#FFFFFF', t.solid) < 4.6) {
      t.solid = deep('#FFFFFF', Math.min(L, 0.56), C)
    }
    Object.assign(t, {
      a1: lch(L + (0.92 - L) * 0.45, C * 0.72, h(8)),
      a2,
      f1: lch(Math.max(0.905, L + 0.13), C * 0.29, h(14)),
      f2: lch(Math.max(0.81, L + 0.07), C * 0.55, h(9)),
      glow: lch(Math.min(yl ? 0.87 : 0.78, L + 0.1), C * 0.8, h(4)),
      det: yl ? lch(0.36, 0.07, H) : '#FFFFFF',
      go: '.32',
      rim: '1',
      fo: '.55'
    })
    t.wash = [t.bg].concat([[0, 0.047], [-42, 0.046], [38, 0.045], [-8, 0.047], [-30, 0.045]].map((x) => pale(H + x[0] + 360, x[1], 1)))
    t.gs = 'linear-gradient(135deg,rgba(255,255,255,.80),rgba(255,255,255,.58) 48%,rgba(255,255,255,.72))'
    t.gthick = 'linear-gradient(135deg,rgba(255,255,255,.90),rgba(255,255,255,.80) 50%,rgba(255,255,255,.88))'
    t.gthin = 'linear-gradient(135deg,rgba(255,255,255,.62),rgba(255,255,255,.36) 50%,rgba(255,255,255,.50))'
    t.gsh = '0 12px 32px rgba(54,57,62,.15),0 2px 8px rgba(54,57,62,.07),inset 0 0 0 .5px rgba(255,255,255,.7),inset 1.5px 1.5px 1px -.5px rgba(255,255,255,1),inset -1.5px -1.5px 1px -.5px rgba(255,255,255,.85),inset 0 0 12px rgba(255,255,255,.45)'
    t.lens = `linear-gradient(160deg,rgba(${tri(t.a1)},.46),rgba(${tri(t.a2)},.24))`
    t.lsh = `inset 0 0 0 .5px rgba(255,255,255,.7),inset 1.2px 1.4px 1px -.4px rgba(255,255,255,.95),inset -1px -1.2px 1px -.4px rgba(255,255,255,.75),0 3px 10px rgba(${tri(t.a2)},.18)`
    t.gbr = '1.06'
    t.ph = '1'
  } else {
    const w = H > 15 && H < 120 ? 0.55 : 1
    Object.assign(t, {
      bg: lch(0.165, 0.014 * w, H),
      ink: '#EEF1F5',
      sub: '#A3ACB9',
      off: '#C9D0DA',
      card: lch(0.225, 0.018 * w, H),
      up: lch(0.31, 0.03 * w, H),
      fill: lch(0.28, 0.023 * w, H),
      sh: '0,0,0',
      sw: '#4A525E',
      err: '#FF8D85',
      scrim: '0,0,0'
    })
    t.btn = lch(0.36, Math.min(0.085, C * 0.5) * (w < 1 ? 0.72 : 1), H)
    t.btnT = deep(t.btn, 0.9, Math.min(0.06, C * 0.32))
    t.on = deep(t.fill, 0.83, Math.min(0.11, C * 0.6))
    t.own = lch(0.355, Math.min(0.1, C * 0.6) * (w < 1 ? 0.72 : 1), H)
    t.solid = lch(cl(L, 0.66, yl ? 0.83 : 0.76), C * 0.78, h(4))
    t.solidT = lch(0.2, 0.03, H)
    Object.assign(t, {
      a1: lch(L + 0.1, C * 0.8, h(6)),
      a2: lch(L - 0.03, C * 0.95, H),
      f1: lch(Math.max(0.8, L + 0.05), C * 0.42, h(12)),
      f2: lch(Math.max(0.67, L - 0.02), C * 0.62, h(6)),
      glow: lch(L, C * 0.8, H),
      det: yl ? lch(0.24, 0.05, H) : '#FFFFFF',
      go: '.26',
      rim: '.62',
      fo: '.30'
    })
    t.wash = [t.bg].concat([[0, 0.3, 0.075], [-42, 0.27, 0.05], [38, 0.27, 0.065], [-8, 0.29, 0.07], [-30, 0.26, 0.055]].map((x) => lch(x[1], Math.min(x[2], C * 0.5) * (w < 1 ? 0.75 : 1), H + x[0] + 360)))
    const g = tri(lch(0.42, 0.03, H))
    const g2 = tri(lch(0.24, 0.02, H))
    t.gs = `linear-gradient(135deg,rgba(${g},.62),rgba(${g2},.60) 48%,rgba(${g},.50))`
    t.gthick = `linear-gradient(135deg,rgba(${g2},.90),rgba(${g2},.84) 50%,rgba(${g2},.90))`
    t.gthin = `linear-gradient(135deg,rgba(${g},.52),rgba(${g2},.40) 50%,rgba(${g},.42))`
    t.gsh = '0 14px 34px rgba(0,0,0,.46),0 2px 6px rgba(0,0,0,.30),inset 0 0 0 .5px rgba(255,255,255,.08),inset 1.4px 1.4px 1px -.5px rgba(255,255,255,.26),inset -1.4px -1.4px 1px -.5px rgba(255,255,255,.10),inset 0 0 12px rgba(255,255,255,.05)'
    t.lens = `linear-gradient(160deg,rgba(${tri(t.a1)},.36),rgba(${tri(t.a2)},.26))`
    t.lsh = 'inset 0 0 0 .5px rgba(255,255,255,.18),inset 1.2px 1.4px 1px -.4px rgba(255,255,255,.42),inset -1px -1.2px 1px -.4px rgba(255,255,255,.20),0 3px 10px rgba(0,0,0,.25)'
    t.gbr = '1.18'
    t.ph = '.9'
  }
  t.bg0 = tri(t.bg)
  return t
}

export const hslToHex = (h, s, l) => {
  const f = (n) => {
    const k = (n + h / 30) % 12
    return l - s * Math.min(l, 1 - l) * Math.max(-1, Math.min(k - 3, 9 - k, 1))
  }
  return hex([f(0) * 255, f(8) * 255, f(4) * 255])
}

export const hexToHsl = (x) => {
  const [r, g, b] = rgb(x).map((v) => v / 255)
  const a = Math.max(r, g, b)
  const i = Math.min(r, g, b)
  const l = (a + i) / 2
  const d = a - i
  if (!d) return [0, 0, l]
  const h = a === r ? ((g - b) / d + 6) % 6 : a === g ? (b - r) / d + 2 : (r - g) / d + 4
  return [h * 60, d / (1 - Math.abs(2 * l - 1)), l]
}

export const VEQNIX_PRESETS = [
  { name: '清透蓝', seed: '#1E6FE8', grad: ['#5CABFD', '#1E6FE8'], checkColor: '#FFFFFF' },
  { name: '浅杏', seed: '#FF7E50', grad: ['#FEAD84', '#FF7E50'], checkColor: '#FFFFFF' },
  { name: '薄荷绿', seed: '#1FA97A', grad: ['#70C9AE', '#1FA97A'], checkColor: '#FFFFFF' },
  { name: '樱花粉', seed: '#F0719B', grad: ['#FEA0B0', '#F0719B'], checkColor: '#FFFFFF' },
  { name: '香芋紫', seed: '#8A6BE0', grad: ['#A6A3F9', '#8A6BE0'], checkColor: '#FFFFFF' },
  { name: '柠檬黄', seed: '#F5C518', grad: ['#F2D574', '#F5C518'], checkColor: '#312500' }
]
