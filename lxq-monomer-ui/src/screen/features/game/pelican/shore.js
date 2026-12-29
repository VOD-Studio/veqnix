import * as T from 'three'

const PI = Math.PI,
  TAU = 2 * PI,
  { cos, sin } = Math
const ivory = 0xfff9df,
  navy = 0x1b3151,
  pool = 0x01cfce,
  red = 0xff3e4e,
  pink = 0xff3781,
  sun = 0xffbf28
const cube = new T.BoxGeometry(),
  orb = new T.SphereGeometry(1, 8, 5)
const cylinderCache = {},
  colors = {}
const v = (...a) => new T.Vector3(...a),
  up = v(0, 1, 0)
const tint = (c) => (colors[c] ||= new T.Color(c))
const matte = new T.MeshLambertMaterial({ vertexColors: true, side: T.DoubleSide })
const bright = new T.MeshBasicMaterial({ vertexColors: true, side: T.DoubleSide })
const affine = (x, y, z, a = 0, b = 0, c = 0) =>
  new T.Matrix4().makeRotationFromEuler(new T.Euler(a, b, c, 'YXZ')).setPosition(x, y, z)

// Static details share a single vertex-colour batch within each block of the beach.
class Batch {
  p = []
  n = []
  c = []
  i = []
  base = new T.Matrix4()
  at(x, y, z, yaw, fn) {
    const save = this.base
    this.base = save.clone().multiply(affine(x, y, z, 0, yaw))
    fn()
    this.base = save
  }
  push(geo, c, m) {
    m.premultiply(this.base)
    const normal = new T.Matrix3().getNormalMatrix(m),
      d = v(),
      col = tint(c)
    const off = this.p.length / 3
    const { position: p, normal: n } = geo.attributes
    for (let j = 0; j < p.count; j++) {
      d.fromBufferAttribute(p, j).applyMatrix4(m)
      this.p.push(d.x, d.y, d.z)
      d.fromBufferAttribute(n, j).applyNormalMatrix(normal)
      this.n.push(d.x, d.y, d.z)
      this.c.push(col.r, col.g, col.b)
    }
    for (const j of geo.index.array) this.i.push(off + j)
  }
  tri(a, b, c, color) {
    a = v(...a).applyMatrix4(this.base)
    b = v(...b).applyMatrix4(this.base)
    c = v(...c).applyMatrix4(this.base)
    const normal = new T.Triangle(a, b, c).getNormal(v())
    const off = this.p.length / 3,
      col = tint(color)
    this.i.push(off, off + 1, off + 2)
    for (const p of [a, b, c]) {
      this.p.push(p.x, p.y, p.z)
      this.n.push(normal.x, normal.y, normal.z)
      this.c.push(col.r, col.g, col.b)
    }
  }
  quad(a, b, c, d, color) {
    this.tri(a, b, c, color)
    this.tri(a, c, d, color)
  }
  block(x, y, z, sx, sy, sz, c, a = 0, b = 0, r = 0) {
    this.push(cube, c, affine(x, y, z, a, b, r).scale(v(sx, sy, sz)))
  }
  ball(x, y, z, sx, sy, sz, c, a = 0, b = 0, r = 0) {
    this.push(orb, c, affine(x, y, z, a, b, r).scale(v(sx, sy, sz)))
  }
  bar(a, b, r, c, n = 6, ratio = 1) {
    const dir = v(...b).sub(v(...a)),
      h = dir.length()
    const center = v(...a).lerp(v(...b), 0.5)
    const m = new T.Matrix4().compose(
      center,
      new T.Quaternion().setFromUnitVectors(up, dir.normalize()),
      v(r, h, r)
    )
    const key = n + ':' + ratio
    this.push((cylinderCache[key] ||= new T.CylinderGeometry(ratio, 1, 1, n)), c, m)
  }
  geom() {
    const geo = new T.BufferGeometry()
    for (const [k, a] of [
      ['position', this.p],
      ['normal', this.n],
      ['color', this.c]
    ])
      geo.setAttribute(k, new T.Float32BufferAttribute(a, 3))
    geo.setIndex(this.i)
    return geo
  }
  mount(parent, shadows = true, material = matte) {
    const m = new T.Mesh(this.geom(), material)
    m.castShadow = m.receiveShadow = shadows
    parent.add(m)
    return m
  }
}

