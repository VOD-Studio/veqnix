import * as T from 'three'

// Every rigid part gets one weighted bone. This keeps each bird and each bike
// to a single draw, including the pedals, steering column and webbed feet.
const UP = new T.Vector3(0, 1, 0),
  PI = Math.PI,
  TAU = 2 * PI
const V = (x = 0, y = 0, z = 0) => new T.Vector3(x, y, z)
const rot = (x = 0, y = 0, z = 0) => new T.Quaternion().setFromEuler(new T.Euler(x, y, z, 'YXZ'))
const qto = (a, b) => new T.Quaternion().setFromUnitVectors(a, b)
const geomCache = new Map(),
  partCache = new Map()
const mat = new T.MeshStandardMaterial({ vertexColors: true, roughness: 0.62, metalness: 0.018 })
function primitive(key, f) {
  if (!geomCache.has(key)) geomCache.set(key, f())
  return geomCache.get(key)
}
const white = 0xfffdf1,
  shadow = 0xd6e3ec,
  charcoal = 0x22223a,
  ink = 0x11162d,
  amber = 0xffad19,
  sun = 0xffdc37,
  orange = 0xf77310,
  steel = 0xc8d7e4,
  pink = 0xff2d80
class Sculpt {
  constructor(fine) {
    this.fine = fine
    this.p = []
    this.n = []
    this.c = []
    this.idx = []
    this.j = []
    this.w = []
    this.parents = {}
  }
  joint(name, parent = null) {
    this.boneIndex = Object.keys(this.parents).length
    this.parents[name] = parent
  }
  resume(name) {
    this.boneIndex = Object.keys(this.parents).indexOf(name)
  }
  put(g, col, at, scale, quat, shade = 0.14) {
    const m = new T.Matrix4().compose(V(...at), quat || rot(), V(...scale))
    const nm = new T.Matrix3().getNormalMatrix(m)
    const pos = g.attributes.position,
      nor = g.attributes.normal,
      i0 = this.p.length / 3
    const u = V(),
      n = V(),
      c = new T.Color(col)
    for (let i = 0; i < pos.count; i++) {
      u.fromBufferAttribute(pos, i).applyMatrix4(m)
      n.fromBufferAttribute(nor, i).applyNormalMatrix(nm)
      const k = 1 - shade * (1 - n.y) * 0.5
      this.p.push(u.x, u.y, u.z)
      this.n.push(n.x, n.y, n.z)
      this.c.push(c.r * k, c.g * k, c.b * k)
      this.j.push(this.boneIndex, 0, 0, 0)
      this.w.push(1, 0, 0, 0)
    }
    const a = g.index?.array
    if (a) for (let i = 0; i < a.length; i++) this.idx.push(i0 + a[i])
    else for (let i = 0; i < pos.count; i++) this.idx.push(i0 + i)
  }
  ball(color, at, size, q, n = 12) {
    const d = this.fine ? n : Math.max(6, Math.floor(n * 0.62))
    this.put(
      primitive('s' + d, () => new T.SphereGeometry(1, d, Math.max(4, Math.ceil(d * 0.62)))),
      color,
      at,
      size,
      q,
      0.26
    )
  }
  box(c, p, s, q) {
    this.put(
      primitive('box', () => new T.BoxGeometry()),
      c,
      p,
      s,
      q
    )
  }
  rod(c, a, b, r, r2 = r, s = 8) {
    const d = V(...b).sub(V(...a)),
      len = d.length()
    const n = this.fine ? s : Math.max(5, Math.floor(s * 0.75))
    this.put(
      primitive('c' + n + '-' + r2 / r, () => new T.CylinderGeometry(r2 / r, 1, 1, n)),
      c,
      V(...a)
        .lerp(V(...b), 0.5)
        .toArray(),
      [r, len, r],
      qto(UP, d.normalize())
    )
  }
  ring(c, at, r, thick, q = rot(PI / 2), count = 32, sides = 6) {
    count = this.fine ? count : Math.max(12, Math.floor(count * 0.7))
    sides = this.fine ? sides : Math.max(4, sides - 2)
    this.put(
      primitive(
        'r' + r + '-' + thick + '-' + count + '-' + sides,
        () => new T.TorusGeometry(r, thick, sides, count)
      ),
      c,
      at,
      [1, 1, 1],
      q
    )
  }
  // Smooth sections [z, y, half width, half height], ordered from back to front.
  loft(col, rows, at = [0, 0, 0], q = rot(), steps = 18) {
    const p = [],
      ii = []
    if (!this.fine) steps = Math.ceil((steps * 2) / 3)
    for (let i = 0; i < rows.length; i++) {
      const [z, y, w, h] = rows[i]
      for (let j = 0; j < steps; j++) {
        const phi = (j * TAU) / steps,
          a = i * steps + j,
          b = i * steps + ((j + 1) % steps)
        p.push(w * Math.cos(phi), y + h * Math.sin(phi), z)
        if (i) ii.push(a, b, b - steps, b - steps, a - steps, a)
      }
    }
    const g = new T.BufferGeometry()
    g.setAttribute('position', new T.Float32BufferAttribute(p, 3))
    g.setIndex(ii)
    g.computeVertexNormals()
    this.put(g, col, at, [1, 1, 1], q, 0.21)
  }
  finish() {
    const g = new T.BufferGeometry()
    g.setAttribute('position', new T.Float32BufferAttribute(this.p, 3))
    g.setAttribute('normal', new T.Float32BufferAttribute(this.n, 3))
    g.setAttribute('color', new T.Float32BufferAttribute(this.c, 3))
    g.setAttribute('skinIndex', new T.Uint16BufferAttribute(this.j, 4))
    g.setAttribute('skinWeight', new T.Float32BufferAttribute(this.w, 4))
    g.setIndex(this.idx)
    return { g, parents: this.parents }
  }
}
function rig(key, make, coarse) {
  if (!partCache.has(key)) partCache.set(key, make())
  const { g, parents } = partCache.get(key)
  const mesh = new T.SkinnedMesh(g, mat)
  mesh.castShadow = true
  const joints = {}
  for (const name of Object.keys(parents)) {
    const b = new T.Bone()
    b.name = name
    joints[name] = b
  }
  for (const name of Object.keys(parents)) {
    ;(joints[parents[name]] || mesh).add(joints[name])
  }
  mesh.bind(new T.Skeleton(Object.values(joints)))
  mesh.boundingSphere = new T.Sphere(V(0, 1.45, 0), 2.55)
  if (coarse) {
    // Both levels use exactly the same bone order. Swap after rendering so
    // Three can safely cache the geometry for all passes of the current frame.
    const farKey = key + '-far'
    if (!partCache.has(farKey)) {
      const b = new Sculpt(false)
      b.parents = parents
      coarse(b)
      partCache.set(farKey, b.finish())
    }
    const distant = partCache.get(farKey).g
    mesh.onAfterRender = (_renderer, _scene, camera) => {
      const a = camera.matrixWorld.elements,
        c = mesh.matrixWorld.elements
      const dist = (a[12] - c[12]) ** 2 + (a[13] - c[13]) ** 2 + (a[14] - c[14]) ** 2
      if (dist > 24 ** 2) mesh.geometry = distant
      else if (dist < 21 ** 2) mesh.geometry = g
    }
  }
  return { mesh, joints }
}
const paints = [
  [0x04cfbf, 0x057787, 0xff4b79],
  [0xff338e, 0x962261, 0x99ff5e],
  [0xffc713, 0xe96711, 0x302f46],
  [0xfb3021, 0xaf1928, 0xffdf50],
  [0x25488c, 0x141735, 0xffffff]
]
function bicycle(id, fine) {
  const b = new Sculpt(fine)
  const [body, dark, accent] = paints[id]
  const cop = id === 4,
    city = id === 0,
    bmx = id === 2,
    race = id === 3,
    sport = id === 1
  const fat = bmx ? 0.064 : race ? 0.034 : city ? 0.055 : 0.048
  const pitch = 0.405 - fat,
    mx = rot(0, PI / 2)
  for (const end of ['back', 'front']) {
    b.joint(end, end === 'front' ? 'fork' : null)
    b.ring(0x191828, [0, 0, 0], pitch, fat, mx, 44, 10)
    for (const sign of [-1, 1]) {
      if (city || race)
        b.ring(
          city ? 0xffefcf : accent,
          [sign * fat * 0.91, 0, 0],
          pitch - 0.012,
          city ? 0.016 : 0.006,
          mx,
          40,
          5
        )
      b.ring(bmx ? body : steel, [sign * 0.014, 0, 0], pitch - fat, 0.014, mx, 40)
    }
    b.ring(city ? dark : bmx ? charcoal : body, [0, 0, 0], pitch - fat - 0.016, 0.015, mx, 40)
    const count = race ? 5 : bmx ? 6 : fine ? 20 : 12
    for (let i = 0; i < count; i++) {
      const a = (i * TAU) / count
      const step = i % 2 === 0 ? 1 : -1
      const pt = [0, Math.cos(a) * (pitch - fat), Math.sin(a) * (pitch - fat)]
      if (race || bmx) {
        b.rod(race ? ink : charcoal, [0, 0, 0], pt, 0.041, 0.02, 6)
        b.rod(race ? body : accent, [0.012, 0.07 * Math.cos(a), 0.07 * Math.sin(a)], pt, 0.014, 0.009, 5)
      } else {
        b.rod(steel, [step * 0.064, 0, 0], pt, 0.0055, 0.0035, 4)
        if (i % (count / 2) === 0)
          b.rod(
            amber,
            pt.map((t) => t * 0.68),
            pt.map((t) => t * 0.9),
            0.013
          )
      }
    }
    b.rod(steel, [-0.108, 0, 0], [0.108, 0, 0], 0.041, 0.041, 10)
    b.rod(dark, [-0.061, 0, 0], [0.061, 0, 0], 0.059, 0.059, 12)
  }
  b.joint('frame')
  const hub = [0, 0.405, 0.77],
    seat = [0, 0.96, 0.19],
    stem = [0, 1.066, -0.611],
    downtube = [0, 0.79, -0.68],
    gear = [0, 0.42, 0]
  const pipe = (p, Q, r = 0.04, c = body) => b.rod(c, p, Q, r, r, 10)
  for (const k of [-1, 1]) {
    const axle = [k * 0.105, 0.405, 0.77]
    pipe(axle, seat, race ? 0.025 : 0.022)
    pipe(axle, gear, 0.027)
    pipe([k * 0.124, 0.405, 0.77], [k * 0.089, 0.405, 0.77], 0.038, dark)
    if (bmx) pipe(axle, [k * 0.21, 0.405, 0.77], 0.029, charcoal)
  }
  pipe(gear, seat, bmx ? 0.053 : 0.043)
  if (city) {
    // Bent twin tubing, steel trim and a classic luggage rack.
    for (const dy of [0, 0.112]) {
      const line = [
        [0, 0.68 + dy, 0.11],
        [0, 0.65 + dy, -0.2],
        [0, 0.693 + dy, -0.4],
        [0, 0.864 + dy, -0.657]
      ]
      for (let i = 1; i < line.length; i++) {
        pipe(line[i - 1], line[i], 0.032)
        b.ball(body, line[i], [0.032, 0.032, 0.032])
      }
    }
    const rack = [0, 0.885, 0.78]
    b.box(dark, rack, [0.235, 0.033, 0.55])
    for (const k of [-1, 1]) {
      pipe([k * 0.11, 0.406, 0.77], [k * 0.11, 0.88, 0.96], 0.013, steel)
      pipe([k * 0.11, 0.406, 0.77], [k * 0.11, 0.88, 0.55], 0.013, steel)
      pipe([k * 0.11, 0.885, 0.51], [k * 0.11, 0.885, 1.06], 0.014, steel)
    }
    for (let i = 0; i < 5; i++) b.box(0xffcb89, [0, 0.909, 0.56 + i * 0.11], [0.19, 0.022, 0.091])
    b.box(steel, [0, 0.871, 1.059], [0.149, 0.088, 0.02])
    b.box(0xef1837, [0, 0.871, 1.072], [0.116, 0.06, 0.016])
  } else {
    pipe(bmx ? [0, 0.75, 0.12] : seat, stem, race ? 0.047 : 0.036)
    pipe(gear, downtube, race ? 0.068 : 0.052)
    pipe([0, 0.57, -0.276], [0, 0.641, -0.4], race ? 0.07 : 0.054, accent)
    if (race) {
      pipe(gear, [0, 0.76, 0.376], 0.042, dark)
      pipe([0, 0.69, 0.298], hub, 0.024, dark)
    }
    if (cop) {
      b.box(ink, [0, 0.943, 0.79], [0.45, 0.235, 0.448])
      b.box(body, [0, 1.05, 0.79], [0.459, 0.062, 0.46])
      b.box(white, [0, 0.933, 1.017], [0.441, 0.062, 0.014])
      b.joint('lights')
      for (const k of [-1, 1]) {
        b.box(k === 1 ? 0x21afff : 0xff2647, [k * 0.118, 0, 0], [0.221, 0.104, 0.149])
        b.box(white, [k * 0.118, 0, 0.074], [0.099, 0.033, 0.01])
      }
      b.resume('frame')
    }
  }
  pipe([0, 0.777, -0.682], [0, 1.08, -0.608], 0.063)
  pipe([0, 1.014, -0.623], [0, 1.061, -0.611], 0.065, accent)
  pipe([0, 0.92, 0.174], [0, 1.081, 0.229], 0.032, steel)
  pipe([0, 0.947, 0.184], [0, 0.99, 0.197], 0.051, dark)
  b.ball(ink, [0, 1.078, 0.211], [0.179, 0.064, 0.241], rot(0.06), 16)
  b.ball(city ? 0x994935 : charcoal, [0, 1.113, 0.24], [0.178, 0.063, 0.21], rot(0.06), 16)
  // Gear, two chain runs and crankset.
  for (const s of [-1, 1]) pipe([0.129, 0.42 + s * 0.133, 0], [0.129, 0.406 + s * 0.064, 0.77], 0.009, ink)
  b.ring(charcoal, [0.129, 0.42, 0], 0.118, 0.022, mx, 26)
  b.ring(ink, [0.129, 0.405, 0.77], 0.055, 0.014, mx, 18)
  b.joint('crank')
  for (const k of [-1, 1]) {
    pipe([k * 0.154, 0, 0], [k * 0.154, k * 0.206, 0], 0.022, steel)
    pipe([k * 0.146, k * 0.206, 0], [k * 0.287, k * 0.206, 0], 0.018, ink)
    b.joint('pedal' + k, 'crank')
    b.box(charcoal, [0, 0, 0], [0.156, 0.046, 0.103])
    b.box(amber, [k * 0.077, 0, 0], [0.005, 0.023, 0.076])
    b.resume('crank')
  }
  pipe([-0.18, 0, 0], [0.18, 0, 0], 0.034, dark)
  b.joint('fork')
  for (const k of [-1, 1]) {
    const axle = [k * 0.105, 0, 0]
    pipe(axle, [k * 0.066, 0.369, 0.084], 0.029)
    pipe([k * 0.066, 0.369, 0.084], [0, 0.442, 0.096], 0.041, dark)
    pipe([k * 0.064, 0.325, 0.071], [k * 0.047, 0.398, 0.091], 0.033, accent)
    if (bmx) pipe(axle, [k * 0.21, 0, 0], 0.03, ink)
  }
  pipe([0, 0.393, 0.095], [0, 0.868, 0.194], 0.035, steel)
  pipe([0, 0.868, 0.194], [0, 0.951, 0.04], 0.038, dark)
  const bars = race ? ink : steel
  pipe([-0.31, 0.951, 0.04], [0.31, 0.951, 0.04], 0.023, bars)
  for (const k of [-1, 1]) {
    const from = [k * 0.31, 0.951, 0.04],
      knee = [k * 0.39, 1.056, 0.106],
      grip = [k * 0.55, 1.056, 0.125]
    pipe(from, knee, 0.024, bars)
    pipe(knee, grip, 0.034, city ? 0x903527 : ink)
    pipe(grip, [k * 0.58, 1.056, 0.126], 0.036, accent)
    pipe([k * 0.398, 1.046, 0.093], [k * 0.478, 1.009, 0.028], 0.011, steel)
    if (race) {
      pipe(knee, [k * 0.393, 0.946, -0.036], 0.031, ink)
      pipe([k * 0.393, 0.946, -0.036], [k * 0.393, 0.883, 0.14], 0.031, ink)
    }
    if (fine) {
      pipe([k * 0.37, 1.016, 0.085], [k * 0.294, 0.898, -0.106], 0.008, ink)
      pipe([k * 0.294, 0.898, -0.106], [0, 0.692, 0.102], 0.008, ink)
    }
  }
  if (city || cop) {
    b.ball(dark, [0, 0.782, 0.043], [0.093, 0.093, 0.11])
    b.ball(0xfff5ad, [0, 0.782, -0.025], [0.079, 0.079, 0.063])
    b.ball(sun, [-0.305, 0.988, 0.039], [0.056, 0.043, 0.056])
  }
  return b.finish()
}
// The shirt print sits directly on the ellipsoid, including on the shoulders.
// Small projected motifs keep a sharp silhouette at any pixel ratio.
function bloom(b, at, s, lon, lat, size, petals, leaves, seed) {
  const center = V(Math.sin(lon) * Math.cos(lat), Math.sin(lat), Math.cos(lon) * Math.cos(lat))
  const side = V(Math.cos(lon), 0, -Math.sin(lon)),
    top = center.clone().cross(side)
  function patch(c, pt, h) {
    const p = [],
      ii = []
    pt.forEach(([x, y], i) => {
      const point = center
        .clone()
        .addScaledVector(side, (x * size) / s[0])
        .addScaledVector(top, (y * size) / s[1])
      point
        .normalize()
        .multiplyScalar(1 + h)
        .multiply(V(...s))
        .add(V(...at))
      p.push(point.x, point.y, point.z)
      if (i > 1) ii.push(0, i - 1, i)
    })
    const g = new T.BufferGeometry()
    g.setAttribute('position', new T.Float32BufferAttribute(p, 3))
    g.setIndex(ii)
    g.computeVertexNormals()
    b.put(g, c, [0, 0, 0], [1, 1, 1])
  }
  function axis(a, shape) {
    const c = Math.cos(a),
      s = Math.sin(a)
    return shape.map(([x, y]) => [x * c - y * s, x * s + y * c])
  }
  if (leaves !== null)
    for (const a of [seed + 0.7, seed + 1.58]) {
      patch(
        leaves,
        axis(a, [
          [0.28, 0],
          [0.9, -0.29],
          [1.21, -0.24],
          [1.64, 0.08],
          [1.18, 0.24],
          [0.84, 0.26]
        ]),
        0.022
      )
    }
  for (let i = 0; i < 5; i++)
    patch(
      petals,
      axis(seed + (i * TAU) / 5, [
        [0, 0],
        [0.49, -0.23],
        [0.74, -0.32],
        [0.97, -0.216],
        [1.04, 0.041],
        [0.94, 0.27],
        [0.75, 0.335],
        [0.42, 0.21]
      ]),
      0.031
    )
  patch(
    0xffce27,
    Array.from({ length: 8 }, (_, i) => [0.222 * Math.cos((i * PI) / 4), 0.222 * Math.sin((i * PI) / 4)]),
    0.038
  )
}
const cast = [
  // shirt, lapel, hat, contrast, primary pattern
  [0xff2875, 0xda155b, 0x09cabc, 0xfff0c3, 0xffece1],
  [0xffb908, 0xf06126, 0xef3241, 0xffedc5, white],
  [0x03bcc0, 0x1465a7, 0x2956c4, sun, 0xffe686],
  [0x9043e2, 0x562b9d, 0xff42a0, 0xeaff5a, 0x66f3dc],
  [0x286cb0, 0x133664, white, 0xffce31, white],
  [0x45c771, 0x1c827a, 0xffb144, 0xfff49c, white],
  [0xfe6235, 0xc12e46, 0xf5ed43, 0x12e5ce, white],
  [0x213764, 0x101a3c, 0x1e2c56, 0xffc644, white]
]
function feather(b, base, tip, width, height, color, n = 12) {
  const dir = V(...tip).sub(V(...base)),
    length = dir.length()
  b.loft(
    color,
    [
      [0, 0, 0.001, 0.001],
      [-0.18 * length, 0, 0.79 * width, 0.85 * height],
      [-0.4 * length, 0, width, height],
      [-0.67 * length, 0, width * 0.84, height * 0.81],
      [-0.9 * length, 0.04 * length, width * 0.41, height * 0.39],
      [-length, 0.085 * length, 0.003, 0.003]
    ],
    base,
    qto(V(0, 0, -1), dir.normalize()),
    n
  )
}
function torso(b, style) {
  const [shirt, lapel, hat, contrast, print] = cast[style]
  b.joint('chest')
  // Seat and tail feathers fan out below the shirttail.
  b.ball(shadow, [0, -0.177, 0.095], [0.467, 0.394, 0.531], rot(0.155), 20)
  b.ball(white, [0, -0.149, 0.214], [0.441, 0.38, 0.492], rot(0.205), 20)
  b.joint('tail', 'chest')
  for (let j = -2; j <= 2; j++) {
    const gap = Math.abs(j)
    feather(
      b,
      [j * 0.064, 0, 0],
      [j * 0.155, 0.118 - gap * 0.076, 0.586 - gap * 0.084],
      0.122,
      0.098,
      gap === 2 ? charcoal : gap === 1 ? shadow : white
    )
    if (b.fine && gap !== 2)
      feather(
        b,
        [j * 0.073, 0.083, 0.033],
        [j * 0.148, 0.204 - gap * 0.074, 0.494 - gap * 0.083],
        0.1,
        0.063,
        white
      )
  }
  b.resume('chest')
  const center = [0, 0.022, -0.006],
    size = [0.498, 0.542, 0.56]
  b.ball(shirt, center, size, rot(), b.fine ? 32 : 20)
  if (style === 7) {
    b.ring(ink, [0, -0.223, 0], 0.452, 0.053)
    b.box(0xefad4f, [0.229, 0.224, -0.406], [0.126, 0.135, 0.038], rot(0, -0.474))
    b.box(charcoal, [0.244, 0.128, 0.482], [0.16, 0.189, 0.093], rot(0, 0.459))
    b.rod(ink, [0.263, 0.176, 0.471], [0.263, 0.415, 0.432], 0.013)
    for (const k of [-1, 1]) b.box(contrast, [k * 0.27, 0.308, 0.282], [0.135, 0.076, 0.096], rot(0, k * 0.7))
  } else if (style === 4 || style === 6) {
    for (let i = -1; i <= 1; i++) {
      b.ball(
        i === 0 ? lapel : white,
        [0, 0.02 + i * 0.15, -0.006],
        [0.526 - 0.019 * Math.abs(i), 0.115, 0.589 - 0.021 * Math.abs(i)],
        null,
        22
      )
    }
  } else {
    const lines = [
      [-0.316, 10],
      [0.094, 11],
      [0.492, 9],
      [0.86, 7]
    ]
    for (let j = 0; j < lines.length; j++) {
      const [lat, N] = lines[j]
      for (let i = 0; i < N; i++) {
        const a = ((i + (j % 2 === 0 ? 0.11 : 0.65)) * TAU) / N
        if (!b.fine && j === 3) continue
        const s = Math.sin(i * 137 + j * 24)
        bloom(
          b,
          center,
          size,
          a,
          lat + 0.042 * Math.cos(i * 6 + j),
          0.078 + 0.016 * s,
          i % 4 === 0 ? contrast : print,
          b.fine ? (i % 2 ? 0x0dbda9 : 0x097b7a) : null,
          a + 4 * s
        )
      }
    }
  }
  // Plump neck, feather collar and turned-up collar points.
  b.ball(white, [0, 0.484, -0.17], [0.278, 0.468, 0.304], rot(-0.276), 23)
  b.ball(lapel, [0, 0.402, -0.125], [0.398, 0.131, 0.404], rot(-0.125), 24)
  b.ball(shirt, [0, 0.431, -0.129], [0.356, 0.145, 0.383], rot(-0.125), 24)
  for (const k of [-1, 1]) {
    feather(b, [k * 0.107, 0.437, -0.337], [k * 0.321, 0.232, -0.456], 0.099, 0.05, lapel)
    feather(b, [k * 0.102, 0.467, -0.346], [k * 0.322, 0.26, -0.462], 0.116, 0.053, shirt)
  }
  if (style === 0 || style === 3) {
    b.ring(amber, [0, 0.533, -0.173], 0.307, 0.024, rot(PI / 2 - 0.24), 40)
    b.ring(sun, [0, 0.542, -0.173], 0.31, 0.013, rot(PI / 2 - 0.24), 40)
    b.rod(amber, [0, 0.481, -0.478], [0, 0.283, -0.512], 0.018)
    b.ball(sun, [0, 0.266, -0.532], [0.069, 0.084, 0.022])
  }
  for (let i = 0; i < 3; i++)
    b.ball(
      style === 7 ? sun : 0xffefe2,
      [0, 0.173 - i * 0.154, -0.569 + 0.021 * Math.abs(i - 1)],
      [0.023, 0.023, 0.014],
      null,
      8
    )
}
// A long asymmetrical bill with a hooked tip and deep throat pouch.
function bill(b) {
  b.joint('jaw', 'head')
  b.loft(0xff8c16, [
    [-0.19, -0.116, 0.119, 0.042],
    [-0.305, -0.151, 0.258, 0.162],
    [-0.518, -0.191, 0.275, 0.213],
    [-0.689, -0.197, 0.258, 0.221],
    [-0.865, -0.181, 0.227, 0.195],
    [-1.036, -0.156, 0.188, 0.149],
    [-1.229, -0.119, 0.128, 0.094],
    [-1.361, -0.098, 0.084, 0.058],
    [-1.431, -0.106, 0, 0]
  ])
  b.loft(0x9f3a16, [
    [-0.242, -0.054, 0.149, 0.014],
    [-0.335, -0.042, 0.284, 0.023],
    [-0.56, -0.044, 0.281, 0.025],
    [-0.791, -0.059, 0.246, 0.026],
    [-1.049, -0.067, 0.194, 0.024],
    [-1.238, -0.071, 0.135, 0.021],
    [-1.381, -0.079, 0.081, 0.012]
  ])
  b.ball(0xea5455, [0, -0.059, -0.693], [0.161, 0.049, 0.387], null, 12)
  b.resume('head')
  b.loft(amber, [
    [-0.252, 0.011, 0.169, 0.091],
    [-0.355, 0.043, 0.289, 0.123],
    [-0.477, 0.058, 0.302, 0.129],
    [-0.636, 0.044, 0.278, 0.117],
    [-0.808, 0.022, 0.255, 0.101],
    [-0.967, 0.008, 0.216, 0.09],
    [-1.182, -0.008, 0.16, 0.073],
    [-1.32, -0.026, 0.109, 0.064],
    [-1.412, -0.045, 0.063, 0.048],
    [-1.456, -0.084, 0.031, 0.031],
    [-1.446, -0.138, 0.008, 0.013]
  ])
  b.loft(
    0xffcc22,
    [
      [-0.336, 0.114, 0.129, 0.062],
      [-0.485, 0.131, 0.161, 0.067],
      [-0.637, 0.117, 0.138, 0.055],
      [-0.823, 0.077, 0.104, 0.052],
      [-1.034, 0.045, 0.094, 0.047],
      [-1.217, 0.029, 0.052, 0.028],
      [-1.357, 0.023, 0.006, 0.003]
    ],
    undefined,
    undefined,
    12
  )
  for (const k of [-1, 1]) {
    b.ball(0xbb501e, [k * 0.166, 0.132, -0.56], [0.026, 0.022, 0.071], rot(-0.152, k * 0.123), 10)
    b.ball(0xdb4715, [k * 0.265, -0.071, -0.376], [0.03, 0.044, 0.058])
  }
  b.ball(0xe8570d, [0, -0.084, -1.421], [0.058, 0.062, 0.047], rot(0.163), 10)
}
function eyewear(b, style) {
  const dark = style === 3 ? 0x351840 : 0x101632
  const rims = style === 3 ? pink : style === 7 ? 0xffc931 : style === 5 ? white : 0x18152b
  const shade = style === 3 ? 0xfe6db9 : style === 7 ? 0x7dc9ff : 0x40d8e2
  for (const k of [-1, 1]) {
    const angle = rot(-0.051, -k * 0.916, -k * 0.075)
    const at = V(k * 0.316, 0.098, -0.238)
    const lensPoint = (x, y, z) => V(x, y, z).applyQuaternion(angle).add(at).toArray()
    if ([1, 4, 6].includes(style)) {
      b.ball(white, lensPoint(0, 0, -0.011), [0.17, 0.171, 0.108], angle, 18)
      b.ball(ink, lensPoint(-k * 0.049, 0.012, -0.102), [0.089, 0.106, 0.045], angle, 16)
      b.ball(white, lensPoint(-k * 0.075, 0.062, -0.137), [0.029, 0.033, 0.019], angle, 10)
      b.ball(
        charcoal,
        lensPoint(0, 0.15, -0.102),
        [0.159, 0.032, 0.055],
        angle.clone().multiply(rot(0, 0, k * 0.268)),
        10
      )
    } else {
      b.ball(rims, lensPoint(0, 0, -0.006), [0.236, 0.162, 0.076], angle, 20)
      const start = b.p.length / 3
      b.ball(dark, lensPoint(0, -0.005, -0.033), [0.211, 0.137, 0.068], angle, 22)
      // Sunset horizon reflected in graduated mirrored lenses.
      const tint = new T.Color(shade)
      for (let j = start; j < b.p.length / 3; j++) {
        const f = Math.min(1, Math.max(0, (0.088 - b.p[3 * j + 1]) * 8.3))
        b.c[3 * j] += f * f * tint.r
        b.c[3 * j + 1] += f * f * tint.g
        b.c[3 * j + 2] += f * tint.b * 0.81
      }
      // Double reflection.
      for (let i = 0; i < 2; i++) {
        const x = (0.068 - i * 0.063) * k
        b.ball(
          i === 0 ? 0xbff9ff : shade,
          lensPoint(x, 0.026, -0.099),
          [i === 0 ? 0.019 : 0.009, 0.079, 0.007],
          angle.clone().multiply(rot(0, 0, -0.51 * k)),
          10
        )
      }
      b.rod(rims, lensPoint(k * 0.162, 0.077, -0.014), [k * 0.417, 0.127, 0.184], 0.036)
      b.rod(rims, lensPoint(-k * 0.15, 0.071, -0.014), [0, 0.136, -0.424], 0.033)
      b.ball(0xffd458, lensPoint(k * 0.199, 0.049, -0.045), [0.022, 0.022, 0.022])
    }
  }
}
function headwear(b, style) {
  const [shirt, lapel, hat, contrast] = cast[style]
  if (style === 0 || style === 2) {
    // Backwards trucker cap, contrasting underside, snap and stitched crown.
    const brim = rot(-0.112)
    b.ball(0x102750, [0, 0.243, 0.412], [0.384, 0.041, 0.328], brim, 26)
    b.ball(hat, [0, 0.26, 0.411], [0.388, 0.041, 0.332], brim, 26)
    b.ball(hat, [0, 0.307, 0.022], [0.43, 0.26, 0.452], rot(-0.052), 26)
    b.ball(0x076575, [0, 0.257, 0.02], [0.432, 0.079, 0.454], rot(-0.052), 26)
    b.ball(hat, [0, 0.28, 0.022], [0.434, 0.084, 0.455], rot(-0.052), 24)
    b.ball(white, [0, 0.239, -0.403], [0.136, 0.107, 0.042], rot(), 14)
    b.box(0x047e8a, [0, 0.239, -0.441], [0.266, 0.038, 0.023])
    for (let i = -2; i <= 2; i++) b.ball(0x125566, [0.046 * i, 0.238, -0.453], [0.009, 0.009, 0.007], null, 6)
    b.ball(shirt, [0, 0.567, 0.021], [0.047, 0.023, 0.047], null, 12)
    if (b.fine)
      for (let i = 0; i < 6; i++) {
        const a = ((i + 0.5) * TAU) / 6
        const curve = (t) => [
          0.431 * Math.cos(a) * Math.sin(t),
          0.306 + 0.261 * Math.cos(t),
          0.022 + 0.453 * Math.sin(a) * Math.sin(t)
        ]
        for (let j = 0; j < 7; j++) b.rod(0x069896, curve(j * 0.224), curve((j + 1) * 0.224), 0.005, 0.005, 5)
        b.ball(0x057a84, curve(0.784), [0.017, 0.017, 0.017], null, 8)
      }
    // Custom sunset badge facing the chase camera.
    const q = rot(-0.746)
    const get = (x, y, z) =>
      V(x, y, z)
        .applyQuaternion(q)
        .add(V(0, 0.439, 0.415))
        .toArray()
    b.ball(white, get(0, 0, 0), [0.123, 0.112, 0.024], q, 20)
    b.ball(shirt, get(0, 0, 0.014), [0.1, 0.092, 0.02], q, 20)
    b.ball(0xffcf3b, get(0, 0.007, 0.025), [0.06, 0.058, 0.014], q, 16)
    for (const k of [-1, 1]) b.rod(ink, get(0, -0.008, 0.042), get(k * 0.046, 0.024, 0.042), 0.01)
  }
  if (style === 1 || style === 3) {
    b.ball(hat, [0, 0.229, 0], [0.412, 0.104, 0.455], null, 22)
    b.ball(contrast, [0, 0.239, 0], [0.414, 0.024, 0.456], null, 22)
    for (let i = 0; i < 4; i++) {
      const d = style === 3 ? 0.22 : 0.043
      feather(
        b,
        [0, 0.339, -0.132 + i * 0.109],
        [0, 0.478 + d - i * 0.026, 0.009 + i * 0.157],
        0.084,
        0.086,
        style === 3 ? pink : white
      )
    }
    for (const k of [-1, 1]) feather(b, [0, 0.254, 0.409], [k * 0.192, 0.162, 0.648], 0.079, 0.036, hat)
  }
  if (style === 5) {
    b.ball(hat, [0, 0.265, 0.012], [0.617, 0.057, 0.617], null, 28)
    b.rod(hat, [0, 0.257, 0.006], [0, 0.499, 0.006], 0.414, 0.349, 24)
    b.rod(lapel, [0, 0.274, 0.006], [0, 0.34, 0.006], 0.419, 0.402, 24)
  }
  if (style === 6) {
    b.ball(ink, [0, 0.261, 0.043], [0.448, 0.231, 0.551], null, 22)
    for (let i = -2; i <= 2; i++)
      b.ball(
        hat,
        [i * 0.155, 0.343 - 0.027 * i * i, 0.054],
        [0.111, 0.189, 0.559 - i * i * 0.028],
        rot(0.211),
        16
      )
  }
  if (style === 4 || style === 7) {
    b.ball(ink, [0, 0.252, -0.268], [0.467, 0.046, 0.411], rot(-0.013), 23)
    b.rod(ink, [0, 0.236, 0], [0, 0.424, 0], 0.411, 0.446, 26)
    b.rod(contrast, [0, 0.278, 0], [0, 0.304, 0], 0.427, 0.431, 26)
    b.ball(hat, [0, 0.427, 0], [0.492, 0.138, 0.485], rot(0.142), 22)
    b.ball(contrast, [0, 0.422, -0.477], [0.1, 0.108, 0.025], null, 14)
    b.ball(lapel, [0, 0.434, -0.5], [0.067, 0.068, 0.015], null, 12)
    b.box(contrast, [0, 0.357, 0.46], [0.195, 0.034, 0.021])
  }
}
function head(b, style) {
  b.joint('head', 'chest')
  b.ball(white, [0, 0.016, 0], [0.433, 0.429, 0.467], null, 28)
  b.ball(white, [0, -0.104, -0.095], [0.412, 0.346, 0.432], null, 22)
  for (const k of [-1, 1]) {
    b.ball(white, [k * 0.206, -0.092, -0.157], [0.206, 0.212, 0.307], rot(0.246), 17)
    feather(b, [k * 0.208, -0.03, 0.166], [k * 0.314, -0.202, 0.45], 0.104, 0.086, shadow)
    feather(b, [k * 0.18, 0.069, 0.239], [k * 0.207, -0.078, 0.559], 0.147, 0.123, white)
  }
  feather(b, [0, 0.016, 0.301], [0, -0.137, 0.603], 0.163, 0.101, white)
  if (style === 0 || style === 3) b.ring(amber, [0.375, -0.136, 0.173], 0.063, 0.017, rot(0, 0.963), 16)
  bill(b)
  eyewear(b, style)
  headwear(b, style)
}
function wing(b, style, k) {
  const [shirt, lapel, hat, contrast, print] = cast[style]
  b.joint('wing' + k)
  const center = [0.043 * k, 0.003, -0.073],
    size = [0.154, 0.182, 0.229]
  b.ball(white, [k * 0.077, 0, -0.311], [0.141, 0.16, 0.292], rot(0, k * 0.094), 18)
  for (let i = -1; i <= 1; i++) {
    const offset = 0.069 * i
    feather(
      b,
      [k * (0.093 + offset), 0.011, -0.293],
      [k * (0.042 + offset), -0.025, -0.779 + 0.043 * i * i],
      0.081,
      0.086,
      i === 0 ? charcoal : ink
    )
    feather(
      b,
      [k * (0.083 + offset), 0.066, -0.181],
      [k * (0.085 + offset), 0.038, -0.558 + 0.038 * i * i],
      0.077,
      0.088,
      i === 0 ? white : shadow
    )
  }
  b.ball(charcoal, [k * 0.034, 0, -0.727], [0.108, 0.066, 0.081], null, 12)
  b.ball(shirt, center, size, null, 18)
  b.ball(lapel, [k * 0.078, 0, -0.199], [0.151, 0.188, 0.089], null, 16)
  b.ball(shirt, [k * 0.074, 0.004, -0.166], [0.154, 0.192, 0.083], null, 16)
  if (style === 7) {
    b.ball(contrast, [k * 0.186, 0.006, -0.072], [0.022, 0.091, 0.081], null, 10)
    b.ball(0x254081, [k * 0.197, 0.006, -0.069], [0.019, 0.061, 0.055], null, 10)
  } else {
    bloom(b, center, size, k * 1.285, 0.153, 0.066, print, null, 1.29)
    bloom(b, center, size, k * 0.536, 0.74, 0.051, contrast, null, -0.43)
  }
}
function leg(b, k) {
  b.joint('thigh' + k)
  b.rod(orange, [0, 0.24, 0], [0, 1, 0], 0.074, 0.052)
  b.ball(white, [0, 0.274, 0], [0.142, 0.511, 0.142], null, 15)
  b.ball(amber, [0, 0.971, 0], [0.071, 0.129, 0.071], null, 10)
  b.joint('shin' + k)
  b.rod(amber, [0, 0, 0], [0, 1, 0], 0.052, 0.043)
  b.rod(orange, [0, 0.714, 0], [0, 0.907, 0], 0.048, 0.053)
  b.joint('foot' + k)
  b.loft(
    0xff9014,
    [
      [0.104, -0.015, 0.012, 0.006],
      [0.08, -0.009, 0.064, 0.036],
      [0, 0, 0.086, 0.064],
      [-0.132, -0.02, 0.133, 0.046],
      [-0.217, -0.028, 0.15, 0.028],
      [-0.25, -0.028, 0.086, 0.022],
      [-0.266, -0.023, 0.001, 0.001]
    ],
    undefined,
    undefined,
    12
  )
  for (let i = -1; i <= 1; i++) {
    b.rod(amber, [i * 0.046, -0.007, 0.015], [i * 0.132, -0.011, -0.253 + i * i * 0.028], 0.027, 0.034)
    b.ball(amber, [i * 0.134, -0.01, -0.263 + i * i * 0.029], [0.044, 0.037, 0.058], rot(0, -0.351 * i), 10)
  }
}
function pelican(style, fine) {
  const b = new Sculpt(fine)
  torso(b, style)
  head(b, style)
  for (const k of [-1, 1]) {
    wing(b, style, k)
    leg(b, k)
  }
  return b.finish()
}

