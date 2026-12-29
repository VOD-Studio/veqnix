import * as T from 'three'
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js'
const PI = Math.PI,
  rnd = Math.random
export function effects(scene) {
  const feather = new T.SphereGeometry(1, 8, 5)
  const part = new T.InstancedMesh(feather, new T.MeshLambertMaterial(), 192)
  part.instanceMatrix.setUsage(T.DynamicDrawUsage)
  part.frustumCulled = false
  scene.add(part)
  let bits = []
  const dummy = new T.Object3D(),
    c = new T.Color()
  function burst(x, y, z, n = 25, mode = 'feathers', vx = 0, vz = 0) {
    for (let i = 0; i < n; i++) {
      const a = rnd() * PI * 2,
        v = 1 + rnd() * 5,
        s = mode === 'feathers' ? 0.16 + rnd() * 0.16 : mode === 'speed' ? 0.1 : 0.06 + rnd() * 0.085
      let col =
        mode === 'feathers'
          ? rnd() < 0.78
            ? 0xfffbee
            : 0x37486a
          : mode === 'splash'
            ? 0x89efff
            : mode === 'speed'
              ? rnd() < 0.5
                ? 0xffca29
                : 0x2efbfa
              : mode === 'sand'
                ? 0xffd993
                : rnd() < 0.5
                  ? 0xffcc2f
                  : 0xff6741
      const life = mode === 'feathers' ? 1.25 + rnd() * 0.89 : mode === 'speed' ? 0.26 : 0.41 + rnd() * 0.36
      bits.push({
        x,
        y,
        z,
        dx: vx + Math.cos(a) * v,
        dy: mode === 'speed' ? rnd() * 2 : rnd() * 5 + 2,
        dz: vz + Math.sin(a) * v,
        s,
        life,
        max: life,
        col,
        a,
        mode
      })
    }
    if (bits.length > 192) bits.splice(0, bits.length - 192)
  }
  const glint = []
  const coins = [
    [-2, -34],
    [17, -40],
    [57, -76],
    [-28, -100],
    [-76, -100],
    [-4, -155],
    [23, -220],
    [122, -192],
    [193, -160],
    [91, -100],
    [234, -37],
    [119, 1],
    [41, 20],
    [-2, 64],
    [-4, 134],
    [56, 165],
    [181, 202],
    [88, 260],
    [-1, 238],
    [114, 120],
    [215, 80],
    [176, 29],
    [60, -267],
    [2, -258]
  ]
  const body = new T.SphereGeometry(1, 14, 8).scale(0.64, 0.35, 0.2)
  const tail = new T.ConeGeometry(0.39, 0.59, 3).rotateZ(-PI / 2).translate(-0.57, 0, 0)
  const fin = new T.ConeGeometry(0.2, 0.28, 4).translate(-0.07, 0.33, 0)
  const ir = new T.TorusGeometry(1, 0.046, 6, 40)
  const dots = [-0.195, 0.195].map((z) => new T.SphereGeometry(0.057, 6, 4).translate(0.34, 0.075, z * 0.72))
  const geos = [mergeGeometries([body, tail, fin]), ir, mergeGeometries(dots)]
  const materials = [
    new T.MeshStandardMaterial({
      color: 0xffbd00,
      emissive: 0xd84e00,
      emissiveIntensity: 0.54,
      roughness: 0.3
    }),
    new T.MeshBasicMaterial({ color: 0xffeb67 }),
    new T.MeshBasicMaterial({ color: 0x0d243a })
  ]
  for (let [x, z] of coins) {
    let obj = new T.Group()
    scene.add(obj)
    geos.forEach((g, i) => obj.add(new T.Mesh(g, materials[i])))
    obj.scale.setScalar(0.76)
    obj.position.set(x, 1.3, z)
    glint.push({ obj, x, z, taken: false })
  }
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = 128
  const ctx = canvas.getContext('2d'),
    g = ctx.createRadialGradient(64, 64, 0, 64, 64, 64)
  g.addColorStop(0, '#190f26e4')
  g.addColorStop(0.32, '#180b2573')
  g.addColorStop(0.58, '#170b2531')
  g.addColorStop(1, '#10072000')
  ctx.fillStyle = g
  ctx.fillRect(0, 0, 128, 128)
  const shade = new T.MeshBasicMaterial({
    map: new T.CanvasTexture(canvas),
    transparent: true,
    opacity: 0.64,
    depthWrite: false
  })
  const plane = new T.PlaneGeometry(1.76, 3.65).rotateX(-PI / 2)
  function shadow() {
    const obj = new T.Mesh(plane, shade)
    scene.add(obj)
    return obj
  }
  function update(dt, t, x, z) {
    let i = 0
    bits = bits.filter((a) => a.life > 0)
    for (let a of bits) {
      a.life -= dt
      a.x += a.dx * dt
      a.z += a.dz * dt
      a.y += a.dy * dt
      a.dy -= dt * (a.mode === 'feathers' ? 10 : 19)
      a.y = Math.max(0.12, a.y)
      if (a.y <= 0.13) {
        a.dy = 0
        a.dz *= 0.8
        a.dx *= 0.8
      }
      dummy.position.set(a.x, a.y, a.z)
      dummy.rotation.set(a.a + t * 10, t * 4, a.a + t * 7)
      let s = a.s * Math.min(1, Math.max(0.001, a.life * 3))
      dummy.scale.set(s, s * 0.32, s * 0.087)
      dummy.updateMatrix()
      part.setMatrixAt(i, dummy.matrix)
      part.setColorAt(i++, c.set(a.col))
    }
    part.count = i
    part.instanceMatrix.needsUpdate = true
    if (part.instanceColor) part.instanceColor.needsUpdate = true
    for (let a of glint) {
      a.obj.visible = !a.taken && (a.x - x) ** 2 + (a.z - z) ** 2 < 85 ** 2
      if (!a.obj.visible) continue
      a.obj.position.y = 1.39 + 0.18 * Math.sin(t * 3 + a.z)
      a.obj.rotation.y = t * 1.81 + a.x
    }
  }
  return {
    update,
    items: glint,
    burst,
    shadow,
    clear() {
      bits = []
      for (let a of glint) a.taken = false
    }
  }
}