const seaNoise = `
varying vec2 coast;
uniform float tide;
float grains(vec2 uv){
  vec3 h=fract(vec3(uv.xyx)*.1031);
  h+=dot(h,h.yzx+33.33);
  return fract((h.x+h.y)*h.z);
}
float ripple(vec2 p) {
  vec2 i=floor(p), f=fract(p);
  f=f*f*(3.-2.*f);
  return mix(mix(grains(i),grains(i+vec2(1.,0.)),f.x),mix(grains(i+vec2(0.,1.)),grains(i+1.),f.x),f.y);
}
float sheet(vec2 p){
  return -p.x-34.5+1.3*sin(.18*p.y+tide*1.2)+.38*sin(.67*p.y+.5*tide)+.1*sin(2.1*p.y);
}
`
function shoreline(scene, time) {
  // The wet sand and shallow water follow the same tide function.
  function coat(material, frag) {
    material.customProgramCacheKey = () => frag
    material.onBeforeCompile = (shader) => {
      shader.uniforms.tide = time
      shader.vertexShader =
        'varying vec2 coast;\n' +
        shader.vertexShader.replace(
          '#include <begin_vertex>',
          `
        #include <begin_vertex>
        coast=(modelMatrix*vec4(position,1.)).xz;
      `
        )
      shader.fragmentShader = seaNoise + shader.fragmentShader.replace('#include <color_fragment>', frag)
    }
  }
  const sand = new T.MeshLambertMaterial({ color: 0xffde9c })
  coat(
    sand,
    `
    float grainsize=1.-smoothstep(.01,.06,fwidth(coast.x)+fwidth(coast.y));
    float bands=.89+.14*ripple(coast*vec2(.85,.28))+.052*ripple(coast*.14);
    bands+=grainsize*(grains(floor(coast*29.))-.5)*.12;
    diffuseColor.rgb*=bands*mix(vec3(1.),vec3(.76,.68,.61),smoothstep(30.,33.,-coast.x+sin(coast.y*.53)*.49));
  `
  )
  const ground = new T.Mesh(new T.PlaneGeometry(25, 1200).rotateX(-PI / 2), sand)
  ground.position.x = -25.5
  ground.receiveShadow = true
  scene.add(ground)

  const sea = new T.MeshBasicMaterial()
  coat(
    sea,
    `
    vec2 p=coast;
    float d=sheet(p);
    if(d<0.) discard;
    vec2 swash=vec2(tide*.83,0.);
    float swell=ripple(p*vec2(.67,.26)+swash);
    float lace=ripple(p*vec2(2.7,.91)+swash*2.+vec2(0.,.4*tide));
    float foam=swell*.6+lace*.4;
    float deep=smoothstep(3.,65.,d+foam*2.6);
    vec3 rgb=mix(vec3(.035,.79,.73),vec3(.009,.29,.66),deep);
    rgb=mix(rgb,vec3(.008,.16,.44),smoothstep(50.,103.,d));
    rgb+=vec3(.094,.11,.087)*(foam-.46)*(1.-deep*.75);
    rgb+=vec3(.28,.11,.06)*(1.-smoothstep(.5,6.,d));
    // Turquoise shoals and curling foam parallel to the strand.
    float line=abs(fract(.141*p.x+.04*sin(.55*p.y)+.16*tide+.10*foam)-.46);
    float broken=(1.-smoothstep(.02,.07,line))*smoothstep(.31,.56,foam)*(1.-smoothstep(7.,27.,d));
    float froth=1.-smoothstep(.20,.5+1.0*foam,d);
    froth=max(froth,smoothstep(.56,.78,foam)*(1.-smoothstep(.8,3.2,d)));
    vec2 g=p*vec2(4.,.98)+vec2(1.18*tide,.23*tide);
    vec2 look=normalize(p-cameraPosition.xz+vec2(.0001));
    float beam=pow(max(dot(look,vec2(-.799,-.602)),0.),36.);
    float glitter=smoothstep(.815,.94,ripple(g)+.19*(lace-.57)+.13*beam);
    glitter*=1.-smoothstep(.18,1.6,fwidth(p.x));
    rgb+=vec3(.26,.15,.043)*beam*smoothstep(.33,.65,foam);
    float dx=smoothstep(-95.,-94.,p.x);
    float shadow=1.-smoothstep(5.,7.,abs(p.y+100.)+.7*(lace-.5));
    rgb*=1.-.44*shadow*dx;
    vec3 silver=vec3(.95,1.,.98);
    diffuseColor.rgb=mix(rgb,silver,clamp(froth+broken*.90+glitter,0.,1.));
  `
  )
  const surf = new T.Mesh(new T.PlaneGeometry(700, 1300, 35, 1).rotateX(-PI / 2), sea)
  surf.position.x = -380
  const pos = surf.geometry.attributes.position
  for (let i = 0; i < pos.count; i++) pos.setY(i, pos.getX(i) > 311 ? 0.016 : -0.13)
  scene.add(surf)
}