function distantBike(b, id) {
  const [body, dark, accent] = paints[id]
  for (const end of ['front', 'back']) {
    b.resume(end)
    b.ring(ink, [0, 0, 0], 0.349, 0.061, rot(0, PI / 2), 22, 6)
    b.ring(id === 0 ? white : body, [0, 0, 0], 0.303, 0.024, rot(0, PI / 2), 22, 6)
    for (let i = 0; i < 4; i++) {
      const p = [0, 0.31 * Math.cos((i * PI) / 4), 0.31 * Math.sin((i * PI) / 4)]
      const mag = id === 2 || id === 3
      b.rod(
        mag ? charcoal : steel,
        p,
        p.map((t) => -t),
        mag ? 0.032 : 0.01
      )
    }
  }
  b.resume('frame')
  const hub = [0, 0.405, 0.77],
    seat = [0, 1, 0.19],
    gear = [0, 0.42, 0],
    bar = [0, 1.066, -0.611]
  b.rod(body, hub, seat, 0.044)
  b.rod(body, hub, gear, 0.043)
  b.rod(body, gear, seat, 0.054)
  b.rod(body, gear, [0, 0.827, -0.662], 0.058)
  b.rod(body, seat, bar, 0.046)
  b.rod(dark, [0, 0.791, -0.662], bar, 0.068)
  b.box(ink, [0, 1.071, 0.222], [0.264, 0.109, 0.276])
  if (id === 0) {
    b.box(0xffbc71, [0, 0.885, 0.78], [0.213, 0.046, 0.563])
    for (const k of [-1, 1]) b.rod(steel, [0.119 * k, 0.405, 0.77], [0.119 * k, 0.885, 0.797], 0.016)
  }
  if (id === 4) {
    b.box(dark, [0, 0.971, 0.792], [0.456, 0.236, 0.46])
    b.resume('lights')
    for (const k of [-1, 1]) b.box(k === 1 ? 0x25c6ff : 0xff143c, [k * 0.12, 0, 0], [0.235, 0.131, 0.159])
  }
  b.resume('fork')
  b.rod(body, [0, 0, 0], [0, 0.95, 0.155], 0.043)
  b.rod(steel, [-0.543, 1, 0.125], [0.543, 1, 0.125], 0.033)
  b.resume('crank')
  b.rod(accent, [0, -0.206, 0], [0, 0.206, 0], 0.037)
}
function distantBird(b, style) {
  const [shirt, lapel, hat, contrast] = cast[style]
  b.resume('chest')
  b.ball(white, [0, -0.179, 0.132], [0.437, 0.388, 0.56], null, 14)
  b.ball(shirt, [0, 0.018, -0.003], [0.511, 0.544, 0.571], null, 17)
  if (style === 4 || style === 6) {
    for (const side of [-1, 1]) b.ball(white, [0, 0.02 + side * 0.147, 0], [0.514, 0.116, 0.571], null, 17)
  } else if (style !== 7) {
    for (let i = 0; i < 8; i++) {
      const a = (TAU * i) / 8 + 0.064
      const center = [0.49 * Math.sin(a), 0.074 * (i % 2) + 0.047, 0.541 * Math.cos(a)]
      b.ball(contrast, center, [0.082, 0.08, 0.057], rot(0, a), 8)
    }
  }
  b.ball(lapel, [0, 0.418, -0.104], [0.385, 0.133, 0.427], null, 11)
  b.ball(white, [0, 0.497, -0.161], [0.273, 0.467, 0.316], null, 12)
  b.resume('tail')
  b.ball(white, [0, 0.016, 0.266], [0.281, 0.114, 0.298], rot(-0.146), 11)
  b.resume('head')
  b.ball(white, [0, 0, 0], [0.427, 0.437, 0.461], null, 15)
  b.loft(
    amber,
    [
      [-0.223, 0.001, 0.252, 0.12],
      [-0.483, 0.054, 0.309, 0.12],
      [-1.13, 0, 0.18, 0.073],
      [-1.441, -0.087, 0.021, 0.032]
    ],
    undefined,
    undefined,
    11
  )
  for (const k of [-1, 1])
    b.ball(ink, [k * 0.327, 0.093, -0.266], [0.194, 0.139, 0.098], rot(0, -k * 0.823), 10)
  const band = style === 1 || style === 3
  b.ball(hat, [0, band ? 0.24 : 0.333, 0.022], [0.443, band ? 0.104 : 0.219, 0.462], null, 14)
  if (style === 4 || style === 7) b.ball(ink, [0, 0.261, -0.219], [0.461, 0.074, 0.464], null, 12)
  if (style === 2) b.ball(hat, [0, 0.266, 0.431], [0.367, 0.041, 0.317], null, 11)
  if (style === 5) b.ball(hat, [0, 0.268, 0.013], [0.63, 0.063, 0.624], null, 13)
  if (style === 3) b.ball(hat, [0, 0.467, 0.034], [0.093, 0.239, 0.239], null, 11)
  if (band) b.box(contrast, [0, 0.222, 0.431], [0.183, 0.054, 0.069])
  b.resume('jaw')
  b.loft(
    0xff8115,
    [
      [-0.19, -0.123, 0.192, 0.099],
      [-0.557, -0.194, 0.274, 0.223],
      [-0.786, -0.19, 0.249, 0.202],
      [-1.433, -0.113, 0.01, 0.01]
    ],
    undefined,
    undefined,
    11
  )
  for (const k of [-1, 1]) {
    b.resume('wing' + k)
    b.ball(shirt, [0.043 * k, 0.003, -0.073], [0.166, 0.191, 0.23], null, 11)
    b.ball(white, [0.103 * k, 0, -0.322], [0.152, 0.139, 0.206], null, 10)
    b.ball(ink, [0.064 * k, 0, -0.585], [0.121, 0.109, 0.211], null, 10)
    b.resume('thigh' + k)
    b.rod(white, [0, 0, 0], [0, 1, 0], 0.138, 0.076)
    b.resume('shin' + k)
    b.rod(amber, [0, 0, 0], [0, 1, 0], 0.068, 0.056)
    b.resume('foot' + k)
    b.ball(amber, [0, -0.014, -0.106], [0.133, 0.061, 0.186], null, 11)
  }
}

