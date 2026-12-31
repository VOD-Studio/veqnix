import * as T from 'three'
const V = T.Vector3,
  TAU = Math.PI * 2,
  sin = Math.sin,
  cos = Math.cos
let seed = 917
function r() {
  seed = (Math.imul(1664525, seed) + 1013904223) >>> 0
  return seed / 4294967296
}
const pick = (a) => a[Math.floor(r() * a.length)],
  white = 0xfff5dd,
  ink = 0x24304c
const geo = {},
  colors = {}
const color = (k) => colors[k] || (colors[k] = new T.Color(k))
const cube = new T.BoxGeometry(),
  ball = new T.IcosahedronGeometry(1, 0),
  round = new T.SphereGeometry(1, 10, 6),
  quad = new T.PlaneGeometry()
const mat = new T.MeshLambertMaterial({ vertexColors: true })
const flat = new T.MeshBasicMaterial({ vertexColors: true })
const foliage = new T.MeshLambertMaterial({ vertexColors: true, side: T.DoubleSide })
const uv = new V(0, 1, 0)
const m4 = new T.Matrix4(),
  q = new T.Quaternion(),
  e = new T.Euler(),
  v = new V(),
  s = new V(),
  normal = new T.Matrix3()
class Batch {
  constructor() {
    this.p = []
    this.n = []
    this.c = []
    this.i = []
  }
  push(g, x, y, z, w, h, d, k, orient, ao = 0) {
    const col = color(k),
      a = g.attributes,
      idx = g.index?.array,
      b = this.p.length / 3
    m4.compose(
      v.set(x, y, z),
      orient?.isQuaternion ? orient : q.setFromEuler(e.set(0, orient || 0, 0)),
      s.set(w, h, d)
    )
    normal.getNormalMatrix(m4)
    for (let i = 0; i < a.position.count; i++) {
      v.fromBufferAttribute(a.position, i).applyMatrix4(m4)
      this.p.push(v.x, v.y, v.z)
      let f = 1 - ao * Math.max(0, Math.min(1, 0.5 - (v.y - y) / h))
      v.fromBufferAttribute(a.normal, i).applyNormalMatrix(normal)
      this.n.push(v.x, v.y, v.z)
      this.c.push(col.r * f, col.g * f, col.b * f)
    }
    if (idx) for (let i = 0; i < idx.length; i++) this.i.push(b + idx[i])
    else for (let i = 0; i < a.position.count; i++) this.i.push(b + i)
  }
  box(...a) {
    this.push(cube, ...a)
  }
  panel(...a) {
    this.push(quad, ...a)
  }
  rod(x, y, z, X, Y, Z, a, b, k, n = 7) {
    const g = (geo[n + '-' + Math.round((b / a) * 100)] ??= new T.CylinderGeometry(b / a, 1, 1, n, 1, false))
    const vec = new V(X - x, Y - y, Z - z),
      len = vec.length()
    this.push(
      g,
      (x + X) * 0.5,
      (y + Y) * 0.5,
      (z + Z) * 0.5,
      a,
      len,
      a,
      k,
      q.setFromUnitVectors(uv, vec.normalize())
    )
  }
  finish(parent, material = mat, cast = true, receive = true) {
    if (!this.i.length) return
    const g = new T.BufferGeometry()
    g.setAttribute('position', new T.Float32BufferAttribute(this.p, 3))
    g.setAttribute('normal', new T.Float32BufferAttribute(this.n, 3))
    g.setAttribute('color', new T.Float32BufferAttribute(this.c, 3))
    g.setIndex(this.i)
    g.computeBoundingSphere()
    const mesh = new T.Mesh(g, material)
    mesh.castShadow = cast
    mesh.receiveShadow = receive
    mesh.matrixAutoUpdate = false
    parent.add(mesh)
    return mesh
  }
}
function asphaltTexture() {
  const c = document.createElement('canvas')
  c.width = c.height = 1024
  const ctx = c.getContext('2d'),
    im = ctx.createImageData(1024, 1024)
  for (let i = 0; i < im.data.length; i += 4) {
    let f = (r() + r() + r() - 1.5) * 21 + (r() < 0.015 ? 34 : 0)
    im.data[i] = 128 + f
    im.data[i + 1] = 133 + f
    im.data[i + 2] = 151 + f
    im.data[i + 3] = 255
  }
  ctx.putImageData(im, 0, 0)
  for (let i = 0; i < 1200; i++) {
    ctx.fillStyle = r() < 0.5 ? 'rgba(51,40,60,.043)' : 'rgba(250,221,184,.042)'
    let w = r() * 35,
      x = r() * 1024,
      y = r() * 1024
    ctx.beginPath()
    ctx.ellipse(x, y, w, 0.55 * w, r() * 6, 0, TAU)
    ctx.fill()
  }
  for (let i = 0; i < 9; i++) {
    let x = 128 + r() * 768,
      y = 128 + r() * 768
    ctx.beginPath()
    ctx.moveTo(x, y)
    for (let j = 0; j < 12; j++) ctx.lineTo((x += r() * 10 - 3), (y += r() * 12 - 3))
    ctx.strokeStyle = '#39324137'
    ctx.lineWidth = 0.8
    ctx.stroke()
  }
  let tex = new T.CanvasTexture(c)
  tex.colorSpace = T.SRGBColorSpace
  tex.anisotropy = 8
  tex.wrapS = tex.wrapT = T.RepeatWrapping
  tex.repeat.set(22, 50)
  return tex
}
function leavesGeometry() {
  let p = [],
    ix = []
  for (let i = 0; i <= 40; i++) {
    let u = i / 40,
      w = Math.pow(sin(Math.PI * u), 0.62) * 0.57
    let notch = i % 2 && i > 4 && i < 39 ? 0.2 + r() * 0.55 : 1
    let j = p.length / 3
    p.push(3.9 * u, 2.65 * u - 4.2 * u * u, 0)
    for (let l of [-1, 1])
      p.push(3.9 * u + w * notch * 0.62, 2.65 * u - 4.2 * u * u - w * notch * 0.56, l * w * notch)
    if (i) ix.push(j - 3, j, j - 2, j, j + 1, j - 2, j - 3, j - 1, j, j, j - 1, j + 2)
  }
  const g = new T.BufferGeometry()
  g.setAttribute('position', new T.Float32BufferAttribute(p, 3))
  g.setIndex(ix)
  g.computeVertexNormals()
  return g
}
const frond = leavesGeometry()
const signs = [
  '海鸥俱乐部',
  '白鸽旅店',
  '海盐之吻',
  '卷饼小馆',
  '沙滩懒人',
  '退潮酒吧',
  '阳光旅舍',
  '八八旅馆',
  '归巢客栈',
  '鲜鱼小酌',
  '浪花',
  '山顶咖啡',
  '大嘴餐厅',
  '浪潮',
  '轮滑舞厅',
  '海滨浴场',
  '椰子疯了',
  '太阳煎蛋',
  '青柠',
  '绿洲'
]
function makeSigns() {
  const c = document.createElement('canvas')
  c.width = 2048
  c.height = 2048
  let ctx = c.getContext('2d')
  ctx.textAlign = 'center'
  ctx.textBaseline = 'middle'
  for (let i = 0; i < signs.length; i++) {
    let x = (i % 2) * 1024,
      y = (i >> 1) * 200
    ctx.font = '151px Fun,Hei,sans-serif'
    ctx.lineWidth = 22
    ctx.lineJoin = 'round'
    ctx.strokeStyle = '#183255'
    ctx.strokeText(signs[i], x + 510, y + 105, 945)
    ctx.fillStyle = i % 3 === 1 ? '#fff28c' : i % 3 === 2 ? '#ff87b6' : '#fffdfa'
    ctx.fillText(signs[i], x + 510, y + 100, 945)
  }
  let tex = new T.CanvasTexture(c)
  tex.colorSpace = T.SRGBColorSpace
  tex.anisotropy = 8
  return new T.MeshBasicMaterial({ map: tex, transparent: true, alphaTest: 0.2, side: T.DoubleSide })
}
function lettering(group, id, x, y, z, w, rot = -Math.PI / 2) {
  const g = new T.PlaneGeometry(w, w * 0.202)
  const a = g.attributes.uv
  for (let i = 0; i < 4; i++)
    a.setXY(i, ((id % 2) + a.getX(i)) * 0.5, 1 - (((id >> 1) + 1 - a.getY(i)) * 200) / 2048)
  const m = new T.Mesh(g, signMat)
  m.rotation.y = rot
  m.position.set(x, y, z)
  group.add(m)
}
let signMat
function sky(scene, ink) {
  const mesh = new T.Mesh(
    new T.SphereGeometry(620, 32, 24),
    new T.ShaderMaterial({
      side: T.BackSide,
      depthWrite: false,
      uniforms: { t: { value: 0 }, ink },
      vertexShader: `varying vec3 dir; void main(){dir=position; gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.);}`,
      fragmentShader: `varying vec3 dir; uniform float t, ink;
 float hash(vec2 p){vec3 p3=fract(vec3(p.xyx)*.1031); p3+=dot(p3,p3.yzx+19.19);return fract((p3.x+p3.y)*p3.z);}
 float noise(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+1.),f.x),f.y);}
 void main(){vec3 d=normalize(dir);float h=max(d.y,0.);
 vec3 base=mix(vec3(1.,.885,.715),vec3(.35,.855,1.),smoothstep(-.055,.18,h));
 base=mix(base,vec3(.055,.49,.932),smoothstep(.12,.6,h));
 float sun=max(dot(d,normalize(vec3(-.85,.40,-.64))),0.);
 base+=vec3(1.,.63,.24)*(.37*pow(sun,7.)+.34*pow(sun,80.)+.54*smoothstep(.9968,.9975,sun));
 if(h>.03){
 vec2 p=d.xz*2.4/(h+.08)+t*.012;
 float f=.56*noise(p)+.27*noise(p*2.1)+.12*noise(p*4.2)+.05*noise(p*8.4);
 float alpha=smoothstep(.58,.658,f)*smoothstep(.03,.135,h)*(1.-smoothstep(.35,.62,h));
 base=mix(base,mix(vec3(.94,.95,1.),vec3(1.,.993,.927),smoothstep(.59,.709,f)),alpha*.94);
 }
 if(abs(ink)>.5){
   // Spherical coordinates keep the ridge continuous when the camera turns.
   bool night=ink<0.;
   vec3 paper=night?vec3(.418,.514,.51):vec3(.929,.939,.894);
   vec3 wash=night?vec3(.085,.163,.176):vec3(.755,.833,.81);
   vec3 ridge=night?vec3(.12,.239,.24):vec3(.263,.388,.367);
   base=mix(paper,wash,smoothstep(.012,.55,h));
   float clouds=noise(d.xz*4.3+vec2(t*.006,h*13.))*noise(d.xz*9.+h*23.);
   base=mix(base,paper,clouds*.62);
   vec3 sunDir=normalize(vec3(-.68,.208,-.75));
   float disc=smoothstep(.9967,.9973,dot(d,sunDir));
   base=mix(base,night?vec3(.986,.931,.793):vec3(.775,.325,.205),disc*(.9-clouds*.65));
   vec2 uv=d.xz;
   float grain=noise(uv*129.+d.y*38.);
   float profile=noise(uv*4.7)*.12+noise(uv*12.4)*.046+noise(uv*45.)*.011+grain*.004;
   base=mix(base,ridge,.31*(1.-smoothstep(profile,profile+.009,h))*smoothstep(.008,.095,h));
   float nearHill=noise(uv*6.3+.24)*.081+noise(uv*21.3)*.028+grain*.006;
   base=mix(base,ridge,.46*(1.-smoothstep(nearHill,nearHill+.006,h))*smoothstep(.002,.053,h));
 }
 gl_FragColor=vec4(base,1.);}`
    })
  )
  mesh.renderOrder = -20
  scene.add(mesh)
  return mesh
}
export function createWorld(scene, box, ink = { value: 0 }) {
  signMat = makeSigns()
  const dome = sky(scene, ink)
  const lod = []
  function near(x, z, dist = 105) {
    const g = new T.Group()
    scene.add(g)
    lod.push({ x, z, g, dist })
    return g
  }
  const road = new T.Mesh(new T.PlaneGeometry(352, 800), new T.MeshLambertMaterial({ map: asphaltTexture() }))
  road.rotation.x = -Math.PI / 2
  road.position.set(163.1, -0.012, 0)
  road.receiveShadow = true
  scene.add(road)
  let b = new Batch(),
    mark = new Batch()
  const line = (x, z, w, d, k, y = 0.004) =>
    mark.push(quad, x, y, z, w, d, 1, k, q.setFromEuler(e.set(-Math.PI / 2, 0, 0)))
  // Brick boardwalk and painted coast curbs.
  b.box(-10.5, -0.13, -10, 5, 0.48, 740, 0xe8cdb1)
  for (let z = -337; z < 321; z += 2) {
    b.box(-10.5, 0.112, z, 5, 0.008, 0.022, 0xaf928d)
    b.box(-8, 0.051, z, 0.25, 0.21, 2, z % 10 < -5 ? 0xfffaf1 : 0xf66760)
  }
  for (let i = 0; i < 5; i++) {
    let x = i * 60
    for (let k = -1; k <= 9; k++) {
      let z = -250 + k * 60,
        wide = i ? 6 : 8
      for (let side of [-1, 1]) {
        line(x + 0.15 * side, z, 0.155, 46, 0xffc04c)
        if (!i) for (let j = -20; j <= 20; j += 8) line(x + side * 3.93, z + j, 0.14, 3.9, 0xfff7da)
        line(x + side * (wide - 0.66), z, 0.115, 46, white)
        if (!i && side < 0) line(-7.34, z + 30, 0.115, 14, white)
        if (!i) for (let j = 0; j < 12; j++) line(-6.63 + j * 1.21, z + side * 22, 0.57, 2.7, 0xfff8e9, 0.008)
      }
      if (i < 4) {
        for (let h of [-1, 1]) line(x + 30, z + 30 + h * 0.14, 44, 0.13, 0xffcf62, 0.01)
        for (let h of [-1, 1]) line(x + 30, z + 30 + h * 5.2, 44, 0.13, white)
        for (let j = -4; j <= 4; j++) line(x + 9.7, z + 30 + j * 1.12, 2.3, 0.53, white)
      }
    }
  }
  mark.finish(scene, mat, false, true)
  b.finish(scene)
  const facade = [0xffb395, 0xffe1a0, 0x89ded7, 0x97d2f1, 0xffafbc, 0xedc8ed, 0xfff2d9],
    accent = [0xef4669, 0x16b6b1, 0xff852e, 0xf56c91, 0x24b5cf, 0xffc32f],
    glazing = [0x2c728b, 0x28557b, 0x2793a4, 0x4882a1]
  // Each urban block has its own draw distance for window trim and street furniture.
  for (let i = 0; i < 4; i++)
    for (let j = 0; j < 9; j++) {
      let x = 60 * i,
        z = -250 + j * 60,
        L = x + (i ? 6 : 8),
        R = x + 54,
        cx = (L + R) / 2,
        group = near(cx, z, 121)
      let lot = new Batch(),
        det = new Batch(),
        plants = new Batch(),
        frames = new Batch()
      lot.box(cx, -0.15, z, R - L, 0.56, 48, 0xedd8c5)
      det.box(L, 0.11, z, 0.27, 0.12, 48, white)
      det.box(cx, 0.11, z - 24, R - L, 0.12, 0.25, white)
      det.box(cx, 0.11, z + 24, R - L, 0.12, 0.25, white)
      for (let l = -22; l <= 22; l += 2) det.box(L + 2.5, 0.133, z + l, 5, 0.006, 0.023, 0xb7a7a2)
      const park = (i + j * 2) % 7 == 3 || (i === 1 && j === 4)
      for (let side of [0, 1]) {
        let start = side ? R - 20.7 : L + 4.7
        for (let row of [-1, 1]) {
          let Z = z + row * 10,
            X = start + 8,
            w = 16,
            d = 18.7,
            h = i > 0 ? 3 + Math.floor(r() * 8) * 3 : 6 + Math.floor(r() * 4) * 3
          if (park && !side) {
            lot.box(X, 0.19, Z, w, 0.16, d, 0x85c76a)
            for (let l = 0; l < 6; l++) {
              let tx = X - 7 + r() * 14,
                tz = Z - 8 + r() * 16
              det.rod(tx, 0, tz, tx, 3, tz, 0.3, 0.22, 0x885249)
              lot.push(ball, tx, 3.45, tz, 2.6, 3, 2.6, pick([0x5fa846, 0x208963, 0x95d151]), 0, 0.45)
            }
            continue
          }
          if (i === 0 && j === 4) h = row > 0 ? 9 : 12
          let base = pick(facade),
            ax = pick(accent),
            windows = pick(glazing),
            a = X - w / 2,
            f = Z + row * d * 0.5
          if (i === 0 && j === 4 && !side) {
            base = row > 0 ? 0xffb9ac : 0x95e4dd
            ax = row > 0 ? 0xe93e69 : 0xfc8764
          }
          box(X, Z, w, d, h)
          lot.box(X, h / 2, Z, w, h, d, base, 0, 0.23)
          lot.box(X, h, Z, w + 0.54, 0.44, d + 0.54, white)
          lot.box(X, h + 0.34, Z, w + 0.26, 0.27, d + 0.26, ax)
          lot.box(X + 1, h + 1.15, Z, 6, 1.9, 8, base)
          if (i > 0 || r() > 0.4) {
            lot.box(X + 1, h + 2.26, Z, 6.35, 0.32, 8.35, white)
            lot.rod(X, h + 1, Z, X, h + 5, Z, 0.08, 0.04, ink)
          }
          for (let aY = 1.65; aY < h - 0.7; aY += 3) {
            let tall = aY < 2 ? 2.72 : 1.63
            lot.box(X, aY, Z, w + 0.09, tall, d + 0.08, windows, 0, 0.56)
            if (aY > 3) lot.box(X, aY - 1, Z, w + 0.46, 0.2, d + 0.46, white)
            for (let u = -3; u <= 3; u++) {
              det.box(X + u * 2.42, aY, f, 0.19, tall, 0.28, white)
              det.box(a + (side ? w : 0), aY, Z + u * 2.78, 0.26, tall, 0.22, white)
            }
            if (aY > 2 && h <= 15 && row > 0) {
              det.box(a - (side ? -w - 0.7 : 0.7), aY - 0.88, Z, 1.4, 0.19, 16, ax)
              det.box(a - (side ? -w - 1.3 : 1.3), aY - 0.13, Z, 0.14, 0.12, 16, white)
              for (let u = -4; u <= 4; u++)
                det.box(a - (side ? -w - 1.3 : 1.3), aY - 0.5, Z + u * 2, 0.08, 0.8, 0.08, white)
            }
          }
          for (let o of [-1, 1])
            for (let u of [-1, 1]) lot.box(X + o * 7.67, h / 2, Z + u * 9.04, 0.86, h, 0.87, white)
          lot.box(X, 3.42, Z, w + 1.86, 0.43, d + 1.82, ax)
          lot.box(X, 3.11, Z, w + 1.94, 0.22, d + 1.94, white)
          if (!side) {
            for (let l = -9; l <= 9; l++) {
              let awn = q.setFromEuler(e.set(0, 0, 0.28))
              det.push(cube, a - 0.9, 2.81, Z + l * 0.846, 2.1, 0.12, 0.86, l % 2 === 0 ? ax : white, awn)
              det.box(a - 1.88, 2.41, Z + l * 0.846, 0.085, 0.27, 0.86, l % 2 === 0 ? ax : white)
            }
            let id = i === 0 && j === 4 ? (row > 0 ? 1 : 0) : Math.floor(r() * signs.length)
            lettering(group, id, a - 1.2, 4.19, Z, 12)
            if (row < 0) {
              lot.box(a - 0.6, h - 1.4, Z + 7.6, 2.8, 6, 0.54, ax)
              det.box(a - 1.75, h - 1.4, Z + 7.6, 0.13, 5.6, 0.6, white)
              det.box(a + 0.52, h - 1.4, Z + 7.6, 0.13, 5.6, 0.6, white)
              for (let n = 0; n < 11; n++)
                det.push(ball, a - 1.8, h + 1.1 - n * 0.51, Z + 7.94, 0.14, 0.14, 0.14, 0xffdb5d)
              // projecting blade with hand-lettered hotel name
              const name = pick([7, 10, 15, 19, 13])
              lettering(group, name, a - 0.56, h - 1.4, Z + 7.93, 5.56, 0)
              group.children.at(-1).rotation.z = Math.PI / 2
            }
          }
          for (let l of [-6, -2, 2, 6]) {
            det.box(X + l, 1.55, f + row * 0.16, 0.38, 3, 0.42, white)
            det.box(X + l, 1.55, f + row * 0.2, 0.23, 2.75, 0.48, ax)
          }
          for (let o of [-1, 1]) {
            let tx = a + (side ? w + 1.2 : -2.6),
              tz = Z + o * 7.6
            det.rod(tx, 0.14, tz, tx, 0.77, tz, 0.44, 0.64, 0xfabb83, 8)
            for (let l = 0; l < 7; l++) {
              let ang = (l * TAU) / 7
              plants.push(
                ball,
                tx + 0.29 * cos(ang),
                1.14,
                tz + 0.29 * sin(ang),
                0.21,
                0.8,
                0.2,
                pick([0x158259, 0x58af4f, 0x8ecc49]),
                q.setFromEuler(e.set(0, -ang, -0.65, 'YXZ'))
              )
            }
          }
        }
      }
      // Crosswalk signals, street signs and gooseneck lamps.
      function lamp(tx, tz, dir) {
        box(tx, tz, 0.31, 0.31, 5)
        const dark = 0x364563
        det.rod(tx, 0.12, tz, tx, 5.25, tz, 0.098, 0.08, dark)
        det.rod(tx, 0.13, tz, tx, 0.73, tz, 0.26, 0.16, dark)
        det.rod(tx, 5.2, tz, tx + dir * 0.69, 5.89, tz, 0.081, 0.08, dark)
        det.rod(tx + dir * 0.69, 5.89, tz, tx + dir * 1.8, 5.89, tz, 0.08, 0.08, dark)
        det.box(tx + dir * 2, 5.89, tz, 1.1, 0.18, 0.55, dark)
        det.box(tx + dir * 2, 5.79, tz, 0.95, 0.1, 0.49, 0xffee9b)
      }
      lamp(L + 0.76, z - 20, -1)
      lamp(R - 0.78, z + 20, 1)
      if (!i) {
        lamp(-8.75, z + (j === 4 ? 14 : 8), 1)
        let tx = L + 0.85,
          tz = z + 22.7
        box(tx, tz, 0.3, 0.3, 4)
        det.rod(tx, 0.14, tz, tx, 4.5, tz, 0.091, 0.071, ink)
        det.box(tx - 0.7, 4.36, tz, 2.6, 0.56, 0.19, 0x028777)
        det.box(tx - 0.76, 4.36, tz + 0.12, 1.66, 0.08, 0.02, white)
        det.box(tx - 0.28, 3.18, tz, 0.56, 1.45, 0.45, 0xffb323)
        for (let l = -1; l <= 1; l++)
          det.push(round, tx - 0.28, 3.18 + 0.43 * l, tz + 0.24, 0.19, 0.19, 0.07, l < 0 ? 0x58ff94 : ink)
        // Lifeguard-red parking curb.
        for (let k = -3; k <= 3; k++) det.box(L - 0.08, 0.111, z + k * 6, 0.18, 0.13, 3, 0xf46c65)
        if (j !== 4) car(det, 6.22, z + 1, pick(accent), box, 0)
        if (j % 2 === 0) car(det, 6.19, z - 13, pick([0xff784a, 0x5fe8df, 0xffda55, 0xff607b]), box, 0)
      } else if (i > 1) car(det, L - 1.7, z + 4, pick(accent), box, 0)
      lot.finish(scene)
      det.finish(group)
      plants.finish(group, foliage)
      frames.finish(group)
    }
  // Palms: bent, segmented trunks, a crown of individual ribbed leaves.
  for (let j = -1; j <= 9; j++) {
    let z = -250 + j * 60,
      trunks = new Batch(),
      leaves = new Batch(),
      trim = new Batch(),
      pg = near(0, z, 178)
    for (let a of [-1, 1])
      for (let k = 0; k < 4; k++) {
        let tx = a < 0 ? -10.75 : 9.39,
          tz = z - 22 + k * 15.4 + (a > 0 ? 2 : 0) + (r() - 0.5) * 2.8
        if (j === 4 && a < 0) tz = [-39, -28, -5.7, 12][k]
        if (a > 0) tz = Math.min(tz, z + 20.9)
        if (j === 4 && a > 0) tz = [-29, -15, -3, 10][k]
        if (Math.abs(tz + 100) < 6 || (j === 3 && a < 0 && tz > -46)) continue
        const h = 6.6 + r() * 5.8
        palm(tx, tz, h, trunks, leaves, trim, box)
        if (a > 0) {
          trim.box(tx, 0.18, tz, 1.52, 0.15, 1.52, 0xd8b49f)
          trim.box(tx, 0.261, tz, 1.24, 0.04, 1.24, 0x825944)
        } else {
          trim.rod(tx, 0.12, tz, tx, 0.45, tz, 1.13, 1.13, white, 14)
          trim.rod(tx, 0.443, tz, tx, 0.46, tz, 1, 1, 0x755643, 14)
          for (let l = 0; l < 12; l++) {
            let ang = (l * TAU) / 12
            trim.push(
              ball,
              tx + 0.62 * cos(ang),
              0.81,
              tz + 0.62 * sin(ang),
              0.16,
              0.61,
              0.19,
              pick([0x208556, 0x56bc48, 0x94c632]),
              q.setFromEuler(e.set(0, -ang, -0.81, 'YXZ'))
            )
          }
        }
      }
    trunks.finish(pg)
    leaves.finish(pg, foliage)
    trim.finish(pg)
    for (let ix = 1; ix < 5; ix++) {
      let a = new Batch(),
        b = new Batch(),
        c = new Batch(),
        local = near(ix * 60, z, 111)
      for (let k of [-1, 1]) palm(ix * 60 - 7.86, z + k * 12, 7 + r() * 4, a, b, c, box)
      a.finish(local)
      b.finish(local, foliage)
      c.finish(local)
    }
  }
  // North skyline and distant hotel towers.
  let far = new Batch()
  for (let i = 0; i < 90; i++) {
    let x = i < 60 ? 14 + r() * 292 : 273 + r() * 58,
      z = i < 60 ? (i < 37 ? -312 - r() * 77 : 302 + r() * 65) : r() * 570 - 283
    let h = 12 + r() * 26,
      w = 9 + r() * 13,
      d = 10 + r() * 10,
      col = pick([0x59afbe, 0x87cfd4, 0x4f8fb6, 0x808ebe, 0x8fbdce]),
      k = pick(facade)
    if (x > 68 && i % 4 === 2) h *= 1.55
    far.box(x, h / 2, z, w, h, d, col, 0, 0.36)
    for (let l = 4; l < h; l += 3.65) far.box(x, l, z, w + 0.46, 0.65, d + 0.46, k)
    for (let side of [-1, 1]) far.box(x + side * (w / 2 - 1), h * 0.51, z, 0.9, h * 1.02, d + 0.78, k)
    far.box(x, h + 1.5, z, w * 0.52, 3, d * 0.74, k)
    if (r() > 0.6) far.rod(x, h, z, x, h + 8, z, 0.23, 0.11, ink)
  }
  // Recognisable stepped towers set farther back, beyond the end of the coast road.
  for (let [x, z, h, w, k] of [
    [-38, -339, 23, 22, 0x63abae],
    [-19, -355, 46, 13, 0x648eb3],
    [-2, -318, 30, 16, 0x4775a6],
    [12, -359, 73, 20, 0x4f79ad],
    [34, -343, 49, 12, 0x6aa6a6],
    [57, -326, 72, 23, 0x348eab],
    [81, -333, 85, 16, 0x7c91a8],
    [4, 331, 58, 16, 0x5293a7],
    [-14, 312, 42, 15, 0x3987b5]
  ]) {
    far.box(x, h * 0.46, z, w, h * 0.92, w, k)
    far.box(x, h * 0.94, z, w * 0.8, h * 0.1, w * 0.8, k)
    far.box(x, h * 0.99, z, w * 0.48, h * 0.05, w * 0.48, 0xb4e1e0)
    for (let v of [-1, 1])
      for (let u of [-1, 1]) {
        far.box(x + v * w * 0.49, h * 0.463, z + u * w * 0.49, 0.94, h * 0.926, 0.94, 0xffefdd)
        far.box(x + v * w * 0.16, h * 0.46, z + u * w * 0.504, 0.54, h * 0.92, 0.41, 0x90c3d2)
      }
    for (let y = 3; y < h * 0.91; y += 3.3) far.box(x, y, z, w + 0.31, 0.55, w + 0.34, 0xaed0d7)
    if (h > 60) far.rod(x, h, z, x, h + 8, z, 0.57, 0.24, 0x448fa5)
  }
  far.finish(scene, mat, false, false)
  let promenade = new Batch()
  // A low, planted seawall makes the end of each street legible from a distance.
  for (let n of [-1, 1]) {
    let z = n > 0 ? 270 : -290
    promenade.box(106, 0.26, z, 286, 0.49, 1, 0xfff2dc)
    promenade.box(106, 0.11, z + n * 7, 286, 0.2, 13, 0x82c769)
    for (let i = 0; i < 54; i++) {
      const x = -28 + 5.3 * i
      promenade.push(
        ball,
        x,
        1,
        z + n * (2 + r() * 4),
        3 + r(),
        1 + r() * 2,
        2,
        pick([0x338960, 0x7fb845, 0x2e9a69]),
        0,
        0.45
      )
    }
  }
  promenade.box(250, 0.5, -10, 0.61, 1, 560, white)
  promenade.box(260, 0.13, -10, 19, 0.24, 560, 0x86c84a)
  for (let j = 0; j < 85; j++)
    promenade.push(
      ball,
      253 + r() * 9,
      1.2,
      j * 6.71 - 293,
      3,
      2 + r() * 2.6,
      3.6,
      pick([0x2b9968, 0x87b746, 0x44af61]),
      0,
      0.44
    )
  promenade.finish(scene)

  // End of the boardwalk and city limits.
  for (let i = 0; i <= 4; i++) {
    let rail = new Batch()
    for (let s of [-1, 1]) {
      let x = i * 60,
        z = s > 0 ? 270 : -290
      rail.box(x, 0.5, z, 18, 0.45, 0.6, white)
      for (let k = -4; k <= 4; k++) rail.box(x + k * 2, 0.5, z, 1, 0.48, 0.67, 0xe35c49)
    }
    rail.finish(scene)
  }
  return (t, x, z) => {
    dome.position.set(x, 0, z)
    dome.material.uniforms.t.value = t
    for (const { x: a, z: b, g, dist } of lod) g.visible = (x - a) ** 2 + (z - b) ** 2 < dist * dist
  }
}
function palm(x, z, h, trunk, leaf, trim, box) {
  box(x, z, 0.77, 0.77, h)
  let dx = r() * 2.6 - 1.3,
    dz = r() * 2.6 - 1.3,
    xx = x,
    zz = z
  for (let k = 0; k < 7; k++) {
    let l = (k + 1) / 7,
      tx = x + dx * Math.sin(l * 1.7),
      tz = z + dz * Math.sin(l * 1.7)
    trunk.rod(
      xx,
      (h * k) / 7,
      zz,
      tx,
      h * l,
      tz,
      0.335 - (0.15 * k) / 7,
      0.296 - 0.15 * l,
      pick([0xb58263, 0xb58570, 0xc18e6a]),
      8
    )
    trim.rod(tx, h * l - 0.08, tz, tx, h * l, tz, 0.34 - 0.15 * l, 0.32 - 0.15 * l, 0x82574d, 8)
    xx = tx
    zz = tz
  }
  for (let i = 0; i < 14; i++) {
    let a = i * 2.4 + x,
      l = i < 8 ? 1 : 0.8
    let rot = q.setFromEuler(
      e.set((r() - 0.5) * 0.41, a, i < 8 ? -0.18 + r() * 0.43 : 0.35 + r() * 0.55, 'YZX')
    )
    let c = pick(i < 8 ? [0x118354, 0x1c985c, 0x449e42, 0x208948] : [0x62be39, 0x94c73f, 0x45ab49])
    leaf.push(frond, xx, h, zz, l * (0.86 + r() * 0.31), 0.94, l * 1.24, c, rot)
  }
  for (let k = 0; k < 6; k++)
    trim.push(
      ball,
      xx + 0.25 * cos(k),
      h - 0.2,
      zz + 0.25 * sin(k),
      0.29,
      0.39,
      0.29,
      pick([0x65403a, 0x8d6336, 0xa77e32])
    )
}
function car(b, x, z, c, box) {
  box(x, z, 2.06, 4.5, 1.47)
  b.box(x, 0.62, z, 2.06, 0.72, 4.5, c, 0, 0.21)
  b.box(x, 1.16, z + 0.21, 1.86, 0.59, 2.38, 0x254464)
  b.box(x, 1.49, z + 0.24, 1.92, 0.12, 2.34, white)
  b.box(x, 1.17, z + 0.16, 1.9, 0.54, 0.12, c)
  for (let s of [-1, 1]) {
    b.box(x, 0.53, z + 2.28 * s, 2.14, 0.17, 0.14, 0xd2dedd)
    b.box(x, 0.76, z + s * 2.268, 1.91, 0.21, 0.06, ink)
    b.box(x, 0.61, z + s * 2.35, 0.59, 0.25, 0.05, 0xffdb94)
    for (let u of [-1, 1]) {
      let tz = z + s * 1.38,
        tx = x + u * 1.02
      b.box(x + u * 0.9, 1.19, z + s * 1.14 + 0.22, 0.083, 0.64, 0.11, c)
      b.rod(tx - u * 0.27, 0.395, tz, tx + u * 0.06, 0.395, tz, 0.395, 0.395, 0x27273b, 14)
      b.rod(tx, 0.395, tz, tx + u * 0.074, 0.395, tz, 0.23, 0.23, 0xe6d7bf, 12)
      b.box(x + u * 0.74, 0.78, z + s * 2.32, 0.37, 0.18, 0.08, s > 0 ? 0xff342f : 0xfff8d8)
    }
  }
}
