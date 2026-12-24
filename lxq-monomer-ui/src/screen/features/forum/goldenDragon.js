/* ============================================================
   水墨小龙 —— 论坛刊头特效引擎（canvas 2D）
   东方龙体态：链式蛇身（距离约束跟随）+ 枯笔浓墨身 + 交错鳞甲
   + 背脊火焰鳍 + 四肢（前探后蹬、四趾勾爪、近浓远淡两腿错落）
   + 龙头（长吻张口露齿、双杈鹿角、浓眉丹凤眼、冠鬃后扬、长须卷出）
   + 尾梢火焰翎。游动时正弦摆尾、四肢缓蹬、须鬃随风。
   航迹状态机：预备（等题字落定）→ 螺旋进场绕题 2.25 圈
   → 俯冲滑翔至下方落款处 → 悬停看签名（外部 leave() 打断）
   → 扶摇飞走 → 空场片刻 → 下一轮回
   墨色/纸色由调用方按主题注入（scene.ink / scene.paper），暗色自适应
   ============================================================ */

const PRESTART_MS = 1500 // 首轮延迟：先让题字落笔
const CIRCLE_MS = 5600 // 螺旋进场 + 绕题
const TO_ANCHOR_MS = 1800 // 俯冲滑翔到落款处
const LEAVE_MS = 2400 // 飞走
const IDLE_MS = 1400 // 空场，等下一轮
const TOTAL_ANGLE = Math.PI * 4.5 // 绕题 2.25 圈：停在轨道顶、方向朝右，顺势滑翔
const SEGMENTS = 26 // 身体节数

const clamp = (v, min, max) => Math.min(Math.max(v, min), max)
const lerp = (a, b, t) => a + (b - a) * t
const easeInOut = (t) => (t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2)
const easeIn = (t) => Math.pow(t, 1.6)

function cubic(p0, c1, c2, p1, t) {
  const u = 1 - t
  return {
    x: u * u * u * p0.x + 3 * u * u * t * c1.x + 3 * u * t * t * c2.x + t * t * t * p1.x,
    y: u * u * u * p0.y + 3 * u * u * t * c1.y + 3 * u * t * t * c2.y + t * t * t * p1.y
  }
}

// 叶片/火焰形：从基部沿方向收出尖端（背鳍、尾翎、肘毛共用）
function leafPath(ctx, bx, by, dirx, diry, len, wid, bend) {
  const px = -diry
  const py = dirx
  const tipx = bx + dirx * len + px * bend
  const tipy = by + diry * len + py * bend
  ctx.beginPath()
  ctx.moveTo(bx - px * wid * 0.5, by - py * wid * 0.5)
  ctx.quadraticCurveTo(
    bx + dirx * len * 0.45 + px * (wid * 0.55 + bend * 0.3),
    by + diry * len * 0.45 + py * (wid * 0.55 + bend * 0.3),
    tipx, tipy
  )
  ctx.quadraticCurveTo(
    bx + dirx * len * 0.45 - px * (wid * 0.55 - bend * 0.3),
    by + diry * len * 0.45 - py * (wid * 0.55 - bend * 0.3),
    bx + px * wid * 0.5, by + py * wid * 0.5
  )
  ctx.closePath()
}

/**
 * @param {HTMLCanvasElement} canvas 覆盖刊头的画布（调用方保证尺寸铺满）
 * @param {{ onArrive?: () => void }} hooks 龙抵达落款处时回调（外部在此刻开始签名）
 */
