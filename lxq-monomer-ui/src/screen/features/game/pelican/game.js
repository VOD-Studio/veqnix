import * as T from 'three'
import { makeRider } from './birds.js'
import { bikes, tops, prices } from './hud.js'
import { controls } from './input.js'
import { effects } from './effects.js'
import { placeRamps, rampAt } from './ramps.js'
const { cos, sin, atan2, hypot, abs, max, min, PI } = Math
const clamp = (v, a, b) => min(b, max(a, v))
const smooth = (v, target, dt, k) => v + (target - v) * (1 - Math.exp(-dt * k))
const diff = (a, b) => atan2(sin(b - a), cos(b - a))
const distance = (a, b) => hypot(a.x - b.x, a.z - b.z)
const pier = (x, z) => x < -12 && abs(z + 100) < 5.01
const sandy = (x, z) => x < -13 && !pier(x, z)
function level(x, z) {
  if (pier(x, z)) return 0.165
  if (x < -13) return 0
  if (x < -8) return 0.116
  if (x < 8 || x > 234 || z < -274 || z > 254) return 0
  let u = x % 60,
    v = (((z + 280) % 60) + 60) % 60
  return u >= 6 && u <= 54 && v >= 6 && v <= 54 ? 0.138 : 0
}
function best(val = 0) {
  try {
    let b = +localStorage.getItem('vice_best') || 0
    if (val > b) localStorage.setItem('vice_best', val)
    return max(b, val)
  } catch {
    return val
  }
}
export function makeGame(scene, camera, obstacles, audio, hud) {
  let time = 0,
    frameT = 0,
    camYaw = 0,
    still = 1,
    slide = 0,
    kickT = 0,
    kickSide = 1,
    grabT = 0,
    grabSide = 1,
    cd = 0,
    trySteal = 0,
    tryKick = 0,
    shake = 0,
    impactCD = 0,
    squawk = 0,
    lastHit = 0,
    noBoost = false
  let p = {},
    state = {},
    npcs = [],
    cops = [],
    loot = [],
    trail = [],
    focus = null,
    pending = null,
    pan = 0,
    aimOffset = 0
  const effects3 = effects(scene),
    { items, burst } = effects3
  const player = makeRider()
  scene.add(player.root)
  const playerShadow = effects3.shadow()
  placeRamps(scene)
  const flashGeo = new T.SphereGeometry(0.19, 7, 5),
    blue = new T.MeshBasicMaterial({ color: 0x0085ff }),
    red = new T.MeshBasicMaterial({ color: 0xff154b })
  function actor(style, id, cop = false) {
    let model = makeRider(style, id)
    scene.add(model.root)
    const a = { model, id, cop, shadow: effects3.shadow(), style, on: !cop, velocity: new T.Vector3() }
    if (cop) {
      a.light = new T.Mesh(flashGeo, red)
      a.light.position.set(0, 1.28, 0.8)
      model.bike.add(a.light)
    }
    return a
  }
  function resetActor(a, x, z, yaw, v, id) {
    Object.assign(a, {
      x,
      z,
      yaw,
      speed: v,
      timer: 0,
      down: false,
      spin: 0,
      lean: 0,
      reach: false,
      fly: 0,
      id,
      stall: 0
    })
    const m = a.model
    m.root.visible = a.on
    m.bird.visible = true
    m.bike.visible = true
    m.bike.rotation.set(0, 0, 0)
    m.bird.rotation.set(0, 0, 0)
    m.bird.position.set(0, 0, 0)
    m.root.rotation.set(0, -yaw, 0)
    m.setBike(id)
    a.shadow.visible = a.on
  }
  // Rectangular routes share the same grid as the asphalt. Corner lookahead softens turns.
  const routes = [
    [1.05, -5.88, 0, -280, 60, 260, 1, 2],
    [-3.86, -38, 0, -160, 60, 140, 2, 3],
    [-2.1, -77, 0, -220, 180, 80, 3, 4],
    [3, -96, 0, -160, 120, 140, 0, 5, true],
    [1.3, 34, 0, -100, 60, 200, 3, 2],
    [-3.7, 72, 0, -40, 240, 260, 1, 6, true],
    [2, -143, 0, -280, 120, 260, 1, 3],
    [-3, 170, 0, -100, 180, 200, 2, 1],
    [61.8, -61, 60, -220, 240, 80, 0, 4],
    [59, 17, 60, -40, 120, 200, 3, 5],
    [121, -20, 120, -160, 240, 140, 2, 2],
    [181, 20, 180, -220, 240, 260, 3, 6],
    [32, -41.6, 0, -40, 180, 200, 2, 5],
    [36, 18.4, 0, 20, 240, 80, 1, 3],
    [82, -102, 0, -100, 240, 200, 0, 6],
    [118, -222, 0, -220, 240, -100, 1, 2],
    [238, -80, 120, -280, 240, 80, 1, 1, true],
    [178, 137, 60, -160, 180, 260, 2, 4, true],
    [0, 220, 0, -40, 120, 260, 3, 4],
    [2, -246, 0, -280, 240, 260, 2, 2, true],
    [90, 139, 0, 140, 240, 200, 1, 1],
    [24, 79, 0, 80, 120, 260, 0, 5],
    [155, -160, 60, -160, 240, 80, 3, 2],
    [119, 197, 120, 20, 240, 260, 2, 3]
  ]
  for (const rt of routes) npcs.push(actor(rt[7], rt[6]))
  for (let i = 0; i < 4; i++) cops.push(actor(7, 4, true))
  function setRoute(a, i) {
    let [x, z, L, U, R, D, id, style, back] = routes[i]
    const horizontal = (x > L + 6 && x < R - 6) || (x >= R - 6 && abs(z - U) < 5)
    const ofs = horizontal ? z - U : clamp(x - L, -4.7, 4.7)
    const offset = clamp(ofs, -3.45, 3.45)
    let points = [
      [L + offset, U + offset],
      [R - offset, U + offset],
      [R - offset, D - offset],
      [L + offset, D - offset]
    ]
    let idx = horizontal ? 1 : 0
    if (back) idx = horizontal ? 0 : 3
    a.path = points
    a.step = back ? -1 : 1
    a.idx = idx
    a.first = i === 0
    a.cruise = [5.15, 7.4, 6.1, 10.95][id] + (i % 4) * 0.29
    if (i === 16) {
      a.idx = 1
      a.path = [
        [121, -279],
        [238, -279],
        [238, 79],
        [121, 79]
      ]
    }
    if (i === 17) {
      a.idx = 1
      a.path = [
        [61, -159],
        [178, -159],
        [178, 259],
        [61, 259]
      ]
    }
    let dest = a.path[a.idx]
    resetActor(a, x, z, atan2(dest[0] - x, z - dest[1]), a.first ? 0 : a.cruise, id)
  }
  const input = controls(audio, handle)
  function resume() {
    state.paused = false
    input.clear()
    hud.menu(state, p)
  }
  function reset() {
    Object.assign(state, {
      time: 0,
      driving: 0,
      started: false,
      heat: 0,
      escape: 0,
      bank: 0,
      best: best(),
      haul: 0,
      kicks: 0,
      steals: 0,
      danger: 0,
      busted: false,
      paused: false,
      fish: 0,
      chain: 0,
      offense: 0
    })
    p = {
      x: -2,
      z: 0,
      y: 0,
      yaw: 0,
      speed: 0,
      id: 0,
      fuel: 100,
      boost: false,
      brake: false,
      lean: 0,
      steer: 0,
      look: 1.34,
      hop: 0,
      sand: false
    }
    time = camYaw = slide = kickT = grabT = cd = trySteal = tryKick = shake = impactCD = squawk = lastHit = 0
    still = 1
    noBoost = false
    focus = null
    Object.assign(p, { air: 0, vy: 0, pitch: 0, ground: 0, lift: 0, lastRamp: 0 })
    pending = null
    pan = 0
    aimOffset = 0
    player.setBike(0)
    player.root.rotation.set(0, 0, 0)
    effects3.clear()
    for (let a of loot) {
      a.model.dispose()
      a.shadow.removeFromParent()
    }
    loot = []
    npcs.forEach(setRoute)
    for (let a of cops) {
      a.on = false
      resetActor(a, 0, 0, 0, 0, 4)
    }
    trail = [{ x: p.x, z: p.z }]
    hud.clear()
    resume()
  }
  function handle(k) {
    if (k === 'background' && (!state.started || state.paused || state.busted)) return
    if (k === 'reset' || ((k === 'retry' || k === 'enter') && state.busted)) {
      audio.play('select')
      reset()
      return
    }
    if (state.busted) return
    if (k === 'pause' || k === 'resume' || k === 'background' || (k === 'enter' && state.paused)) {
      audio.play('select')
      if (state.paused) {
        resume()
        return
      }
      input.clear()
      state.paused = true
      hud.menu(state, p)
      return
    }
    if (state.paused) return
    if (k === 'kick' && cd <= 0) tryKick = 0.18
    if (k === 'steal' && (cd <= 0 || kickT > 0)) trySteal = 0.76
    if (k === 'bell') squawk = 1
    if (['ride', 'brake', 'boost', 'left', 'right', 'kick', 'steal'].includes(k)) state.started = true
  }
  function clearLine(a, b, cam = false) {
    let tx = b.x - a.x,
      tz = b.z - a.z,
      len = 1
    if (!tx) tx = 0.000001
    if (!tz) tz = 0.000001
    for (const ob of obstacles) {
      if (ob.h < 2.3 || (ob.x2 - ob.x1 < 1.6 && !cam) || (cam && ob.x2 - ob.x1 < 0.9)) continue
      const l = (ob.x1 - a.x) / tx,
        r = (ob.x2 - a.x) / tx,
        n = (ob.z1 - a.z) / tz,
        f = (ob.z2 - a.z) / tz
      let enter = max(min(l, r), min(n, f), 0.001)
      if (enter < min(max(l, r), max(n, f), len)) {
        len = enter
        if (!cam) break
      }
    }
    return len
  }
  function collide(a, rad) {
    let hit = 0
    for (let ob of obstacles) {
      if (a.x < ob.x1 - rad || a.x > ob.x2 + rad || a.z < ob.z1 - rad || a.z > ob.z2 + rad) continue
      let x = a.x - clamp(a.x, ob.x1, ob.x2),
        z = a.z - clamp(a.z, ob.z1, ob.z2)
      let d = hypot(x, z)
      if (d >= rad) continue
      if (d > 0.00001) {
        x /= d
        z /= d
        a.x += x * (rad - d)
        a.z += z * (rad - d)
      } else {
        a.x = ob.x1 - rad
        x = -1
      }
      hit = max(hit, abs(sin(a.yaw) * x - cos(a.yaw) * z))
    }
    if (a.z > 269 || a.z < -289 || a.x > 249) {
      a.z = clamp(a.z, -289, 269)
      a.x = min(249, a.x)
      hit = 1
    }
    return hit
  }
  function sound(s) {
    audio.play(s)
  }
  function payout(amount) {
    state.bank += amount
    state.best = max(state.best, best(state.bank))
  }
  function crime(amount) {
    state.chain++
    let bonus = Math.floor(amount * (1 + 0.25 * min(6, state.chain - 1)))
    state.heat = min(5, state.heat + 1)
    state.escape = 0
    state.haul += bonus
    state.offense = time
    return '+$' + bonus + (state.chain > 1 ? '  •  ' + state.chain + ' 连击' : '')
  }
  function message(...args) {
    hud.message(...args)
  }
  function findTarget(mode = 'all') {
    let nearest = null,
      best = Infinity
    for (let a of [...npcs, ...loot, ...cops]) {
      if (!a.on || a.timer > 0 || (a.down && mode === 'kick') || (a.cop && mode === 'steal')) continue
      const dx = a.x - p.x,
        dz = a.z - p.z,
        forward = sin(p.yaw) * dx - cos(p.yaw) * dz,
        dist = hypot(dx, dz)
      const range = a.cop ? 4.15 : a.down ? 5.3 : 5.05
      a.reach = dist < range
      if (dist > 33 || (!a.reach && (mode !== 'all' || forward < 0 || a.cop)) || clearLine(p, a) !== 1)
        continue
      if (mode === 'kick' && forward < -2.4 && !a.cop) continue
      let score =
        dist + (forward < 0 && !a.cop ? 0.6 : 0) - (a.cop && a.reach ? 1.4 : 0) + (a.paid && a.down ? 4 : 0)
      if (score < best) {
        nearest = a
        best = score
      }
    }
    return nearest
  }
  function drop(x, z, id, yaw, seconds = 7, paid = false) {
    let a = loot.find((a) => !a.on)
    if (!a) {
      a = actor(2, id)
      loot.push(a)
    }
    a.on = true
    resetActor(a, x, z, yaw, 0, id)
    a.down = true
    a.ttl = seconds
    a.downAge = 0
    a.model.bird.visible = false
    a.paid = paid
    a.slideSpeed = paid ? 0 : clamp(p.speed * 0.97, 0, 17)
  }
  function fling(a, side, stolen = false) {
    burst(a.x, 1.67, a.z, stolen ? 29 : 46, 'feathers', 2.65 * side * cos(p.yaw), 2.65 * side * sin(p.yaw))
    a.timer = a.cop ? 6.5 : 12
    a.fly = 1.65
    a.model.bike.visible = false
    a.shadow.visible = false
    a.spin = side
    a.velocity.set(
      cos(p.yaw) * side * 4 + sin(p.yaw) * 4,
      stolen ? 5 : 8,
      sin(p.yaw) * side * 4 - cos(p.yaw) * 4
    )
    a.startY = level(a.x, a.z)
    a.flying = a.startY
    a.spinY = a.yaw
    a.startX = a.x
    a.startZ = a.z
  }
  function steal(a) {
    grabSide = Math.sign(cos(p.yaw) * (a.x - p.x) + sin(p.yaw) * (a.z - p.z)) || 1
    grabT = 0.42
    cd = 0.59
    trySteal = tryKick = 0
    state.steals++
    sound('steal')
    shake = 0.09
    squawk = 0.6
    const prev = p.id
    if (!a.down) {
      let text = crime(prices[a.id])
      message(
        ['借我骑骑！', '到手啦！', '顺手牵车！', '我先溜了！'][state.steals % 4],
        bikes[a.id] + '  ' + text,
        1.75
      )
      fling(a, grabSide, true)
    } else {
      a.on = false
      a.model.root.visible = false
      a.shadow.visible = false
      if (!a.paid) {
        message('捡到就归我！', bikes[a.id] + '  ' + crime(prices[a.id]), 1.6)
        a.paid = true
      } else message('骑回老伙计！', bikes[a.id], 1.4)
    }
    let x = p.x,
      z = p.z
    p.id = a.id
    player.setBike(p.id)
    p.fuel = min(100, p.fuel + 35)
    p.hop = 0.26
    p.x += (a.x - p.x) * 0.68
    p.z += (a.z - p.z) * 0.68
    collide(p, 0.61)
    // Kick the old frame to the curb. It cannot be resold for points.
    drop(x - grabSide * cos(p.yaw), z - grabSide * sin(p.yaw), prev, p.yaw, 5.7, true)
    p.speed = max(a.speed * 0.88, p.speed, 4)
  }
  function kick(a) {
    kickSide = a ? Math.sign(cos(p.yaw) * (a.x - p.x) + sin(p.yaw) * (a.z - p.z)) || 1 : -kickSide
    kickT = 0.46
    tryKick = trySteal = 0
    cd = 0.53
    sound('kick')
    if (!a) return
    pending = a
  }
  function strike(a) {
    shake = 0.21
    sound('hit')
    state.kicks++
    if (a.cop) {
      state.danger = 0
      message('警官起飞！', crime(180) + '  •  快蹬！', 1.4)
    } else {
      let line = ['又上天了！', '空邮送达！', '准许起飞！', '一脚上天！'][state.kicks % 4]
      message(line, crime(90) + '  •  快捡车！', 1.53)
      drop(a.x, a.z, a.id, p.yaw, 9)
    }
    fling(a, kickSide)
  }
  function drive(dt) {
    let accel = input.down('ride'),
      brake = input.down('brake'),
      boostHeld = input.down('boost') && !brake
    p.sand = sandy(p.x, p.z)
    p.brake = brake
    let top = tops[p.id] * (p.sand ? 0.68 : 1)
    if (p.fuel < 0.1) noBoost = true
    if (p.fuel > 23 || (!boostHeld && p.fuel > 4)) noBoost = false
    if (boostHeld && !noBoost && !p.boost) sound('boost')
    p.boost = boostHeld && !noBoost
    p.fuel = clamp(p.fuel + (p.boost ? -28 : 12) * dt, 0, 100)
    const goal = p.boost ? top * 1.58 : top
    if (brake) {
      p.speed = max(-4.35, p.speed - dt * (p.speed > 0.05 ? 21 : 5.8))
    } else if (accel || p.boost) {
      if (p.speed < goal)
        p.speed = min(
          goal,
          p.speed + dt * (p.boost ? 16 : p.id === 2 ? 11.5 : 8.1) * (1 - (0.28 * max(0, p.speed)) / goal)
        )
      else p.speed = max(goal, p.speed - 6 * dt)
    } else p.speed = Math.sign(p.speed) * max(0, abs(p.speed) - dt * (1.31 + abs(p.speed) * 0.132))
    let steer = +input.down('right') - input.down('left')
    p.steer = smooth(p.steer, steer, dt, steer ? 14 : 19)
    let yawRate = p.steer * (2.4 - 0.96 * min(1, abs(p.speed) / 19)) * (p.id === 2 ? 1.16 : 1)
    p.yaw += yawRate * dt * (p.air ? 0.44 : 1)
    p.lean = smooth(p.lean, p.steer * clamp(abs(p.speed) / 6, 0, 1), dt, 9)
    slide = smooth(slide, p.yaw, dt, abs(p.speed) > 7 ? 10.5 : 24)
    p.x += sin(slide) * dt * p.speed
    p.z -= cos(slide) * dt * p.speed
    if (pending && distance(p, pending) > 2.02) {
      let d = distance(p, pending)
      p.x += ((pending.x - p.x) * dt * 7) / d
      p.z += ((pending.z - p.z) * dt * 7) / d
    }
    let hit = collide(p, 0.61)
    if (hit > 0.1) {
      if (hit * abs(p.speed) > 5 && impactCD <= 0) {
        shake = 0.22
        sound('crash')
        burst(p.x, 0.65, p.z, 17, 'sparks')
        impactCD = 0.8
        squawk = 1
        p.hop = 0.19
        if (state.heat) state.danger += 0.08
        p.speed *= -0.13
      } else p.speed *= 1 - hit * 0.54
    }
    if (p.x < -36 && !pier(p.x, p.z)) {
      p.x = -32.8
      p.speed = 1.35
      p.yaw += diff(p.yaw, PI / 2)
      slide = p.yaw
      p.fuel = 0
      p.hop = 0.36
      burst(p.x, 0.4, p.z, 57, 'splash')
      sound('splash')
      message('海水灌进齿轮了！', '加速能量被冲光了', 1.45)
    }
    if (distance(p, trail.at(-1)) > 1.4) {
      trail.push({ x: p.x, z: p.z })
      if (trail.length > 76) trail.shift()
    }
    for (let a of items)
      if (!a.taken && distance(p, a) < 2.04) {
        a.taken = true
        p.fuel = 100
        state.fish++
        sound('pickup')
        burst(a.x, 1.45, a.z, 20, 'sparks')
        payout(50)
        message('金鱼上钩！', '+$50 入账  •  能量已满', 1.59)
        if (items.every((b) => b.taken)) {
          payout(750)
          message('鱼市传奇！', '金鱼集齐  •  奖励 $750')
          for (let b of items) if (b !== a) b.taken = false
        }
      }
    p.hop = max(0, p.hop - dt)
    const ramp = rampAt(p.x, p.z),
      surface = level(p.x, p.z) + (ramp?.height || 0)
    const axis = ramp ? (ramp.across ? sin(slide) : -cos(slide)) : 0
    if (
      !p.air &&
      ramp &&
      p.lastRamp > 0.8 &&
      ramp.along * axis >= 0 &&
      axis * axis > 0.64 &&
      p.speed > 6.75
    ) {
      p.air = 0.001
      p.vy = 4.6 + min(3.15, p.speed * 0.155)
      p.y = 1.05
      p.fuel = min(p.fuel + 29, 100)
      squawk = 1
      burst(p.x, p.y, p.z, 12, 'sparks')
      sound('boost')
      if (state.heat) {
        state.danger = 0
        let lost = 0
        for (let a of cops)
          if (a.on && !a.timer && distance(a, p) < 15) {
            fling(a, lost % 2 ? 1 : -1)
            lost++
          }
        if (lost) {
          sound('hit')
          message('插翅而逃！', '追兵摔了个底朝天', 1.48)
        } else message('插翅而逃！', '加速能量恢复', 1.28)
      } else message('不用翅膀也能飞！', '加速能量恢复', 1.18)
    }
    p.lastRamp = ramp?.height || 0
    p.ground = surface
    if (p.air) {
      p.air += dt
      p.vy -= dt * 15.8
      p.y += dt * p.vy
      p.pitch = smooth(p.pitch, p.vy * 0.043, dt, 9)
      if (p.y <= surface) {
        p.y = surface
        p.air = 0
        p.vy = 0
        shake = 0.14
        burst(p.x, 0.3, p.z, 8, 'sparks')
        sound('bell')
        p.pitch = -0.081
      }
    } else {
      p.pitch = smooth(p.pitch, ramp ? -Math.sign(ramp.along) * axis * 0.217 : 0, dt, 14)
      p.y = smooth(p.y, surface, dt, 26)
    }
    if (abs(p.speed) > 1) state.driving += dt
    if (p.boost && Math.random() < dt * 33)
      burst(p.x - sin(p.yaw), 0.39, p.z + cos(p.yaw), 2, 'speed', -sin(p.yaw) * 4, cos(p.yaw) * 4)
    if (p.sand && abs(p.speed) > 1 && Math.random() < dt * 19) burst(p.x, 0.18, p.z, 1, 'sand')
  }
  function launchCop(a, i) {
    let dir = p.yaw
    let n = 13 + i * 4.2
    let x = p.x - sin(dir) * n + cos(dir) * (i % 2 ? 2.4 : -1.35),
      z = p.z + cos(dir) * n + sin(dir) * (i % 2 ? 2.4 : -1.35)
    let fail = obstacles.some((o) => x >= o.x1 - 0.8 && x <= o.x2 + 0.8 && z >= o.z1 - 0.8 && z <= o.z2 + 0.8)
    if (fail || x < -35 || z > 269 || z < -289 || x > 248) {
      const back = trail[max(0, trail.length - 12 - i * 3)]
      x = back.x
      z = back.z
      if (hypot(x - p.x, z - p.z) < 7) {
        let safe = false
        for (let j = 0; j < 16; j++) {
          x = p.x + sin(dir + j * 0.4) * 12
          z = p.z - cos(dir + j * 0.4) * 12
          if (
            x > -35 &&
            x < 248 &&
            z < 269 &&
            z > -289 &&
            !obstacles.some((o) => x >= o.x1 - 1 && x <= o.x2 + 1 && z >= o.z1 - 1 && z <= o.z2 + 1)
          ) {
            safe = true
            break
          }
        }
        if (!safe) {
          x = 0
          z = p.z + 12
        }
      }
    }
    a.on = true
    resetActor(a, x, z, atan2(p.x - x, z - p.z), 5.5, 4)
    a.arrive = time
  }
  function patrol(dt) {
    if (!state.heat) return
    let seen = false,
      close = Infinity
    for (let i = 0; i < cops.length; i++) {
      let a = cops[i]
      if (!a.on && i < Math.min(4, state.heat) && time - state.offense > 0.64 + i * 0.46) launchCop(a, i)
      if (!a.on || a.timer) continue
      let dist = distance(p, a)
      let sight = dist < 26 + state.heat * 0.94 && clearLine(p, a) === 1
      seen = seen || sight
      let aim = p
      if (sight) {
        const flank = (i % 2 ? 1 : -1) * 2.08,
          lead = clamp(p.speed * 0.23, -1.3, 3.2) + (i >= 2 ? 2.8 : 0.2)
        const beside = {
          x: p.x + cos(p.yaw) * flank + sin(p.yaw) * lead,
          z: p.z + sin(p.yaw) * flank - cos(p.yaw) * lead
        }
        if (clearLine(a, beside) === 1) aim = beside
      }
      if (!sight && dist < 45) {
        for (let k = trail.length - 1; k >= max(0, trail.length - 28); k--) {
          let tt = trail[k]
          if (distance(tt, a) > 1.75 && clearLine(a, tt) === 1) {
            aim = tt
            break
          }
        }
      }
      let angle = atan2(aim.x - a.x, a.z - aim.z),
        delta = diff(a.yaw, angle)
      a.yaw += clamp(delta, -dt * 3.9, dt * 3.9)
      a.lean = smooth(a.lean, clamp(delta * 1.8, -1, 1), dt, 7)
      let maxV = 10.7 + state.heat * 0.94 + i * 0.3
      if (sandy(a.x, a.z)) maxV *= 0.58
      let toAim = distance(a, aim)
      a.speed = smooth(a.speed, toAim < 0.68 || abs(delta) > 1.36 ? 0 : min(maxV, 1.8 + toAim * 3.2), dt, 4.5)
      a.x += sin(a.yaw) * a.speed * dt
      a.z -= cos(a.yaw) * a.speed * dt
      for (let k = 0; k < i; k++) {
        let b = cops[k],
          d = distance(a, b)
        if (!b.on || b.timer || d > 1.68 || d < 0.001) continue
        a.x += ((a.x - b.x) / d) * dt * 3
        a.z += ((a.z - b.z) / d) * dt * 3
      }
      if (dist < 1.66 && dist > 0.001) {
        a.x += ((a.x - p.x) * (1.66 - dist)) / dist
        a.z += ((a.z - p.z) * (1.66 - dist)) / dist
      }
      collide(a, 0.53)
      if (!pier(a.x, a.z)) a.x = max(a.x, -35)
      if (sight) close = min(close, dist)
    }
    if (close < 3.32) {
      if (state.danger === 0 && time - lastHit > 1.4) {
        sound('warn')
        lastHit = time
      }
      state.danger += dt * (0.34 + 0.04 * state.heat)
    } else state.danger = max(0, state.danger - dt * 0.59)
    if (state.danger >= 1) {
      state.busted = true
      input.clear()
      sound('bust')
      hud.menu(state, p)
      return
    }
    if (time - state.offense > 1.4 && !seen) state.escape += dt / (3.3 + state.heat * 0.24)
    else state.escape = 0
    if (state.escape >= 1) {
      sound('escape')
      payout(state.haul)
      message('甩掉追兵！', '+$' + state.haul + ' 入账  •  ' + state.chain + ' 连击', 2.45)
      state.heat = state.escape = state.haul = state.danger = state.chain = 0
      for (let a of cops) {
        a.on = false
        a.model.root.visible = a.shadow.visible = false
      }
    }
  }
  function traffic(a, i, dt) {
    if (a.timer > 0) {
      a.timer -= dt
      if (a.fly > 0) {
        a.fly -= dt
        a.velocity.y -= dt * 14
        a.x += dt * a.velocity.x
        a.z += dt * a.velocity.z
        a.flying += dt * a.velocity.y
        if (a.flying < a.startY - 0.86) {
          a.flying = a.startY - 0.86
          a.velocity.y = abs(a.velocity.y) * 0.46
          a.velocity.x *= 0.55
          a.velocity.z *= 0.65
        }
      }
      if (a.timer <= 0) {
        if (a.cop) {
          a.on = false
          a.timer = 0
        } else {
          setRoute(a, i)
          a.first = false
          a.speed = a.cruise
          if (distance(p, a) < 13) a.z += a.step * 16
        }
      }
      return
    }
    if (a.cop || (a.first && !state.started)) return
    let [x, z] = a.path[a.idx]
    if (hypot(a.x - x, a.z - z) < 3.5) {
      a.idx = (a.idx + a.step + 4) % 4
      ;[x, z] = a.path[a.idx]
    }
    let angle = atan2(x - a.x, a.z - z),
      delta = diff(a.yaw, angle)
    a.yaw += clamp(delta, -dt * 2.5, dt * 2.5)
    a.lean = smooth(a.lean, clamp(delta, -1, 1), dt, 6)
    let goal = a.first && state.driving < 1.55 ? min(2.25, state.driving * 2) : a.cruise
    a.speed = smooth(a.speed, goal * (abs(delta) > 0.39 ? 0.53 : 1), dt, 3)
    a.x += sin(a.yaw) * a.speed * dt
    a.z -= cos(a.yaw) * a.speed * dt
    let d = distance(a, p)
    if (d < 4.4) {
      let along = (a.x - p.x) * sin(a.yaw) - (a.z - p.z) * cos(a.yaw),
        side = (a.x - p.x) * cos(a.yaw) + (a.z - p.z) * sin(a.yaw)
      if (abs(side) < 1.73 && abs(along) < 4.2) {
        let slide = Math.sign(side || 1) * min(1.73 - abs(side), dt * 4.8)
        a.x += slide * cos(a.yaw)
        a.z += slide * sin(a.yaw)
        collide(a, 0.56)
      }
    }
  }
  function step(dt) {
    time += dt
    state.time = time
    for (let i = 0; i < npcs.length; i++) traffic(npcs[i], i, dt)
    for (let a of cops) if (a.on) traffic(a, -1, dt)
    for (let a of loot)
      if (a.on) {
        a.ttl -= dt
        a.downAge += dt
        if (a.ttl < 0) a.on = false
        if (a.slideSpeed > 0.1) {
          a.x += sin(a.yaw) * dt * a.slideSpeed
          a.z -= cos(a.yaw) * dt * a.slideSpeed
          a.slideSpeed *= Math.exp(-dt * 2.45)
          if (collide(a, 0.46)) a.slideSpeed = 0
        }
      }
    cd = max(0, cd - dt)
    impactCD -= dt
    squawk = max(0, squawk - dt * 2.8)
    kickT = max(0, kickT - dt)
    grabT = max(0, grabT - dt)
    drive(dt)
    if (tryKick > 0) {
      kick(findTarget('kick'))
    }
    if (pending && kickT < 0.357) {
      strike(pending)
      pending = null
    }
    if (trySteal > 0 && !pending && kickT < 0.25) {
      trySteal -= dt
      let target = findTarget('steal')
      if (target) steal(target)
      else if (trySteal <= 0) {
        message('再靠近点！', '骑到另一辆车旁边', 1.1)
        sound('bell')
      }
    }
    patrol(dt)
  }
  function drawActor(a, dt) {
    const { model: m, shadow } = a
    let d = distance(p, a)
    m.root.visible = a.on && d < 88 && (!a.timer || a.fly > 0)
    shadow.visible = m.root.visible && !a.timer && d < 30
    if (!m.root.visible) return
    let y = level(a.x, a.z) + (rampAt(a.x, a.z)?.height || 0)
    if (a.timer) {
      let age = 1.65 - a.fly
      m.root.rotation.set(a.spin * age * 6.6, -a.spinY + age * 4.3, a.spin * age * 3.9)
      let center = new T.Vector3(0, 1.65, 0).applyQuaternion(m.root.quaternion)
      m.root.position.set(a.x - center.x, a.flying + 1.65 - center.y, a.z - center.z)
      m.update(dt, { time, speed: 0 })
      return
    }
    shadow.position.set(a.x, y + 0.03, a.z)
    shadow.rotation.y = -a.yaw
    m.root.position.set(a.x, y, a.z)
    m.root.rotation.set(0, -a.yaw, 0)
    if (a.down) {
      m.root.rotation.order = 'YXZ'
      m.root.rotation.z = -min(1, a.downAge * 3.42) * 1.42
      m.root.position.y += 0.24
      return
    }
    if (a.cop) a.light.material = (time * 5) % 1 < 0.5 ? red : blue
    let look =
      d < 13 ? clamp(diff(a.yaw, atan2(p.x - a.x, a.z - p.z)), -1.28, 1.28) : sin(time * 0.83 + a.x) * 0.45
    m.update(dt, {
      time,
      speed: a.speed,
      look,
      steer: a.lean,
      lean: a.lean,
      boost: a.cop,
      squawk: a.cop ? max(0, sin(time * 5)) : 0
    })
  }
  const pos = new T.Vector3()
  function cameraMove(dt) {
    const portrait = clamp((1.34 - camera.aspect) / 0.79, 0, 1)
    still = smooth(
      still,
      abs(p.speed) < 0.47 && abs(p.steer) < 0.12 ? 1 : 0,
      dt,
      abs(p.speed) > 1 ? 3.75 : 1.15
    )
    let orbit = input.getOrbit(dt)
    camYaw += diff(camYaw, p.yaw) * (1 - Math.exp(-dt * 9.6))
    let yaw = camYaw + orbit
    pan = smooth(pan, state.heat ? 1 : 0, dt, 2.4)
    let side = (0.92 + still * 1.62) * (1 - portrait * 0.65)
    let back = 5.24 + portrait * 2.94 + (1 - still) * 0.94 + pan * 1.17
    let cx = p.x - sin(yaw) * back + cos(yaw) * side,
      cz = p.z + cos(yaw) * back + sin(yaw) * side
    const dist = clearLine(p, { x: cx, z: cz }, true)
    let safe = dist < 1 ? max(0.08, dist - 0.069) : 1
    let height = 3.36 + 0.74 * (1 - still) + portrait * 0.94 + pan * 0.92 + p.y * 0.58
    let pitch = 0.202 + (1 - still) * 0.079 + portrait * 0.019 + pan * 0.063
    if (safe < 1) {
      height += 1.57 * (1 - safe)
      pitch = atan2(height - 1.72, safe * hypot(back, side) + 0.32)
    }
    const shakeX = shake * (Math.random() - 0.5)
    shake *= Math.exp(-dt * 8.4)
    camera.position.set(
      p.x + (cx - p.x) * safe + shakeX,
      height + shake * (Math.random() - 0.5),
      p.z + (cz - p.z) * safe
    )
    let lateral = 0
    if (focus && !focus.down && distance(p, focus) < 8.8 && Math.abs(orbit) < 0.05) {
      const across = (focus.x - p.x) * cos(yaw) + (focus.z - p.z) * sin(yaw)
      lateral = clamp(across * 0.4, -1, 1) * (1 - still) * portrait ** 2
    }
    aimOffset = smooth(aimOffset, lateral, dt, 7)
    let offset = still * (0.57 + 0.07 * portrait) + aimOffset
    camera.rotation.set(-pitch, -yaw + atan2(side - offset, back), -0.025 * p.lean + shakeX * 0.087, 'YXZ')
    let desired = 54.5 + portrait * 6.9 + min(4, abs(p.speed) * 0.23) + (p.boost ? 5 : 0)
    camera.fov = smooth(camera.fov, desired, dt, 4.5)
    camera.updateProjectionMatrix()
    camera.updateMatrixWorld()
  }
  function draw(dt) {
    focus = findTarget()
    for (let a of [...npcs, ...cops, ...loot]) drawActor(a, dt)
    player.root.position.set(p.x, p.y + 0.135 * sin(PI * min(p.hop / 0.26, 1)), p.z)
    player.root.rotation.set(p.pitch, -p.yaw, 0, 'YXZ')
    playerShadow.position.set(p.x, p.ground + 0.031, p.z)
    playerShadow.rotation.y = -p.yaw
    let look =
      still * (1.285 + sin(time * 1.3) * 0.115) + (1 - still) * (0.24 * sin(time * 1.34) + p.steer * 0.47)
    if (focus && focus.reach && still < 0.54 && !focus.down)
      look = clamp(diff(p.yaw, atan2(focus.x - p.x, p.z - focus.z)), -1.21, 1.21)
    if (kickT > 0.15) look = 1.35 * kickSide
    p.look = smooth(p.look, look, dt, 7)
    const jump = p.air ? clamp(min(p.air * 6, (p.y - p.ground) * 1.6), 0, 1) : 0
    player.update(dt, {
      time,
      steer: p.steer,
      speed: p.speed,
      lean: p.lean,
      kick: kickT > 0 ? kickSide * (1 - kickT / 0.46) : 0,
      grab: grabT > 0 ? grabSide * (1 - grabT / 0.42) : 0,
      look: p.look + jump * 0.65,
      boost: p.boost,
      brake: p.brake,
      squawk,
      jump
    })
    effects3.update(dt, time, p.x, p.z)
    cameraMove(dt)
    let projected =
      focus && !p.air
        ? pos
            .set(
              focus.x,
              level(focus.x, focus.z) + (focus.down ? 0.83 : 3.21) + distance(p, focus) * 0.009,
              focus.z
            )
            .project(camera)
        : null
    hud.render(dt, p, state, npcs, items, cops, focus, projected)
  }
  reset()
  return {
    get p() {
      return p
    },
    state,
    update(dt) {
      frameT += dt
      if (!state.paused && !state.busted) {
        const count = Math.ceil(dt * 90) || 1
        for (let i = 0; i < count && !state.busted; i++) step(dt / count)
        draw(dt)
      }
      audio.update(dt, {
        speed: p.speed,
        boost: p.boost,
        brake: p.brake,
        sand: p.sand,
        heat: state.heat,
        danger: state.danger,
        paused: state.paused,
        busted: state.busted
      })
    }
  }
}