function wheel(scene) {
  const center = new T.Group()
  center.position.set(-54, 16.45, -106.8)
  scene.add(center)
  const support = new Batch(),
    spokes = new Batch(),
    lamps = new Batch(),
    radius = 13.8
  for (const dir of [-1, 1]) {
    const z = dir * 1.6
    for (const side of [-1, 1]) {
      const x = side * 7.1
      support.bar([x, -16, z], [0, 0, z], 0.55, ivory, 8, 0.74)
      support.bar([x, -16, z], [0, 0, z], 0.26, pink)
      support.block(x, -15.7, z, 1.8, 1.6, 1.68, pool)
      support.block(x, -15, z, 1.9, 0.27, 1.78, ivory)
    }
    support.bar([-6.5, -14, z], [6.5, -14, z], 0.29, pool)
    const cyl = (r, zc, len, c) => support.bar([0, 0, dir * zc], [0, 0, dir * (zc + len)], r, c, 48)
    cyl(2.72, 1.73, 0.5, red)
    cyl(2.43, 2.21, 0.25, sun)
    cyl(2.17, 2.45, 0.18, ivory)
    cyl(2, 2.62, 0.08, pool)
    for (let i = 0; i < 12; i++) {
      const angle = (i * TAU) / 12
      const p = (r, a = 0) => [r * cos(angle + a), r * sin(angle + a), 2.74 * dir]
      support.tri(p(1.22, -0.2), p(1.83, 0.025), p(1.22, 0.19), sun)
    }
    cyl(1.05, 2.69, 0.16, sun)
  }
  support.bar([0, 0, -2], [0, 0, 2], 1.38, navy, 24)
  support.mount(center)
  const count = 20
  for (let i = 0; i < count; i++) {
    const a = (TAU * i) / count,
      step = TAU / count
    const pt = (r, z, k = 0) => [r * cos(a + step * k), r * sin(a + step * k), z]
    spokes.bar(pt(radius, -1.11), pt(radius, 1.11), 0.108, 0x773454)
    for (const z of [-1.05, 1.05]) {
      const strand = (r, width, c) => {
        spokes.bar(pt(r, z), pt(r, z, 0.5), width, c)
        spokes.bar(pt(r, z, 0.5), pt(r, z, 1), width, c)
      }
      strand(radius, 0.215, red)
      strand(12.48, 0.16, sun)
      strand(6.44, 0.12, red)
      spokes.bar(pt(1, z), pt(radius, z), 0.116, ivory)
      spokes.bar(pt(1, z), pt(radius, z, 0.5), 0.062, ivory, 5)
      for (const k of [0, 1]) spokes.bar(pt(radius, z, k), pt(12.48, z, 0.5), 0.075, red, 5)
      for (const k of [0, 0.5]) lamps.block(...pt(radius, z * 1.17, k), 0.21, 0.21, 0.15, 0xfffda8)
    }
  }
  const moving = spokes.mount(center)
  lamps.mount(moving, false, bright)
  const groups = []
  for (const accent of [pink, sun, pool, 0xff6a2e, 0x8264e8]) {
    const car = new Batch()
    car.block(0, -0.94, 0, 1.9, 0.99, 1.54, 0x25465d)
    car.block(0, -1.63, 0, 2.05, 0.74, 1.7, accent)
    car.block(0, -1.33, 0, 2.12, 0.15, 1.78, ivory)
    car.block(0, -0.39, 0, 2.18, 0.22, 1.87, accent)
    car.block(0, -0.55, 0, 2.09, 0.12, 1.75, ivory)
    for (const x of [-0.94, 0, 0.94]) car.block(x, -0.95, 0, 0.095, 0.87, 1.64, ivory)
    for (const side of [-1, 1]) car.bar([0, 0, side * 0.72], [0, -0.44, side * 0.72], 0.082, navy)
    const cabins = new T.InstancedMesh(car.geom(), matte, 4)
    cabins.castShadow = true
    cabins.boundingSphere = new T.Sphere(v(), 17)
    center.add(cabins)
    groups.push(cabins)
  }
  const m = new T.Matrix4()
  return (t) => {
    const rot = t * 0.096
    moving.rotation.z = rot
    for (let i = 0; i < count; i++) {
      const a = rot + (TAU * i) / count
      const cabins = groups[i % 5]
      cabins.setMatrixAt(
        (i / 5) | 0,
        m.makeRotationZ(0.046 * sin(3 * a - 0.51 * t)).setPosition(radius * cos(a), radius * sin(a), 0)
      )
    }
    for (const cabins of groups) cabins.instanceMatrix.needsUpdate = true
  }
}