export function createInkDragon(canvas, { onArrive } = {}) {
  const ctx = canvas.getContext('2d')
  let W = 0
  let H = 0
  let segLen = 6
  let scene = {
    title: { cx: 220, cy: 90, rx: 190, ry: 62 }, // 绕题椭圆轨道
    anchor: { x: 600, y: 160 }, // 落款悬停点
    ink: '#262320', // 墨色（暗色主题由调用方换成浅色）
    paper: '#fafafa' // 纸色（眼睛/齿牙留白用）
  }
  let phase = 'prestart'
  let phaseStart = 0
  let running = false
  let rafId = 0
  let pauseStart = 0
  let points = []
  let fromPos = null
  let motes = []
  let lastMote = 0

  function resize(width, height) {
    const dpr = clamp(window.devicePixelRatio || 1, 1, 2)
    W = width
    H = height
    canvas.width = Math.round(width * dpr)
    canvas.height = Math.round(height * dpr)
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
    segLen = clamp(width / 200, 4.2, 6.6)
  }

  function setScene(next) {
    scene = { ...scene, ...next }
  }

  function resetBody(pos) {
    points = Array.from({ length: SEGMENTS }, () => ({ x: pos.x, y: pos.y }))
    motes = []
  }

  /* ---------------- 航迹 ---------------- */

  // 绕题：θ 从 π（轨道左端）起转 2.25 圈；前 30% 螺旋收紧并整体左移，龙从画外扫入
  function circlePos(k) {
    const { cx, cy, rx, ry } = scene.title
    const th = Math.PI + TOTAL_ANGLE * k
    const entry = Math.pow(1 - Math.min(k / 0.3, 1), 2)
    const spiral = 1 + 1.5 * entry
    return {
      x: cx + rx * spiral * Math.cos(th) - entry * W * 0.3,
      y: cy + ry * spiral * Math.sin(th) + Math.sin(th * 3) * 5
    }
  }

  // 俯冲：从轨道顶向右下方划弧，掠向落款处
  function toAnchorPos(k) {
    const a = scene.anchor
    return cubic(
      fromPos,
      { x: fromPos.x + 140, y: fromPos.y + 30 },
      { x: a.x - 200, y: a.y - 80 },
      a,
      easeInOut(k)
    )
  }

  // 悬停：锚点附近缓缓浮沉（用绝对时间，暂停恢复后略有相位跳变可接受）
  function hoverPos(now) {
    const a = scene.anchor
    return {
      x: a.x + Math.sin(now / 760) * 9 + Math.sin(now / 1900) * 7,
      y: a.y + Math.cos(now / 640) * 6
    }
  }

  // 飞走：慢起快收，向右上扶摇出画
  function leavePos(k) {
    return cubic(
      fromPos,
      { x: fromPos.x + 70, y: fromPos.y - 130 },
      { x: W * 0.86, y: -H * 0.5 },
      { x: W + 220, y: -180 },
      easeIn(k)
    )
  }

  /* ---------------- 状态机 ---------------- */

  function setPhase(next, now) {
    phase = next
    phaseStart = now
  }

  function startCycle(now) {
    resetBody(circlePos(0))
    setPhase('circle', now)
  }

  function frame(now) {
    if (!running) return
    const t = now - phaseStart
    let pos = null

    if (phase === 'prestart') {
      if (t >= PRESTART_MS) startCycle(now)
    } else if (phase === 'circle') {
      const k = t / CIRCLE_MS
      if (k >= 1) {
        fromPos = circlePos(1)
        setPhase('toAnchor', now)
        pos = fromPos
      } else {
        pos = circlePos(k)
      }
    } else if (phase === 'toAnchor') {
      const k = t / TO_ANCHOR_MS
      if (k >= 1) {
        setPhase('hover', now)
        pos = hoverPos(now)
        onArrive?.()
      } else {
        pos = toAnchorPos(k)
      }
    } else if (phase === 'hover') {
      pos = hoverPos(now)
    } else if (phase === 'leave') {
      const k = t / LEAVE_MS
      if (k >= 1) {
        setPhase('idle', now)
        ctx.clearRect(0, 0, W, H)
      } else {
        pos = leavePos(k)
      }
    } else if (phase === 'idle') {
      if (t >= IDLE_MS) startCycle(now)
    }

    if (pos) {
      followHead(pos)
      draw(now)
    }
    rafId = requestAnimationFrame(frame)
  }

  /* ---------------- 身体 ---------------- */

  // 距离约束跟随：每节拖在上一节身后固定节距处
  function followHead(pos) {
    points[0].x = pos.x
    points[0].y = pos.y
    for (let i = 1; i < SEGMENTS; i++) {
      const prev = points[i - 1]
      const p = points[i]
      const dx = p.x - prev.x
      const dy = p.y - prev.y
      const d = Math.hypot(dx, dy) || 0.0001
      p.x = prev.x + (dx / d) * segLen
      p.y = prev.y + (dy / d) * segLen
    }
  }

  // 绘制用点：在跟随链上叠加垂直正弦，游动摆尾（不污染跟随链本身）
  function swimPoints(now) {
    return points.map((p, i) => {
      if (i < 2) return p
      const prev = points[i - 1]
      const dx = p.x - prev.x
      const dy = p.y - prev.y
      const d = Math.hypot(dx, dy) || 1
      const amp = 0.8 + (i / SEGMENTS) * 4.6
      const off = Math.sin(now / 135 - i * 0.55) * amp
      return { x: p.x + (-dy / d) * off, y: p.y + (dx / d) * off }
    })
  }

  function radiusAt(i) {
    return lerp(segLen * 1.5, 0.9, Math.pow(i / (SEGMENTS - 1), 1.15))
  }

  /* ---------------- 绘制 ---------------- */

  function draw(now) {
    const pts = swimPoints(now)
    ctx.clearRect(0, 0, W, H)
    drawLegs(now, pts, true) // 远侧两腿（淡、小、靠后），衬出近侧
    drawBody(now, pts) // 墨身 + 鳞甲 + 尾翎
    drawLegs(now, pts, false) // 近侧两腿（浓）
    drawMane(now, pts) // 背脊火焰鳍 + 颈后发缕
    drawHead(now, pts) // 龙头
    drawMotes(now, pts) // 淡墨点
  }

  // 浓墨身：逐节描边（圆头相接），两遍法——主笔沉、副笔错位出飞白
  function drawBody(now, pts) {
    ctx.save()
    ctx.strokeStyle = scene.ink
    ctx.lineCap = 'round'
    ctx.lineJoin = 'round'
    for (let pass = 0; pass < 2; pass++) {
      ctx.globalAlpha = pass === 0 ? 0.88 : 0.2
      for (let i = SEGMENTS - 1; i > 0; i--) {
        const off = pass === 0 ? 0 : Math.sin(i * 2.7) * 1.7
        ctx.lineWidth = pass === 0 ? radiusAt(i) * 2 : radiusAt(i) * 0.85
        ctx.beginPath()
        ctx.moveTo(pts[i].x, pts[i].y + off)
        ctx.lineTo(pts[i - 1].x, pts[i - 1].y + off)
        ctx.stroke()
      }
    }

    // 鳞甲：逐节两笔弧鳞，左右交错
    ctx.globalAlpha = 0.22
    ctx.lineWidth = 0.9
    for (let i = 2; i < SEGMENTS - 1; i++) {
      const p = pts[i]
      const r = radiusAt(i)
      if (r < 1.6) break
      for (const sx of [-0.42, 0.42]) {
        ctx.beginPath()
        ctx.arc(p.x + sx * r + (i % 2 ? r * 0.2 : -r * 0.2), p.y - r * 0.12, r * 0.58, Math.PI * 0.12, Math.PI * 0.88)
        ctx.stroke()
      }
    }

    // 尾梢火焰翎：四叶扇开，随游动轻摆
    const tail = pts[SEGMENTS - 1]
    const pre = pts[SEGMENTS - 2]
    const tdx = tail.x - pre.x
    const tdy = tail.y - pre.y
    const td = Math.hypot(tdx, tdy) || 1
    ctx.fillStyle = scene.ink
    for (let l = 0; l < 4; l++) {
      const spread = (l - 1.5) * 0.5
      const wob = Math.sin(now / 170 + l * 1.2) * 0.14
      const cs = Math.cos(spread + wob)
      const sn = Math.sin(spread + wob)
      const dirx = (tdx / td) * cs - (tdy / td) * sn
      const diry = (tdx / td) * sn + (tdy / td) * cs
      ctx.globalAlpha = 0.68 - l * 0.08
      leafPath(ctx, tail.x, tail.y, dirx, diry, 9 + (l % 2) * 5, 4.6, (l - 1.5) * 1.6)
      ctx.fill()
    }
    ctx.restore()
  }

  /* ---------------- 四肢 ---------------- */

  // 四肢：髋 → 膝 → 踝 → 爪，上腿粗笔下腿细笔，四趾张开带勾；
  // 前腿向前探、后腿向后蹬，远侧两腿淡小靠后，缓蹬如踏云
  function drawLegs(now, pts, far) {
    const LEGS = far
      ? [[6, 1, Math.PI, false], [18, -1, 0, true]]
      : [[4, 1, 0, false], [16, -1, Math.PI, true]]
    ctx.save()
    ctx.strokeStyle = scene.ink
    ctx.fillStyle = scene.ink
    ctx.lineCap = 'round'
    ctx.lineJoin = 'round'
    for (const [idx, reach, gaitPhase, isRear] of LEGS) {
      const p = pts[idx]
      const q = pts[idx - 1]
      const dx = p.x - q.x
      const dy = p.y - q.y
      const d = Math.hypot(dx, dy) || 1
      const tx = dx / d
      const scale = far ? 0.78 : 1
      const alpha = far ? 0.34 : 0.88
      const gait = Math.sin(now / 230 + gaitPhase) * 2.2
      const L = segLen * (isRear ? 3.7 : 3.2) * scale
      // 远侧腿沿切线靠后错位，造成在身体另一侧的错落感
      const hip = {
        x: p.x + (far ? -tx * segLen * 1.2 : 0),
        y: p.y + radiusAt(idx) * (far ? -0.1 : 0.25)
      }
      const knee = { x: hip.x + reach * L * 0.3 + gait * 0.3, y: hip.y + L * 0.42 }
      const ankle = { x: hip.x + reach * L * 0.08 + gait, y: hip.y + L * 0.78 }
      const paw = { x: ankle.x + reach * L * 0.24 + gait * 0.4, y: ankle.y + L * 0.17 }

      // 后腿胯部隆起（大腿肌肉）
      if (isRear) {
        ctx.globalAlpha = alpha * 0.9
        ctx.beginPath()
        ctx.ellipse(hip.x + reach * 2, hip.y + L * 0.14, segLen * 1.5 * scale, segLen * 1.1 * scale, reach * 0.25, 0, Math.PI * 2)
        ctx.fill()
      }
      // 上腿粗笔（胯→膝）
      ctx.globalAlpha = alpha
      ctx.lineWidth = segLen * (isRear ? 1.3 : 1.05) * scale
      ctx.beginPath()
      ctx.moveTo(hip.x, hip.y)
      ctx.quadraticCurveTo(knee.x + reach * 2.5, knee.y - 2, knee.x, knee.y)
      ctx.stroke()
      // 下腿细笔（膝→踝→掌）
      ctx.lineWidth = segLen * 0.5 * scale
      ctx.beginPath()
      ctx.moveTo(knee.x, knee.y)
      ctx.quadraticCurveTo(ankle.x, ankle.y, paw.x, paw.y)
      ctx.stroke()
      // 肘后一撮毛
      ctx.globalAlpha = alpha * 0.55
      ctx.lineWidth = 1.1 * scale
      ctx.beginPath()
      ctx.moveTo(knee.x - reach * 1.5, knee.y + 1)
      ctx.quadraticCurveTo(knee.x - reach * 5, knee.y + 2.5, knee.x - reach * 7.5, knee.y + 5.5 + gait * 0.3)
      ctx.stroke()
      // 四趾张开，趾端带勾
      ctx.globalAlpha = alpha
      ctx.lineWidth = 1.15 * scale
      for (let cIdx = 0; cIdx < 4; cIdx++) {
        const spread = (cIdx - 1.5) * 0.34
        const tipX = paw.x + reach * (4 + Math.cos(spread) * 3)
        const tipY = paw.y + Math.sin(spread) * 4.2 + 2.4
        ctx.beginPath()
        ctx.moveTo(paw.x, paw.y)
        ctx.quadraticCurveTo(paw.x + reach * 3, paw.y + spread * 2, tipX, tipY)
        ctx.lineTo(tipX + reach * 1.7, tipY + 1.5)
        ctx.stroke()
      }
    }
    ctx.restore()
  }

  /* ---------------- 背鳍与鬃 ---------------- */

  // 背脊火焰鳍（叶片形，越近颈越长）+ 颈后三缕长发，衔接头部鬃势
  function drawMane(now, pts) {
    ctx.save()
    ctx.fillStyle = scene.ink
    ctx.strokeStyle = scene.ink
    ctx.lineCap = 'round'
    for (let i = 3; i < SEGMENTS - 2; i += 2) {
      const p = pts[i]
      const q = pts[i - 1]
      const dx = p.x - q.x
      const dy = p.y - q.y
      const d = Math.hypot(dx, dy) || 1
      // 鳍向：身体法线偏"上"，避免游动时翻到腹侧
      let mx = (-dy / d) * 0.45
      let my = (dx / d) * 0.45 - 0.62
      const m = Math.hypot(mx, my) || 1
      mx /= m
      my /= m
      const r = radiusAt(i)
      const len = r * 1.7 + 2.5 + Math.sin(now / 160 + i) * 1.6
      const back = -dx / d * len * 0.45 // 向后倒伏
      ctx.globalAlpha = 0.5 - (i / SEGMENTS) * 0.18
      leafPath(ctx, p.x, p.y - r * 0.3, mx, my, len, r * 0.9 + 1.5, back)
      ctx.fill()
    }
    // 颈后三缕长发，向后上方扬起
    for (let l = 0; l < 3; l++) {
      const p = pts[2 + l]
      const q = pts[1 + l]
      const dx = p.x - q.x
      const dy = p.y - q.y
      const d = Math.hypot(dx, dy) || 1
      const sway = Math.sin(now / 150 - l * 0.9) * 4
      const len = 13 - l * 2.5
      ctx.globalAlpha = 0.62 - l * 0.12
      ctx.lineWidth = 1.9 - l * 0.35
      ctx.beginPath()
      ctx.moveTo(p.x, p.y - radiusAt(2 + l) * 0.4)
      ctx.quadraticCurveTo(
        p.x - (dx / d) * len * 0.4 - 2, p.y - len * 0.75 + sway * 0.3,
        p.x - (dx / d) * len * 0.9 + sway * 0.4, p.y - len + sway
      )
      ctx.stroke()
    }
    ctx.restore()
  }

  /* ---------------- 龙头 ---------------- */

  // 龙头：长吻张口露齿、双杈鹿角、浓眉丹凤眼、冠鬃后扬、颔下长髯、两根长须卷出
  function drawHead(now, pts) {
    const head = pts[0]
    const neck = pts[1]
    const ang = Math.atan2(head.y - neck.y, head.x - neck.x)
    const R = segLen * 1.9
    ctx.save()
    ctx.translate(head.x, head.y)
    ctx.rotate(ang)
    if (Math.cos(ang) < 0) ctx.scale(1, -1) // 向左飞时镜像翻转，脸始终朝上不倒立
    ctx.strokeStyle = scene.ink
    ctx.fillStyle = scene.ink
    ctx.lineCap = 'round'
    ctx.lineJoin = 'round'

    // 颅顶
    ctx.globalAlpha = 0.92
    ctx.beginPath()
    ctx.ellipse(-R * 0.18, -R * 0.12, R * 0.98, R * 0.72, 0, 0, Math.PI * 2)
    ctx.fill()
    // 上颚长吻（粗笔挑出，鼻端微翘）
    ctx.lineWidth = R * 0.5
    ctx.beginPath()
    ctx.moveTo(R * 0.25, -R * 0.3)
    ctx.quadraticCurveTo(R * 0.95, -R * 0.32, R * 1.5, -R * 0.18)
    ctx.stroke()
    // 鼻端隆起 + 鼻孔
    ctx.beginPath()
    ctx.ellipse(R * 1.52, -R * 0.2, R * 0.3, R * 0.24, -0.15, 0, Math.PI * 2)
    ctx.fill()
    ctx.globalAlpha = 0.55
    ctx.fillStyle = scene.paper
    ctx.beginPath()
    ctx.arc(R * 1.62, -R * 0.26, R * 0.055, 0, Math.PI * 2)
    ctx.fill()
    ctx.fillStyle = scene.ink

    // 下颚（与上颚错开成张口势）+ 唇线
    ctx.globalAlpha = 0.9
    ctx.lineWidth = R * 0.3
    ctx.beginPath()
    ctx.moveTo(R * 0.3, R * 0.4)
    ctx.quadraticCurveTo(R * 0.85, R * 0.42, R * 1.28, R * 0.26)
    ctx.stroke()
    ctx.lineWidth = R * 0.09
    ctx.globalAlpha = 0.85
    ctx.beginPath()
    ctx.moveTo(R * 0.45, R * 0.08)
    ctx.quadraticCurveTo(R * 1.0, R * 0.12, R * 1.45, -R * 0.02)
    ctx.stroke()

    // 齿：上颚两枚、下颚一枚，纸色三角留出
    ctx.fillStyle = scene.paper
    ctx.globalAlpha = 0.95
    for (const [fx, fy, dir] of [[R * 1.12, R * 0.02, 1], [R * 0.82, R * 0.06, 1], [R * 1.02, R * 0.2, -1]]) {
      ctx.beginPath()
      ctx.moveTo(fx - R * 0.07, fy)
      ctx.lineTo(fx + R * 0.07, fy)
      ctx.lineTo(fx, fy + dir * R * 0.17)
      ctx.closePath()
      ctx.fill()
    }
    ctx.fillStyle = scene.ink

    // 鹿角：双杈三分叉，向后上方伸展，枯笔渐细
    for (const [bx, by, s] of [[-R * 0.28, -R * 0.66, 1], [-R * 0.68, -R * 0.48, 0.62]]) {
      ctx.globalAlpha = 0.92
      ctx.lineWidth = R * 0.15 * s
      ctx.beginPath()
      ctx.moveTo(bx, by)
      ctx.quadraticCurveTo(bx - R * 0.55 * s, by - R * 0.95 * s, bx - R * 0.5 * s, by - R * 1.55 * s)
      ctx.stroke()
      ctx.lineWidth = R * 0.09 * s
      ctx.beginPath()
      ctx.moveTo(bx - R * 0.32 * s, by - R * 0.62 * s)
      ctx.lineTo(bx - R * 0.88 * s, by - R * 0.88 * s)
      ctx.moveTo(bx - R * 0.44 * s, by - R * 1.02 * s)
      ctx.lineTo(bx - R * 0.92 * s, by - R * 1.3 * s)
      ctx.stroke()
    }

    // 浓眉 + 丹凤眼（纸色杏仁留白 + 墨瞳）
    ctx.globalAlpha = 0.95
    ctx.lineWidth = R * 0.15
    ctx.beginPath()
    ctx.moveTo(-R * 0.02, -R * 0.56)
    ctx.quadraticCurveTo(R * 0.42, -R * 0.78, R * 0.76, -R * 0.46)
    ctx.stroke()
    ctx.globalAlpha = 1
    ctx.fillStyle = scene.paper
    ctx.beginPath()
    ctx.ellipse(R * 0.4, -R * 0.32, R * 0.22, R * 0.13, -0.18, 0, Math.PI * 2)
    ctx.fill()
    ctx.fillStyle = scene.ink
    ctx.beginPath()
    ctx.arc(R * 0.46, -R * 0.33, R * 0.07, 0, Math.PI * 2)
    ctx.fill()

    // 冠鬃五缕，从颅顶/颈后向后扬起
    for (let l = 0; l < 5; l++) {
      const bx = -R * (0.35 + l * 0.16)
      const by = -R * (0.55 - l * 0.26)
      const sway = Math.sin(now / 155 + l * 1.1) * R * 0.12
      const len = R * (1.7 - l * 0.14)
      ctx.globalAlpha = 0.72 - l * 0.08
      ctx.lineWidth = 2.1 - l * 0.22
      ctx.beginPath()
      ctx.moveTo(bx, by)
      ctx.quadraticCurveTo(
        bx - len * 0.45, by - len * 0.28 + sway * 0.4,
        bx - len, by - len * 0.32 + sway
      )
      ctx.stroke()
    }

    // 颊鳍三刺，从腮后扇出
    ctx.globalAlpha = 0.6
    ctx.lineWidth = 1.3
    for (let f = 0; f < 3; f++) {
      const fa = 0.5 + f * 0.38
      ctx.beginPath()
      ctx.moveTo(-R * 0.72, R * 0.18)
      ctx.quadraticCurveTo(
        -R * (0.72 + Math.cos(fa) * 0.5), R * (0.18 + Math.sin(fa) * 0.5),
        -R * (0.72 + Math.cos(fa) * 0.95), R * (0.18 + Math.sin(fa) * 0.95)
      )
      ctx.stroke()
    }

    // 颔下长髯两缕
    for (let l = 0; l < 2; l++) {
      const swayL = Math.sin(now / 165 + l * 1.4) * 3
      ctx.globalAlpha = 0.55 - l * 0.14
      ctx.lineWidth = 1.5 - l * 0.4
      ctx.beginPath()
      ctx.moveTo(R * (0.55 - l * 0.35), R * 0.5)
      ctx.quadraticCurveTo(
        R * (0.1 - l * 0.4), R * (0.95 + l * 0.15),
        -R * (0.7 + l * 0.5), R * 0.75 + swayL
      )
      ctx.stroke()
    }

    // 两根长须，从吻端向后卷出（上须扬、下须垂）
    const sway = Math.sin(now / 170) * R * 0.14
    const sway2 = Math.cos(now / 230) * R * 0.12
    ctx.globalAlpha = 0.82
    ctx.lineWidth = 1.4
    ctx.beginPath()
    ctx.moveTo(R * 1.66, -R * 0.12)
    ctx.bezierCurveTo(R * 2.3, -R * 0.85 + sway, R * 1.0, -R * 1.75 + sway, -R * 1.1, -R * 1.3 + sway * 1.5)
    ctx.moveTo(R * 1.62, R * 0.06)
    ctx.bezierCurveTo(R * 2.4, R * 0.5 + sway2, R * 1.3, R * 1.35 + sway2, -R * 0.9, R * 1.0 + sway2 * 1.6)
    ctx.stroke()

    ctx.restore()
  }

  // 墨点：游过处散落的淡墨，向后上方飘散
  function drawMotes(now, pts) {
    if (now - lastMote > 110 && phase !== 'idle' && phase !== 'prestart') {
      lastMote = now
      const src = pts[2 + Math.floor(Math.random() * (SEGMENTS - 4))]
      motes.push({
        x: src.x,
        y: src.y,
        vx: -0.2 - Math.random() * 0.35,
        vy: -0.15 - Math.random() * 0.35,
        life: 1,
        size: 0.7 + Math.random() * 1.6
      })
    }
    motes = motes.filter((s) => (s.life -= 0.02) > 0)
    ctx.fillStyle = scene.ink
    for (const s of motes) {
      s.x += s.vx
      s.y += s.vy
      ctx.globalAlpha = s.life * 0.26
      ctx.fillRect(s.x, s.y, s.size, s.size)
    }
    ctx.globalAlpha = 1
  }

  /* ---------------- 对外 ---------------- */

  function start() {
    if (running) return
    running = true
    setPhase('prestart', performance.now())
    rafId = requestAnimationFrame(frame)
  }

  function stop() {
    running = false
    cancelAnimationFrame(rafId)
    ctx.clearRect(0, 0, W, H)
  }

  // 刊头滚出视口 / 页签隐藏时暂停；恢复时补齐暂停耗时，时间线不跳变
  function pause() {
    if (!running) return
    running = false
    cancelAnimationFrame(rafId)
    pauseStart = performance.now()
  }

  function resume() {
    if (running) return
    running = true
    phaseStart += performance.now() - pauseStart
    rafId = requestAnimationFrame(frame)
  }

  // 签名静置结束，外部唤龙飞走（仅悬停阶段有效）
  function leave() {
    if (phase !== 'hover') return
    fromPos = hoverPos(performance.now())
    setPhase('leave', performance.now())
  }

  return { start, stop, pause, resume, leave, resize, setScene }
}
