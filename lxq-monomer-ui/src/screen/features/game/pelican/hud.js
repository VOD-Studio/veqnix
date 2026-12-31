import { ramps } from './ramps.js'
export const $ = (id) => document.getElementById(id)
export const bikes = ['海滨巡游者', '粉红闪电', '街头小霸王', '红色火箭', '巡逻专车']
export const tops = [11, 14, 12.6, 17.5, 15.8]
export const prices = [125, 250, 200, 500, 375]
export const isTouch = () => document.body.classList.contains('touch')
export const district = (x, z) =>
  x < -13 && Math.abs(z + 100) < 5
    ? '旗鱼码头'
    : x < -13
      ? '白糖沙滩'
      : x < 12 && z < -185
        ? '北海滩'
        : x < 12 && z > 96
          ? '珊瑚湾'
          : x < 12
            ? '落日海滩'
            : x > 167
              ? '高地区'
              : z < -80
                ? '棕榈广场'
                : z > 83
                  ? '马林群岛'
                  : '小青柠街'
const TAU = 2 * Math.PI
function logo() {
  const c = $('logo').getContext('2d')
  c.scale(3, 3)
  const dark = '#101d39'
  c.lineCap = 'round'
  c.lineJoin = 'round'
  c.save()
  c.beginPath()
  c.arc(145, 68, 57, 0, TAU)
  c.clip()
  const g = c.createLinearGradient(110, 4, 110, 111)
  g.addColorStop(0, '#fff17c')
  g.addColorStop(0.35, '#ffad39')
  g.addColorStop(0.9, '#ff3776')
  c.fillStyle = g
  c.fillRect(0, 0, 240, 54)
  for (let i = 0; i < 7; i++) c.fillRect(0, 56 + i * 9, 240, 7 - i * 0.56)
  c.restore()
  function palm(x, y, w, a) {
    c.save()
    c.translate(x, y)
    c.rotate(a)
    c.scale(w, w)
    c.fillStyle = dark
    c.beginPath()
    c.moveTo(-11, 75)
    c.quadraticCurveTo(-12, 48, 0, 0)
    c.quadraticCurveTo(-3, 37, -3, 76)
    c.fill()
    for (let j = -3; j <= 3; j++) {
      c.save()
      c.scale(j < 0 ? -1 : 1, 1)
      c.rotate((Math.abs(j) - 2) * 0.69 - 0.12)
      c.beginPath()
      c.moveTo(0, 0)
      c.bezierCurveTo(10, -16, 30, -10, 40, 7)
      for (let i = 5; i >= 1; i--) {
        c.lineTo(6 * i + 1, 6 - i * 1.36)
        c.lineTo(6 * i - 4, 3 - i * 0.99)
        c.lineTo(6 * i, 9 - i * 1.04)
      }
      c.lineTo(0, 0)
      c.fill()
      c.restore()
    }
    c.restore()
  }
  palm(195, 44, 0.96, 0.14)
  palm(167, 35, 0.61, -0.09)
  function title(text, x, y, sz, width, fill, edge, angle) {
    c.save()
    c.translate(x, y)
    c.rotate(angle)
    c.transform(1, 0, -0.19, 1, 0, 0)
    c.textAlign = 'center'
    c.textBaseline = 'middle'
    c.font = sz + 'px Hei,sans-serif'
    c.strokeStyle = dark
    c.lineWidth = 11
    c.strokeText(text, 0, 5, width)
    c.fillStyle = edge
    c.fillText(text, 0, 5, width)
    c.lineWidth = 7
    c.strokeText(text, 0, 0, width)
    c.fillStyle = fill
    c.fillText(text, 0, 0, width)
    c.restore()
  }
  const p = c.createLinearGradient(0, 64, 0, 123)
  p.addColorStop(0, '#ff91b8')
  p.addColorStop(0.57, '#ff477f')
  p.addColorStop(1, '#f9166c')
  title('狂飙', 128, 89, 70, 157, p, '#08dae5', -0.032)
  title('鹈鹕', 83, 36, 57, 130, '#fffbe7', '#ff943a', -0.05)
}
function minimap(p, state, npcs, items, cops) {
  const c = $('map').getContext('2d')
  c.save()
  c.scale(2, 2)
  c.fillStyle = '#239bac'
  c.fillRect(0, 0, 224, 224)
  c.translate(112, 112)
  c.rotate(-p.yaw)
  c.scale(1.42, 1.42)
  c.translate(-p.x, -p.z)
  c.fillStyle = '#6ee6da'
  c.fillRect(-44, -430, 350, 840)
  c.fillStyle = '#ffe5ad'
  c.fillRect(-35, -440, 25, 860)
  c.fillStyle = '#dcbf8d'
  c.fillRect(-95, -105, 85, 10)
  c.fillStyle = '#e6eee6'
  c.fillRect(-12, -350, 320, 700)
  c.fillRect(-94, -103.6, 84, 7.2)
  c.fillStyle = '#376275'
  for (let i = 0; i < 5; i++) {
    c.fillRect(i * 60 - (i ? 5 : 7), -320, i ? 10 : 14, 635)
    for (let j = -1; j < 10; j++) c.fillRect(0, -285 + 60 * j, 281, 10)
  }
  for (let i = 0; i < 5; i++)
    for (let j = -1; j < 10; j++) {
      let x = 60 * i + 30,
        z = -250 + j * 60
      if (Math.abs(x - p.x) > 112 || Math.abs(z - p.z) > 112) continue
      c.fillStyle = '#adc5bf'
      c.fillRect(x - 21, z - 21, 42, 42)
      c.fillStyle = (i + j * 2) % 7 == 3 || (i === 1 && j === 4) ? '#87c875' : '#86a4ad'
      c.fillRect(x - 19, z - 19, 16, 38)
      c.fillStyle = '#86a4ad'
      c.fillRect(x + 1, z - 19, 18, 18)
      c.fillRect(x + 1, z + 1, 18, 18)
    }
  function dot(a, r, k, stroke = '#18233b') {
    c.beginPath()
    c.arc(a.x, a.z, r, 0, TAU)
    c.fillStyle = k
    c.fill()
    c.strokeStyle = stroke
    c.lineWidth = 1.3
    c.stroke()
  }
  c.strokeStyle = '#87ffe7'
  c.lineWidth = 1.65
  c.lineCap = 'round'
  for (let [x, z, east] of ramps) {
    if (Math.abs(x - p.x) > 90 || Math.abs(z - p.z) > 90) continue
    c.save()
    c.translate(x, z)
    if (east) c.rotate(Math.PI / 2)
    for (let pos of [-1.5, 1.5]) {
      c.beginPath()
      c.moveTo(-2.5, pos + 1)
      c.lineTo(0, pos - 0.7)
      c.lineTo(2.5, pos + 1)
      c.stroke()
    }
    c.restore()
  }
  for (let a of items) if (!a.taken) dot(a, 3.1, '#ffd13f', '#7f5630')
  for (let a of npcs) if (!a.timer) dot(a, 2.64, a.id === 3 ? '#ff2b7a' : '#fffdf5')
  for (let a of cops)
    if (a.on && !a.timer) dot(a, 4.5, (state.time * 3) % 1 < 0.5 ? '#ff195a' : '#427bff', 'white')
  c.translate(p.x, p.z)
  c.rotate(p.yaw)
  c.scale(1 / 1.42, 1 / 1.42)
  c.lineWidth = 3
  c.lineJoin = 'round'
  c.strokeStyle = '#101c35'
  c.fillStyle = '#0affe3'
  c.beginPath()
  c.moveTo(0, -15)
  c.lineTo(10.5, 10)
  c.lineTo(0, 6)
  c.lineTo(-10.5, 10)
  c.closePath()
  c.fill()
  c.stroke()
  let x = -Math.sin(p.yaw) * 96,
    y = -Math.cos(p.yaw) * 96
  dot({ x, y }, 12, '#14233b')
  c.font = '16px Hei'
  c.textAlign = 'center'
  c.fillStyle = '#fff'
  c.fillText('北', x, y + 6)
  c.restore()
}
const set = (id, str) => {
  if ($(id).textContent !== str) $(id).textContent = str
}
const cash = (n) => '$' + n.toLocaleString('zh-CN')
export function makeHUD() {
  logo()
  $('stars').innerHTML = '<svg><use href="#i-star"/></svg>'.repeat(5)
  $('tank').innerHTML = '<i></i>'.repeat(10)
  let last = -1
  function message(s, sub = '', duration = 2) {
    let el = $('toast')
    el.children[0].textContent = s
    el.children[1].textContent = sub
    el.classList.remove('show')
    void el.offsetHeight
    el.classList.add('show')
    last = duration
  }
  function menu(state, p) {
    let { paused, busted, bank, haul, best, kicks, steals } = state
    $('hud').hidden = paused || busted
    $('overlay').hidden = !paused && !busted
    $('soundPanel').hidden = true
    $('controls').setAttribute('aria-expanded', 'false')
    $('sheet').classList.toggle('caught', busted)
    $('sheet').querySelector('h1').textContent = busted ? '被捕了！' : '已暂停'
    $('sub').textContent = busted ? '落日海滩 · 大嘴巡逻队' : district(p.x, p.z)
    set(
      'quip',
      busted
        ? '“' +
            [
              '请出示驾照，顺便把鱼吐出来。',
              '就两只脚，骑得了这么多车吗？',
              '你有权保持沉默，但不许飞走。',
              '赃物就在你嘴里，还敢嘴硬？'
            ][(kicks + steals) % 4] +
            '”'
        : ''
    )
    set('ticket', busted ? bikes[p.id] + '已被扣押  •  没收 ' + cash(haul) + '' : '')
    $('quip').hidden = !busted
    $('stats').innerHTML = [
      ['已入账', cash(bank)],
      ['最高纪录', cash(best)],
      ['抢车次数', steals],
      ['踢飞次数', kicks]
    ]
      .map(([l, v]) => '<div><small>' + l + '</small><b>' + v + '</b></div>')
      .join('')
    $('sheet').scrollTop = 0
  }
  function render(dt, p, state, npcs, items, cops, target, projection) {
    last -= dt
    if (last <= 0) $('toast').classList.remove('show')
    set('money', cash(state.bank))
    for (let i = 0; i < 5; i++) $('stars').children[i].classList.toggle('lit', i < state.heat)
    $('hunt').hidden = !state.heat
    if (state.heat) {
      const losing = state.escape > 0
      const danger = state.danger > 0.04
      set('status', danger ? '快被抓了！' : losing ? '正在甩开追兵' : '巡逻队追击中')
      set('pot', '+' + cash(state.haul))
      $('meter').style.transform = 'scaleX(' + (losing ? state.escape : danger ? state.danger : 1) + ')'
      $('meter').style.background = losing ? 'var(--escape, #42efc4)' : danger ? 'var(--danger, #ff367b)' : 'var(--pursuit, #ffce39)'
    }
    set('speed', Math.round(Math.abs(p.speed) * 3.6) + '')
    set('rideName', bikes[p.id])
    set('hood', district(p.x, p.z))
    for (let i = 0; i < 10; i++) $('tank').children[i].classList.toggle('full', p.fuel > i * 10)
    minimap(p, state, npcs, items, cops)
    const hud = $('hud'),
      marker = $('target'),
      ok =
        projection &&
        projection.z < 1 &&
        projection.z > 0 &&
        Math.abs(projection.x) < (target.reach ? 1.39 : 0.97) &&
        Math.abs(projection.y) < 0.92
    marker.hidden = !ok
    if (ok) {
      const { x, y } = projection
      let left = (x * 0.5 + 0.5) * innerWidth
      let top = (0.5 - y * 0.5) * innerHeight
      const faster = !target.cop && tops[target.id] > tops[p.id]
      let text = target.reach
        ? target.cop
          ? '踢飞巡警'
          : bikes[target.id] + (faster ? ' <strong>↑ ' + Math.round(tops[target.id] * 3.6) + '</strong>' : '')
        : ''
      if ($('offer').dataset.offer !== text) {
        $('offer').dataset.offer = text
        $('offer').innerHTML = text
          ? '<kbd>' +
            (target.cop ? (isTouch() ? '飞踢' : '空格') : isTouch() ? '抢车' : 'E') +
            '</kbd> ' +
            text
          : ''
      }
      const w = marker.offsetWidth / 2 + 7
      let anchor = Math.min(innerWidth - w, Math.max(w, left))
      marker.style.left = anchor - hud.offsetLeft + 'px'
      marker.style.top = top - hud.offsetTop + 'px'
      marker.querySelector('svg').style.marginLeft =
        (Math.max(15, Math.min(innerWidth - 15, left)) - anchor) * 2 + 'px'
      if (top > innerHeight * 0.8 || (top > innerHeight * 0.49 && Math.abs(x) < 0.24 && target.down))
        marker.hidden = true
    }
    for (let key of ['kick', 'steal'])
      for (let btn of document.querySelectorAll('[data-key="' + key + '"]'))
        btn.classList.toggle('ready', !!target?.reach && (key === 'kick' ? !target.down : !target.cop))
    $('fx').className = state.danger > 0.09 ? 'danger' : p.boost ? 'boost' : ''
  }
  return { render, menu, message, clear: () => (last = -1) }
}
