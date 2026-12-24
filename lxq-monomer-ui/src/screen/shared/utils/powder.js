/* ============================================================
   粉末随风散去引擎 —— 签名落款散去 / 整页退出登录共用
   裸眼 3D 观感来自 z 深度：近处粒子更大更快、远处更小更慢，
   风从左侧扫入（x 越大起动越晚），湍流用正弦噪声近似。
   ============================================================ */

/** 采样源画布为粒子（只取不透明像素，按 stride 跳采） */
function sampleParticles(source, { stride = 3, maxSize = 2.4 } = {}) {
  const { width, height } = source
  const ctx = source.getContext('2d')
  const { data } = ctx.getImageData(0, 0, width, height)
  const particles = []
  for (let y = 0; y < height; y += stride) {
    for (let x = 0; x < width; x += stride) {
      const i = (y * width + x) * 4
      if (data[i + 3] < 128) continue
      particles.push({
        x, y,
        color: `rgb(${data[i]},${data[i + 1]},${data[i + 2]})`,
        // z：0.55（远）~1.25（近），驱动尺寸/速度/先后，形成纵深
        z: 0.55 + Math.random() * 0.7,
        size: 0.8 + Math.random() * maxSize,
        seed: Math.random() * Math.PI * 2,
        alpha: 1
      })
    }
  }
  return particles
}

/**
 * 在目标 canvas 上播放"随风散去"动画。
 * @returns {Promise<void>} 动画播完 resolve
 */
export function runPowder({ canvas, source, duration = 1500, stride = 3, sweep = 420, signal }) {
  if (signal?.aborted) return Promise.resolve()
  let particles
  try {
    particles = sampleParticles(source, { stride })
  } catch {
    // 画布被跨域图片污染（getImageData SecurityError）等：跳过动画，不阻塞调用方
    return Promise.resolve()
  }
  if (!particles.length) return Promise.resolve()

  const ctx = canvas.getContext('2d')
  const { width, height } = canvas
  const start = performance.now()

  return new Promise((resolve) => {
    let frameId
    function finish() {
      cancelAnimationFrame(frameId)
      signal?.removeEventListener('abort', finish)
      ctx.clearRect(0, 0, width, height)
      resolve()
    }
    function frame(now) {
      const t = now - start
      ctx.clearRect(0, 0, width, height)
      let alive = 0

      for (const p of particles) {
        // 风扫：粒子 x 越大（越靠右）起飞越晚
        const local = (t - (p.x / width) * sweep) / duration
        if (local < 0) {
          // 未起飞：原位绘制
          ctx.globalAlpha = p.alpha
          ctx.fillStyle = p.color
          ctx.fillRect(p.x, p.y, p.size, p.size)
          alive++
          continue
        }
        const e = Math.min(local, 1)
        // 湍流：横向风 + 正弦扰动 + 轻微上升，z 越大飞得越快越远
        const gust = Math.sin(p.seed + e * 6.2) * 14 * e
        const vx = (2.2 + p.z * 2.6) * e * 60 * 0.016
        const vy = (-0.9 + Math.sin(p.seed * 2 + e * 4) * 0.5) * p.z * e * 60 * 0.016
        p.x += vx * p.z
        p.y += vy + gust * 0.02
        // 深度缩放：远处粒子散开后缩得更小
        const size = p.size * p.z * (1 - e * 0.45)
        p.alpha = 1 - e * e
        if (p.alpha > 0.01 && p.x < width + 20 && p.y > -20) {
          alive++
          ctx.globalAlpha = p.alpha
          ctx.fillStyle = p.color
          ctx.fillRect(p.x, p.y, size, size)
        }
      }

      ctx.globalAlpha = 1
      if (alive > 0 && t < duration + sweep + 400) {
        frameId = requestAnimationFrame(frame)
      } else {
        finish()
      }
    }
    signal?.addEventListener('abort', finish, { once: true })
    frameId = requestAnimationFrame(frame)
  })
}

/**
 * 反向：粉末从风的来向倒卷回流，重新聚成画面（用于进入新页）。
 * 粒子起点 = 目标点 + 风向位移与湍流扰动，easeOut 归位，alpha 淡入。
 * @returns {Promise<void>} 动画播完 resolve
 */
export function runGather({ canvas, source, duration = 1300, stride = 4, sweep = 420 }) {
  let particles
  try {
    particles = sampleParticles(source, { stride })
  } catch {
    return Promise.resolve()
  }
  if (!particles.length) return Promise.resolve()

  const ctx = canvas.getContext('2d')
  const { width, height } = canvas
  for (const p of particles) {
    const drift = 80 + p.z * 130 + Math.random() * 60
    p.sx = p.x + drift
    p.sy = p.y - (16 + Math.random() * 42) * p.z + Math.sin(p.seed) * 18
  }
  const start = performance.now()

  return new Promise((resolve) => {
    function frame(now) {
      const t = now - start
      ctx.clearRect(0, 0, width, height)
      let done = true

      for (const p of particles) {
        // 与散去同向的风扫节奏：右侧粒子仍然后动，观感才"顺"
        const local = (t - (p.x / width) * sweep) / duration
        if (local < 0) { done = false; continue }
        const e = Math.min(local, 1)
        if (e < 1) done = false
        const ease = 1 - Math.pow(1 - e, 3)
        const x = p.sx + (p.x - p.sx) * ease
        const y = p.sy + (p.y - p.sy) * ease
        ctx.globalAlpha = e
        ctx.fillStyle = p.color
        const size = p.size * p.z * (0.55 + 0.45 * ease)
        ctx.fillRect(x, y, size, size)
      }

      ctx.globalAlpha = 1
      if (!done) {
        requestAnimationFrame(frame)
      } else {
        resolve()
      }
    }
    requestAnimationFrame(frame)
  })
}

/** 把一组 SVG path 数据描边 rasterize 到离屏 canvas（签名笔迹用） */
export function rasterizeStrokes({ paths, viewBox, cssWidth, cssHeight, strokeStyle, strokeWidth, scale = 2 }) {
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(cssWidth * scale)
  canvas.height = Math.round(cssHeight * scale)
  const ctx = canvas.getContext('2d')
  ctx.scale((cssWidth * scale) / viewBox[2], (cssHeight * scale) / viewBox[3])
  ctx.strokeStyle = strokeStyle
  ctx.lineWidth = strokeWidth
  ctx.lineCap = 'round'
  ctx.lineJoin = 'round'
  for (const d of paths) ctx.stroke(new Path2D(d))
  return canvas
}

/** html2canvas-pro 懒加载截全页（3s 超时降级），失败时返回 null 由调用方降级 */
export async function snapshotPage(scale = 0.5) {
  try {
    // 必须用 pro 版：html2canvas 1.4.1 不认 color-mix/oklch，遇到现代 CSS 颜色直接抛错
    const { default: html2canvas } = await import('html2canvas-pro')
    return await Promise.race([
      html2canvas(document.getElementById('app') || document.body, {
        backgroundColor: '#ffffff',
        scale,
        logging: false,
        useCORS: true
      }),
      new Promise((resolve) => window.setTimeout(() => resolve(null), 3000))
    ])
  } catch {
    return null
  }
}

export const prefersReducedMotion = () =>
  window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