function marquee(parent, x, y, z, yaw, text, w, h) {
  const c = document.createElement('canvas')
  c.width = 1024
  c.height = 200
  const g = c.getContext('2d')
  g.fillStyle = '#15273f'
  g.fillRect(0, 0, 1024, 200)
  g.strokeStyle = '#12e3cf'
  g.lineWidth = 13
  g.strokeRect(8, 8, 1008, 184)
  g.fillStyle = '#ffe196'
  for (let i = 0; i < 24; i++)
    for (const k of [29, 171]) {
      g.beginPath()
      g.arc(40 + i * 41, k, 6, 0, TAU)
      g.fill()
    }
  g.textAlign = 'center'
  g.textBaseline = 'middle'
  g.font = 'italic 151px Hei,sans-serif'
  g.lineJoin = 'round'
  g.strokeStyle = '#fc376f'
  g.lineWidth = 7
  g.strokeText(text, 504, 116, 945)
  g.fillStyle = '#fffbd7'
  g.fillText(text, 510, 108, 945)
  const map = new T.CanvasTexture(c)
  map.colorSpace = T.SRGBColorSpace
  map.anisotropy = 4
  const m = new T.Mesh(new T.PlaneGeometry(w, h), new T.MeshBasicMaterial({ map }))
  m.position.set(x, y, z)
  m.rotation.y = yaw
  parent.add(m)
}
function lifeRing(batch, x, y, z, r) {
  const p = (i) => [x + r * cos((i * PI) / 8), y + r * sin((i * PI) / 8), z]
  for (let i = 0; i < 16; i++) batch.bar(p(i), p(i + 1), r * 0.297, i % 4 === 0 ? ivory : 0xff471e, 5)
}
function pier(scene, box) {
  const b = new Batch(),
    lamps = new Batch()
  b.block(-53, -0.29, -100, 82, 0.76, 10, 0x95584b)
  const tones = [0xe8ac74, 0xefbb87, 0xe8b582, 0xe8b687, 0xdda771, 0xf1c08c]
  for (let i = 0; i < 205; i++)
    b.block(-12.2 - 0.4 * i, 0.125, -100, 0.39, 0.07, 10.02, tones[(i * i + 5 * i + Math.floor(i / 3)) % 6])
  b.block(-54, -0.31, -107.1, 34, 0.85, 4.3, 0xae694c)
  for (const x of [-40, -47, -54, -61, -68]) b.bar([x, -3, -108.5], [x, 0.14, -108.5], 0.36, 0x633c38, 8)
  const pole = (x, z) => b.bar([x, 0.1, z], [x, 1.36, z], 0.12, ivory, 8)
  for (const side of [-1, 1]) {
    const z = -100 + side * 4.9
    b.block(-62, 0.72, z, 64, 0.089, 0.086, ivory)
    b.block(-62, 1.28, z, 64, 0.14, 0.17, pool)
    b.block(-62, -0.24, z, 64, 0.19, 0.31, 0x683835)
    for (const x of [-38, -66, -88]) lifeRing(b, x, 0.85, z - side * 0.17, 0.36)
    for (let i = 0; i <= 32; i++) {
      const x = -30 - i * 2
      pole(x, z)
      if (i % 2 === 0) {
        b.bar([x, -3, z], [x, 0.18, z], 0.29, 0x633c38, 8)
        b.bar([x, -0.42, z], [x, -0.25, z], 0.34, 0x331f25, 8)
      }
      if (i % 8 === 0) {
        b.bar([x, 1, z], [x, 4.9, z], 0.1, ivory, 8)
        b.bar([x, 4.65, z], [x, 4.83, z], 0.24, pink, 8)
        lamps.ball(x, 5.04, z, 0.278, 0.3, 0.278, 0xfff9cb)
        if (i === 32) continue
        for (let j = 0; j < 16; j++) {
          const py = (n) => 4.72 - 1.04 * sin((n / 16) * PI)
          b.bar([x - j, py(j), z], [x - j - 1, py(j + 1), z], 0.018, navy, 4)
          const color = [ivory, red, sun, pink, pool][j % 5]
          b.tri(
            [x - j - 0.16, py(j + 0.16), z],
            [x - j - 0.8, py(j + 0.8), z],
            [x - j - 0.51, py(j + 0.5) - 0.57, z + 0.07],
            color
          )
        }
      }
    }
  }
  for (let j = -3; j <= 3; j += 2) pole(-93.85, -100 + j)
  for (const y of [0.72, 1.27]) b.block(-93.87, y, -100, 0.16, 0.14, 10, y > 1 ? pool : ivory)
  // Entrance arch leaves the centre of the cycle lane wide open.
  for (const s of [-1, 1]) {
    const z = -100 + 4.43 * s
    b.bar([-15, 0.11, z], [-15, 6.23, z], 0.28, pool, 12)
    b.bar([-15, 0.12, z], [-15, 1.48, z], 0.4, red, 12)
    b.bar([-15, 4.58, z], [-15, 4.75, z], 0.365, sun, 12)
    for (let i = 0; i < 4; i++) b.bar([-15, 1.7 + 0.7 * i, z], [-15, 2.02 + 0.7 * i, z], 0.293, ivory, 12)
    lamps.ball(-15, 6.62, z, 0.43, 0.43, 0.43, 0xfff2a9)
    box(-15, z, 0.64, 0.64, 6.7)
  }
  b.block(-15, 5.44, -100, 0.61, 1.78, 9.6, pool)
  b.block(-15, 5.44, -100, 0.57, 1.45, 10.8, red)
  marquee(scene, -14.68, 5.44, -100, PI * 0.5, '旗鱼码头', 9.3, 1.68)
  marquee(scene, -15.32, 5.44, -100, -PI * 0.5, '乘风破浪', 9.3, 1.68)
  b.block(-78, 0.29, -105, 8, 0.35, 2, pool)
  for (let i = 0; i < 2; i++) {
    const x = -74 - i * 8
    b.block(x, 2, -104.8, 0.25, 4, 0.25, ivory)
  }
  b.block(-78, 2.66, -104.7, 9, 1.7, 0.38, pink)
  marquee(scene, -78, 2.66, -104.49, 0, '旗鱼码头', 8.78, 1.53)
  b.mount(scene)
  lamps.mount(scene, false, bright)
}

