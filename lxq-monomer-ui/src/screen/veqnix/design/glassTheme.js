import { makeTheme, hexToHsl, toLch, lch } from './theme'

export const ORIGINAL_SEED = '#5A68F8'

// The environment and the controls can follow different seeds. Never filter content photos.
export function glassTheme(seed, dark, scope, texture, opaque) {
  const wall = makeTheme(seed, dark)
  const [, chroma, hue] = toLch(wall.seed)
  const original = seed === ORIGINAL_SEED
  const classic = original || scope === 'wall'
  const t = classic ? makeTheme(ORIGINAL_SEED, dark) : wall
  const strength = Math.max(.52, Math.min(1.12, chroma * 5.8))
  const accent = classic ? (dark ? '#B8DFFF' : '#334DD6') : t.on
  const start = classic ? '#2677f6' : lch(.51, Math.min(chroma,.156), hue-9)
  const end = classic ? '#6936e9' : lch(.45, Math.min(chroma,.176), hue+10)
  const solid = classic ? '#4d53e5' : lch(.48, Math.min(chroma,.175), hue)
  return {
    ...t, on: accent, btnT: accent, solid, solidT: '#fff',
    ok: dark ? '#73EBAE' : '#08633E',
    warn: dark ? '#FFC378' : '#874205',
    ink: dark ? '#FCFCFF' : '#122044',
    sub: dark ? '#C4CDEA' : '#465476',
    bg: original ? (dark ? '#0c132c' : '#dfebff') : lch(dark ? .24 : .92, dark ? .037 : .045, hue),
    card: classic ? (dark ? '#192449' : '#f6f9ff') : t.card,
    line: dark ? '#ceddff2d' : '#394c8d21',
    'lg-filter': original ? 'none' : 'hue-rotate(' + (hexToHsl(wall.seed)[0]-233) +
      'deg) saturate(' + strength * (dark ? .51 : 1) + ')' + (dark ? ' brightness(.84)' : ''),
    'lg-texture': String(texture / 100),
    'lg-action': 'radial-gradient(ellipse at 20% 0,#99e0ff72,transparent 50%),linear-gradient(130deg,'+start+' 3%,'+solid+' 58%,'+end+')',
    'lg-sheet': opaque ? 'var(--card)' : classic ? (dark ? '#151e4959' : '#f5faff6c') :
      'color-mix(in srgb,var(--card) 52%,transparent)',
    'lg-blur': opaque ? 'none' : 'blur(15px) saturate(148%)'
  }
}