const FWD = V(0, 0, -1),
  SIDE = [-1, 1]
const axis = V(),
  hand = V(),
  hip = V(),
  knee = V(),
  scratch = V()
function link(bone, from, to) {
  bone.position.copy(from)
  axis.subVectors(to, from)
  bone.scale.y = axis.length()
  bone.quaternion.setFromUnitVectors(UP, axis.normalize())
}
// Facing -Z. steer, lean and look are rider-relative (positive right).
// kick/grab are signed animation progress. The game owns the world transform.
export function makeRider(style = 0, bikeId = 0) {
  const fine = style === 0
  const root = new T.Group(),
    bird = new T.Group(),
    bike = new T.Group()
  root.add(bird, bike)
  const { mesh, joints: B } = rig(
    'p' + style,
    () => pelican(style, fine),
    fine ? null : (b) => distantBird(b, style)
  )
  bird.add(mesh)
  const sid = style * 0.7394
  let G,
    active = -1,
    roll = sid,
    crank = sid * 1.52,
    rev = 0,
    pump = 0,
    dive = 0
  function setBike(id) {
    if (active === id) return
    active = id
    if (bike.children[0]) {
      bike.children[0].skeleton.dispose()
      bike.clear()
    }
    const hardware = rig('b' + id + fine, () => bicycle(id, fine), fine ? null : (b) => distantBike(b, id))
    bike.add(hardware.mesh)
    G = hardware.joints
    G.back.position.set(0, 0.405, 0.77)
    G.fork.position.set(0, 0.405, -0.77)
    G.crank.position.set(0, 0.42, 0)
    for (const k of [-1, 1]) G['pedal' + k].position.set(k * 0.237, k * 0.206, 0)
    if (G.lights) G.lights.position.set(0, 1.116, 0.79)
  }
  function update(
    dt,
    {
      time = 0,
      speed = 0,
      steer = 0,
      lean = 0,
      kick = 0,
      grab = 0,
      look = 0,
      boost = false,
      brake = false,
      squawk = 0,
      jump = 0
    } = {}
  ) {
    const t = time + sid,
      v = Math.abs(speed),
      moving = Math.min(v * 0.265, 1)
    const airborne = !bike.visible
    const action = Math.max(0, Math.sin(Math.min(Math.abs(kick), 1) * PI))
    const snap = action ** 0.63,
      kSide = Math.sign(kick)
    const reach = Math.max(0, Math.sin(Math.min(Math.abs(grab), 1) * PI))
    const snatch = Math.sign(grab) * reach
    const pedalSpeed = !brake || speed < 0 ? -Math.sign(speed) * Math.min(14.9, v * 1.294) : 0
    rev += (pedalSpeed - rev) * (1 - Math.exp(-dt * 16))
    crank = (crank + rev * dt) % TAU
    roll = (roll - (speed / 0.405) * dt) % TAU
    pump += (Number(boost) - pump) * (1 - Math.exp(-dt * 9))
    dive += (Number(brake && speed > 1) - dive) * (1 - Math.exp(-dt * 8))
    const wave = Math.sin(crank) * moving
    bird.rotation.z = bike.rotation.z = -lean * 0.31 + kSide * snap * 0.078 + 0.012 * wave
    G.fork.rotation.y = -steer * (0.47 - 0.204 * moving)
    G.front.rotation.x = G.back.rotation.x = roll
    G.crank.rotation.x = crank
    if (G.lights) G.lights.rotation.y = t * 17.2
    for (const k of SIDE) G['pedal' + k].rotation.x = -crank
    if (!bird.visible) return
    const bob = 0.021 * wave * wave + 0.017 * Math.sin(t * 3.18)
    B.chest.position.set(
      -0.04 * wave - 0.095 * kSide * snap + 0.204 * snatch,
      1.614 + bob + 0.045 * pump + 0.115 * snap + 0.171 * reach,
      0.099 - 0.073 * pump
    )
    B.chest.rotation.set(
      -0.075 * moving - 0.306 * pump - 0.162 * dive + 0.135 * snap - 0.147 * reach,
      -0.054 * wave + 0.204 * kSide * snap - 0.303 * snatch,
      -0.082 * lean + 0.05 * wave + 0.108 * kSide * snap - 0.234 * snatch,
      'ZXY'
    )
    B.head.position.set(0, 0.846 + 0.024 * Math.sin(4.1 * t + 0.29) + 0.015 * wave, -0.342 - 0.041 * wave)
    B.head.rotation.set(
      0.043 * Math.sin(t * 2.624) + 0.045 * moving + 0.246 * pump + 0.133 * dive - 0.14 * snap,
      -look * (1 - reach) * (1 - snap) -
        0.747 * snatch -
        0.172 * steer -
        1.249 * kSide * snap +
        0.032 * Math.sin(t * 3.21),
      0.061 * Math.sin(t * 2.77) - 0.042 * wave + 0.09 * lean,
      'YXZ'
    )
    B.tail.position.set(0, -0.16, 0.382)
    B.tail.rotation.set(
      0.084 * Math.sin(t * 5.37) + 0.119 * wave - 0.167 * snap + 0.18 * pump,
      -0.159 * wave + 0.131 * Math.sin(t * 4.23) + 0.319 * lean,
      0
    )
    const gape = Math.min(
      1,
      Math.max(
        airborne ? 0.827 + 0.173 * Math.sin(t * 24.1) : 0,
        snap,
        reach * 0.684,
        squawk,
        0.034 + 0.034 * Math.sin(t * 3.685)
      )
    )
    B.jaw.rotation.x = -gape * 0.37
    B.jaw.position.set(0, 0.116 * gape, 0)
    for (const k of SIDE) {
      const wing = B['wing' + k]
      wing.position.set(0.408 * k, 0.234, -0.135)
      wing.position.applyQuaternion(B.chest.quaternion).add(B.chest.position)
      hand
        .set(k * 0.479, 1.056, 0.117)
        .applyQuaternion(G.fork.quaternion)
        .add(G.fork.position)
      if (airborne) hand.set(k * 1.24, 1.97 + 0.55 * Math.sin(time * 24 + k), -0.325)
      else if (jump > 0.04) hand.lerp(scratch.set(k * 1.39, 2.09 + 0.37 * Math.cos(t * 16), -0.16), jump)
      else if (snatch * k > 0) hand.lerp(scratch.set(k * 1.782, 1.708, -0.338), reach)
      else if (k !== kSide) hand.lerp(scratch.set(1.111 * k, 2.046, -0.301), snap)
      const span = hand.sub(wing.position)
      wing.scale.z = span.length() / 0.741
      wing.quaternion.setFromUnitVectors(FWD, span.normalize())
      const kickOut = k === kSide ? snap : 0
      hip
        .set(k * 0.29, -0.281, -0.134)
        .applyQuaternion(B.chest.quaternion)
        .add(B.chest.position)
      const foot = B['foot' + k]
      foot.position.set(0.246 * k, 0.495 + 0.206 * k * Math.cos(crank), 0.206 * k * Math.sin(crank) + 0.048)
      if (airborne)
        foot.position.set(
          k * (0.776 + Math.sin(t * 14.1) * 0.34),
          1.13 + 0.44 * k * Math.sin(t * 20),
          0.483 * k
        )
      else if (reach > 0) foot.position.lerp(scratch.set(k * 0.436 + 0.219 * snatch, 0.846, 0.149), reach)
      else foot.position.lerp(scratch.set(k * 1.907, 1.302, -0.48), kickOut)
      const range = foot.position.distanceTo(hip)
      knee.lerpVectors(hip, foot.position, 0.485)
      const flex = Math.sqrt(Math.max(0.0075, 0.583 ** 2 - range ** 2 * 0.25))
      knee.z -= flex
      knee.x += k * (0.083 + 0.058 * flex)
      knee.y += flex * 0.212 + 0.271 * kickOut
      link(B['thigh' + k], hip, knee)
      link(B['shin' + k], knee, foot.position)
      foot.rotation.set(
        0.12 * Math.cos(crank) * moving - 0.105,
        -k * (0.093 + 0.266 * kickOut),
        k * kickOut * 1.307,
        'ZYX'
      )
    }
  }
  setBike(bikeId)
  update(0)
  function dispose() {
    root.removeFromParent()
    mesh.skeleton.dispose()
    bike.children[0]?.skeleton.dispose()
  }
  return { root, bird, bike, update, setBike, dispose }
}