function umbrella(b, x, z, accent) {
  b.bar([x, -0.04, z], [x, 2.47, z], 0.041, 0xe4ac6f, 7)
  b.ball(x, 2.47, z, 0.1, 0.105, 0.1, sun)
  const pt = (i, r, h) => [x + r * cos((i * TAU) / 12), h, z + r * sin((i * TAU) / 12)]
  for (let j = 0; j < 12; j++) {
    const c = j % 2 ? accent : ivory
    b.tri(pt(0, 0, 2.45), pt(j + 1, 0.82, 2.29), pt(j, 0.82, 2.29), c)
    b.quad(pt(j, 0.82, 2.29), pt(j + 1, 0.82, 2.29), pt(j + 1, 1.66, 1.92), pt(j, 1.66, 1.92), c)
    b.quad(pt(j, 1.66, 1.92), pt(j + 1, 1.66, 1.92), pt(j + 1, 1.66, 1.78), pt(j, 1.66, 1.78), c)
    b.tri(pt(j, 1.66, 1.78), pt(j + 1, 1.66, 1.78), pt(j + 0.5, 1.606, 1.66), c)
  }
}

function chair(b, x, z, yaw, c) {
  b.at(x, 0, z, yaw, () => {
    b.block(0, 0.31, 0, 1.15, 0.064, 0.72, ivory)
    b.block(0.802, 0.66, 0, 0.95, 0.055, 0.72, ivory, 0, 0, 0.86)
    for (const k of [-1, 0, 1]) {
      b.block(0, 0.345, 0.24 * k, 1.15, 0.014, 0.124, c)
      b.block(0.779, 0.688, 0.24 * k, 0.95, 0.014, 0.124, c, 0, 0, 0.86)
    }
    for (const side of [-0.36, 0.36]) {
      for (const s of [-1, 1])
        b.block(0.12 + s * 0.45, 0.16, side, 0.057, 0.43, 0.057, 0xd68d54, 0, 0, s * 0.62)
      b.block(0.802, 0.66, side, 0.99, 0.08, 0.058, 0xd68d54, 0, 0, 0.86)
    }
  })
}

function lifeguard(b, x, z, accent) {
  b.at(x, 0, z, 0, () => {
    for (const dx of [-1.2, 1.2])
      for (const dz of [-1.55, 1.55]) b.block(dx, 0.77, dz, 0.19, 1.77, 0.19, ivory)
    for (const dx of [-1.2, 1.2])
      for (const s of [-1, 1]) b.block(dx, 0.77, 0, 0.15, 0.13, 3.6, ivory, s * 0.45)
    b.block(-0.63, 1.67, 0, 5, 0.23, 4.56, ivory)
    b.block(0.29, 2.77, 0, 2.86, 2.03, 3.67, accent)
    b.block(0.29, 2.99, 0, 2.93, 0.92, 3.71, 0x175877)
    for (const xx of [-1.12, 1.7])
      for (const zz of [-1.81, 0, 1.81]) b.block(xx, 3.02, zz, 0.16, 1.01, 0.16, ivory)
    b.block(0.29, 3.86, 0, 3.78, 0.21, 4.65, ivory, 0, 0, -0.1)
    b.block(0.29, 4, 0, 3.93, 0.13, 4.78, red, 0, 0, -0.1)
    for (const y of [2, 2.47]) {
      b.block(-3.06, y, 0, 0.087, 0.08, 4.55, ivory)
      for (const side of [-1, 1]) b.block(-2.01, y, 2.2 * side, 2.19, 0.08, 0.08, ivory)
    }
    for (const zz of [-2.18, 0, 2.18]) b.block(-3.06, 2.15, zz, 0.13, 0.86, 0.13, ivory)
    lifeRing(b, -2.11, 2.05, 2.34, 0.355)
    b.block(1.77, 2.65, 0, 0.16, 1.49, 1.49, ivory)
    for (const s of [-1, 1]) {
      b.block(1.87, 2.65, 0, 0.08, s === 1 ? 1.2 : 0.37, s === 1 ? 0.37 : 1.2, red)
    }
    for (const side of [-1, 1]) {
      b.block(0.29, 2.2, side * 1.86, 2.83, 0.14, 0.07, ivory)
      b.block(0.27, 2.86, side * 1.91, 0.92, 0.94, 0.061, ivory)
      b.block(0.27, 2.86, side * 1.96, 0.7, 0.2, 0.049, red)
      b.block(0.27, 2.86, side * 1.96, 0.2, 0.7, 0.049, red)
    }
    b.block(-0.86, 0.86, 3.84, 1.21, 0.13, 3.95, ivory, 0.44)
    for (let i = 0; i < 8; i++) b.block(-0.86, 1.68 - i * 0.19, 2.38 + i * 0.399, 1.14, 0.09, 0.11, accent)
    b.bar([0, 3.9, 0], [0, 6.55, 0], 0.051, ivory)
    b.quad([0, 6.47, 0], [0, 5.59, 0], [1.28, 5.36, 0.34], [1.28, 6.22, 0.34], red)
    b.quad([1.28, 6.22, 0.34], [1.28, 5.36, 0.34], [1.95, 5.29, 0.11], [1.95, 6.14, 0.11], sun)
  })
}
function surfboard(b, x, z, angle, c) {
  b.ball(x, 1.13, z, 0.14, 1.26, 0.34, c, angle)
  b.ball(x, 1.13, z, 0.153, 1.26, 0.075, ivory, angle)
  b.ball(x, 1.13, z, 0.152, 0.13, 0.346, sun, angle + 0.17)
}
function towel(b, x, z, a, c) {
  b.at(x, 0, z, a, () => {
    b.block(0, 0.016, 0, 2, 0.02, 1, c)
    for (const side of [-1, 1])
      for (const j of [0.7, 0.86]) b.block(side * j, 0.034, 0, 0.07, 0.016, 1, ivory)
  })
}
function castle(b, x, z) {
  b.block(x, 0.24, z, 1.01, 0.5, 1.06, 0xe9bd76)
  for (const dx of [-0.5, 0.5])
    for (const dz of [-0.53, 0.53]) {
      b.bar([x + dx, 0, z + dz], [x + dx, 0.7, z + dz], 0.235, 0xe8b672, 8, 0.83)
      b.bar([x + dx, 0.69, z + dz], [x + dx, 0.8, z + dz], 0.222, 0xe8b672, 8)
      b.bar([x + dx, 0.797, z + dz], [x + dx, 0.804, z + dz], 0.14, 0xb17846, 8)
    }
  b.bar([x, 0.44, z], [x, 0.92, z], 0.37, 0xf3ca89, 8, 0.91)
  b.bar([x, 0.87, z], [x, 1.48, z], 0.022, navy)
  b.tri([x, 1.47, z], [x + 0.2, 1.31, z + 0.35], [x, 1.26, z], pink)
  b.ball(x + 0.47, 0.14, z, 0.065, 0.25, 0.132, 0xa86b3c)
}

