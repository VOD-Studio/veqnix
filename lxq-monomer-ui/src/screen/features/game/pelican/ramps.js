import * as T from 'three'
export const ramps = [
  [-2.35, -67],
  [2.38, -192],
  [2.35, 113],
  [-2.4, 222],
  [35, -38, 1],
  [87, 18, 1],
  [62, -131],
  [118, 50],
  [181, 230],
  [209, -102, 1],
  [155, 142, 1],
  [238, -65],
  [90, -218, 1]
]
const half = 4.45,
  height = 1.03,
  width = 3.6
const angle = Math.atan(height / half),
  length = Math.hypot(half, height)
export function placeRamps(scene) {
  const material = new T.MeshLambertMaterial({ vertexColors: true })
  const p = [],
    c = [],
    n = []
  const col = new T.Color(),
    v = new T.Vector3()
  function plane(x, z, across = false) {
    for (let s of [-1, 1]) {
      const a = new T.Vector3(0, Math.cos(angle), s * Math.sin(angle))
      if (across) a.applyAxisAngle(new T.Vector3(0, 1, 0), Math.PI / 2)
      const draw = (u, d, u2, d2, color, lift = 0.01, offset = 0) => {
        col.setHex(color)
        for (let [px, py] of [
          [u, d],
          [u2, d + offset],
          [u2, d2 + offset],
          [u, d],
          [u2, d2 + offset],
          [u, d2]
        ]) {
          v.set(px * s, height * (py / length) + lift, (1 - py / length) * s * half)
          if (across) v.set(v.z, v.y, -v.x)
          p.push(x + v.x, v.y, z + v.z)
          n.push(a.x, a.y, a.z)
          c.push(col.r, col.g, col.b)
        }
      }
      for (let side of [-1, 1]) {
        col.setHex(0x202746)
        for (let [d, y] of [
          [0, 0],
          [0, height],
          [s * half, 0]
        ]) {
          const u = (side * width) / 2
          p.push(x + (across ? d : u), y, z + (across ? -u : d))
          c.push(col.r, col.g, col.b)
          n.push(across ? 0 : side, 0, across ? -side : 0)
        }
      }
      draw(-1.8, 0, 1.8, length, 0x142e4d)
      for (let side of [-1, 1]) {
        draw(1.54 * side, 0, 1.8 * side, length, 0xff4268, 0.018)
        draw(1.41 * side, 0, 1.48 * side, length, 0xfbeaa6, 0.02)
        for (let j = 0; j < 3; j++)
          draw(1.18 * side, 0.39 + 1.25 * j, 0, 0.88 + 1.25 * j, j === 2 ? 0x50ffbd : 0xffce36, 0.024, 0.67)
      }
    }
  }
  for (const r of ramps) plane(...r)
  const g = new T.BufferGeometry()
  g.setAttribute('position', new T.Float32BufferAttribute(p, 3))
  g.setAttribute('normal', new T.Float32BufferAttribute(n, 3))
  g.setAttribute('color', new T.Float32BufferAttribute(c, 3))
  material.side = T.DoubleSide
  const obj = new T.Mesh(g, material)
  obj.receiveShadow = true
  scene.add(obj)
}
export function rampAt(x, z) {
  for (const [rx, rz, across] of ramps) {
    const along = across ? x - rx : z - rz,
      lateral = across ? z - rz : x - rx
    if (Math.abs(lateral) < width / 2 && Math.abs(along) < half)
      return { height: height * (1 - Math.abs(along) / half), along, across }
  }
  return null
}