// A few sunbathing gulls in holiday sunglasses, clearly different from the riders.
function bather(b, x, z, a) {
  b.at(x, 0.06, z, a, () => {
    b.ball(-0.22, 0.16, 0, 0.46, 0.18, 0.25, ivory)
    b.ball(-0.1, 0.28, 0, 0.29, 0.19, 0.25, ivory)
    b.ball(0.23, 0.43, 0, 0.267, 0.244, 0.242, ivory)
    b.bar([0.11, 0.44, 0], [-0.32, 0.4, 0], 0.113, 0xff8729, 6, 0.28)
    for (const s of [-1, 1]) {
      b.ball(-0.18, 0.17, s * 0.19, 0.36, 0.13, 0.1, 0x8793a5)
      b.ball(-0.37, 0.156, s * 0.19, 0.21, 0.094, 0.111, navy)
      b.ball(0.086, 0.506, s * 0.168, 0.105, 0.095, 0.074, navy, 0, s * 0.7)
      b.block(0.22, 0.506, s * 0.215, 0.26, 0.047, 0.031, navy)
      b.ball(-0.69, 0.087, s * 0.117, 0.12, 0.06, 0.087, 0xff9720)
    }
  })
}
function grass(b, x, z, rnd) {
  for (let j = 0; j < 11; j++) {
    const a = j * 2.4,
      l = 0.26 + 0.36 * rnd()
    const p = (h, d, w) => [x + d * cos(a) - w * sin(a), h, z + d * sin(a) + w * cos(a)]
    const c = [0x95bc68, 0xe6c352, 0x69ae81, 0xbbcc63][j % 4]
    b.tri(p(0, 0.08, 0.078), p(0, 0.08, -0.078), p(0.5 * l, 0.27, 0.016), c)
    b.tri(p(0, 0.08, -0.078), p(0.5 * l, 0.27, 0.016), p(0.89 * l, l, -0.05), c)
  }
}
function beach(scene, box) {
  let seed = 301
  const rand = () => (seed = (Math.imul(1664525, seed) + 1013904223) >>> 0) / 4294967296
  const accent = [pink, pool, sun, red, 0x764cf4, 0xff8243]
  const zones = []
  for (let k = -4; k < 4; k++) {
    const b = new Batch(),
      start = k * 90,
      end = start + 90
    for (let i = 0; i < 36; i++) {
      const x = -13.2 - 17 * rand(),
        z = start + rand() * 90
      if (Math.abs(z + 100) < 6) continue
      if (i % 3 === 1) grass(b, -13.58 - rand(), z, rand)
      if (i % 7 === 0) {
        // Little five-pointed starfish by the swash line.
        const px = -31.13 - 0.71 * sin(i),
          h = 0.015
        const p = (a, r) => [px + r * cos(a), h, z + r * sin(a)]
        for (let n = 0; n < 5; n++) {
          const a = (n * TAU) / 5 + i
          b.tri(p(a - 0.628, 0.088), [px, 0.071, z], p(a, 0.24), 0xff7940)
          b.tri(p(a + 0.628, 0.088), [px, 0.071, z], p(a, 0.24), 0xff9d4f)
        }
      }
      for (let j = 0; j < 3; j++) {
        const px = x + rand() - 0.5,
          pz = z + rand() - 0.5
        b.tri(
          [px - 0.052, 0.018, pz - 0.105],
          [px + 0.14, 0.018, pz],
          [px, 0.017, pz + 0.128],
          [0xeec278, 0xffebc0, 0xffd386][j]
        )
      }
    }
    for (const [n, z] of [-305, -190, -77, 23, 137, 245, 321].entries()) {
      if (z < start || z >= end) continue
      const x = -22 - rand() * 4
      lifeguard(b, x, z, [0x32d4b7, 0xff9967, 0x14c0d9][n % 3])
      box(x - 0.45, z, 5.36, 4.5, 4.1)
      box(x - 0.86, z + 3.84, 1.25, 3.8, 1.65)
      for (let i = 0; i < 3; i++)
        surfboard(b, x + 2.1, z + 1.2 * i - 1.2, (i - 1) * 0.29, [pool, pink, sun][i])
    }
    // Clusters interspersed with open sand to keep long, uninterrupted ocean views.
    const clusters = [
      -323, -280, -261, -238, -208, -171, -149, -129, -114, -86, -58, -26, -10, 10, 38, 69, 91, 101, 122, 153,
      164, 190, 214, 233, 262, 283, 312, 338
    ]
    for (const [n, z] of clusters.entries()) {
      if (z < start || z >= end) continue
      const x = n === 11 ? -24.8 : n === 10 ? -21 : -18 - rand() * 10
      const c = accent[(n * 5 + 2) % 6],
        other = accent[(n * 5 + 4) % 6]
      umbrella(b, x, z, c)
      box(x - 0.16, z, 2.24, 2.34, 2.5)
      chair(b, x - 0.74, z + 0.84, 0.09, c)
      if (n % 3 !== 0) chair(b, x - 0.82, z - 0.94, -0.19, c)
      towel(b, x - 2.74, z + 2.6, 0.55, other)
      if (n % 3 === 0) bather(b, x - 2.74, z + 2.6, 0.55)
      if (n % 3 === 1 || n === 11) castle(b, x + 1.8, z - 1.62)
      if (n % 2 === 0 && n !== 10) {
        umbrella(b, x - 1.1, z - 5.85, other)
        box(x - 1.1, z - 5.85, 2.18, 2.18, 2.5)
        towel(b, x - 1.55, z - 6.5, -0.45, other)
        bather(b, x - 1.55, z - 6.5, -0.45)
      }
    }
    zones.push({ mesh: b.mount(scene), z: start + 45 })
  }
  return (x, z) => {
    for (const zone of zones) {
      const d2 = (zone.z - z) ** 2 + (x + 23) ** 2
      zone.mesh.visible = d2 < 210 * 210
      zone.mesh.castShadow = d2 < 106 * 106
    }
  }
}
function sailboat(scene, x, z, size, hue, angle) {
  const b = new Batch()
  b.ball(0, 0.35, 0, 1.53, 0.71, 4.35, ivory)
  b.ball(0, 0.29, 0, 1.56, 0.5, 4.4, hue)
  b.block(0, 0.83, 0.56, 2.09, 0.61, 3.16, ivory)
  b.block(0, 1.03, 0.56, 2.18, 0.21, 3.24, navy)
  b.block(0, 1.26, 0.56, 2.29, 0.145, 3.49, ivory)
  b.bar([0, 0.54, -0.39], [0, 10.9, -0.39], 0.067, navy, 7, 0.74)
  b.bar([0, 1.79, -0.39], [0, 1.79, 3.96], 0.06, navy)
  b.tri([0, 1.76, -0.63], [0, 9.9, -0.63], [0, 1.13, -4.04], ivory)
  b.tri([0.025, 9.07, -0.79], [0.025, 7.56, -0.79], [0.025, 7.56, -1.54], hue)
  const pt = (t, u) => [0.24 * sin(u * PI) * (1 - t), 1.84 + t * 8.96, -0.25 + u * 4.08 * (1 - t)]
  for (let i = 0; i < 7; i++) {
    for (let j = 0; j < 3; j++)
      b.quad(
        pt(i / 7, j / 3),
        pt(i / 7, (j + 1) / 3),
        pt((i + 1) / 7, (j + 1) / 3),
        pt((i + 1) / 7, j / 3),
        [hue, ivory, ivory, hue, sun, ivory, ivory][i]
      )
  }
  b.tri([0, 10.92, -0.43], [0, 10.92, 1.68], [0, 10.28, -0.43], red)
  const boat = b.mount(scene, false)
  boat.scale.setScalar(size)
  boat.position.set(x, 0, z)
  boat.rotation.order = 'YXZ'
  boat.rotation.y = angle
  return (t, px, pz) => {
    boat.visible = (px - x) ** 2 + (pz - z) ** 2 < 315 * 315
    boat.position.y = -0.2 + 0.08 * sin(1.52 * t + x)
    boat.position.z = z + 13 * sin(0.045 * t + z)
    boat.rotation.z = 0.056 * sin(0.94 * t + z)
    boat.rotation.x = 0.027 * sin(1.36 * t + x)
  }
}

function beacon(scene, z) {
  const b = new Batch()
  b.at(-161, 0, z, -0.26, () => {
    const colors = [0x9f7364, 0x866459, 0xb08873]
    for (let i = 0; i < 9; i++) {
      const x = cos(i * 2.41) * 9,
        d = sin(i * 2.41) * 13
      b.bar([x, -1, d], [x, 1 + 1.6 * sin(i * 0.413), d], 8, colors[i % 3], 6, 0.6)
    }
    b.ball(0, 0.9, 0, 9, 3.6, 12, 0x65ae74)
    for (let j = 0; j < 5; j++) {
      const r = 3.7 - 0.44 * j
      b.bar([0, 3.1 + 3.96 * j, 0], [0, 7.06 + 3.96 * j, 0], r, j % 2 === 0 ? ivory : red, 16, 1 - 0.44 / r)
      if (j > 0) b.block(r, 5.26 + 3.96 * j, 0, 0.35, 1.67, 0.78, navy)
    }
    b.bar([0, 22.9, 0], [0, 23.85, 0], 2.5, navy, 20)
    b.bar([0, 23.85, 0], [0, 26.65, 0], 1.62, sun, 12)
    for (let i = 0; i < 6; i++) {
      const x = 1.63 * cos((i * PI) / 3),
        d = 1.63 * sin((i * PI) / 3)
      b.bar([x, 23.8, d], [x, 26.6, d], 0.14, navy)
    }
    b.bar([0, 26.58, 0], [0, 28.89, 0], 2.52, red, 16, 0.27)
    b.ball(0, 29, 0, 0.7, 0.7, 0.7, sun)
    b.block(1.6, 5.18, 6, 5, 3.55, 6, ivory)
    for (const s of [-1, 1]) b.block(1.6 + s * 1.58, 7.47, 6, 3.96, 0.51, 7.6, red, 0, 0, -s * 0.53)
  })
  b.mount(scene, false)
}
function gulls(scene) {
  const b = new Batch()
  for (const s of [-1, 1]) {
    b.quad([0, 0, -0.14], [0.6 * s, 0.3, -0.08], [0.65 * s, 0.24, 0.19], [0, 0, 0.18], 0xfffdee)
    b.tri([0.6 * s, 0.3, -0.08], [1.16 * s, -0.019, 0.28], [0.65 * s, 0.24, 0.19], 0x344656)
    b.tri([0, 0.025, -0.45], [0.154 * s, 0, 0.27], [0, -0.13, 0.36], 0xfffbeb)
    b.tri([0, 0, 0.25], [0.18 * s, 0, 0.54], [0, -0.09, 0.36], 0x344656)
  }
  const m = new T.InstancedMesh(b.geom(), matte, 25)
  m.frustumCulled = false
  scene.add(m)
  const transform = new T.Object3D()
  return (t) => {
    for (let i = 0; i < 25; i++) {
      const group = Math.floor(i / 5)
      const angle = 0.134 * t + group * 3 + 0.13 * (i % 5)
      const radius = 23 + 2.81 * (i % 4)
      const height = 12 + 4 * sin(i * 2.59) + 1.1 * cos(0.91 * t + i * 2)
      transform.position.set(-31 + radius * cos(angle), height, -274 + group * 115 + radius * sin(angle))
      transform.rotation.set(0.14 * cos(0.8 * t + i), PI - angle, 0.21 * sin(0.84 * t + i), 'YXZ')
      transform.scale.set(1, 0.86 + 0.36 * sin(4 * t + i), 1)
      transform.updateMatrix()
      m.setMatrixAt(i, transform.matrix)
    }
    m.instanceMatrix.needsUpdate = true
  }
}

export function createShore(scene, box) {
  const time = { value: 0 }
  shoreline(scene, time)
  const zones = beach(scene, box)
  const boardwalk = new T.Group()
  scene.add(boardwalk)
  pier(boardwalk, box)
  beacon(scene, 103)
  const spin = wheel(boardwalk),
    flock = gulls(scene)
  const boats = [
    [-65, -66, 0.94, pink, 0.19],
    [-142, -105, 1.41, pool, -0.14],
    [-94, -283, 1.74, sun, 0.33],
    [-121, -226, 1.03, pink, 0.52],
    [-55, 41, 0.94, red, 0.61],
    [-91, 101, 1.24, pool, -0.13],
    [-135, 198, 1.92, 0x926af5, 0.37],
    [-80, 254, 1.39, sun, -0.46],
    [-55, 293, 0.83, red, 0.52]
  ].map((args) => sailboat(scene, ...args))
  const updateShore = (t, x = 0, z = 0) => {
    time.value = t
    zones(x, z)
    flock(t)
    boardwalk.visible = (x + 54) ** 2 + (z + 100) ** 2 < 342 * 342
    if (boardwalk.visible) spin(t)
    for (const update of boats) update(t, x, z)
  }
  updateShore(0, 0, 0)
  return updateShore
}
