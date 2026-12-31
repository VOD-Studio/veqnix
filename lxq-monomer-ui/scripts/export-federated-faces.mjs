// 从前端实际动画导出跨站资源。在 UI 目录安装 sharp@0.35.6（无需保存依赖）后运行。
import { mkdir, writeFile } from 'node:fs/promises'
import { chromium } from 'playwright'
import { createServer } from 'vite'
import sharp from 'sharp'
import { faces } from '../src/screen/features/im/faces/catalog.js'
import { tracks } from '../src/screen/features/im/faces/tracks.js'

const out = '../lxq-modules/lxq-modules-im/src/main/resources/im-faces'
const size = 128, columns = 12, frames = 16
await mkdir(out, { recursive: true })
const server = await createServer({ server: { host: '127.0.0.1', open: false, hmr: false }, optimizeDeps: { entries: [], include: ['vue'] }, configFile: false })
await server.listen()
const browser = await chromium.launch({ headless: true, executablePath: process.env.LXQ_BROWSER_EXECUTABLE })
try {
  const page = await browser.newPage({ viewport: { width: columns * size, height: Math.ceil(faces.length / columns) * size } })
  await page.route('**/export.html', route => route.fulfill({ contentType: 'text/html', body: '<!doctype html><body></body>' }))
  await page.goto(server.resolvedUrls.local[0] + 'export.html')
  await page.evaluate(() => { window.waitForDecode = window.setTimeout })
  await page.clock.install({ time: 0 })
  await page.clock.pauseAt(1000)
  await page.evaluate(async ({ size, columns }) => {
    const { faces } = await import('/src/screen/features/im/faces/catalog.js')
    const { vFace, playFace } = await import('/src/screen/features/im/faces/render.js')
    document.body.style.cssText = 'margin:0;display:grid;grid-template-columns:repeat(' + columns + ',1fr)'
    for (const face of faces) {
      const box = document.createElement('div')
      box.style.cssText = 'display:grid;place-items:center;overflow:hidden;height:' + size + 'px;--face-size:104px'
      const icon = document.createElement('span')
      box.append(icon)
      document.body.append(box)
      vFace.mounted(icon, { value: face })
    }
    const sheets = [...new Set(faces.map(f => f.sheet).filter(s => s !== 'prop'))]
    await Promise.all(sheets.flatMap(s => [s, s+'2'].map(async name => {
      const img = new Image()
      img.src = '/src/screen/features/im/faces/art/' + name + '.webp'
      await img.decode()
    })))
    document.querySelectorAll('.im-face').forEach(icon => playFace(icon))
  }, { size, columns })
  await page.evaluate(async () => {
    for (let i = 0; i < 100; i++) {
      if ([...document.querySelectorAll('.im-face:not([data-sheet=prop])')].every(el => el.getAnimations({ subtree:true }).length === 3)) return
      await new Promise(resolve => window.waitForDecode(resolve, 20))
    }
    throw new Error('表情图集未加载')
  })
  await page.evaluate(() => {
    window.cycles = Array.from(document.querySelectorAll('.im-face'), el => el.getAnimations({ subtree:true }))
    for (const a of cycles.flat()) a.pause()
  })
  const sheets = []
  for (let frame = 0; frame < frames; frame++) {
    await page.evaluate(fraction => {
      for (const group of cycles) {
        const duration = Math.max(...group.map(a => a.effect.getComputedTiming().endTime))
        for (const a of group) a.currentTime = duration * fraction
      }
    }, frame / frames)
    const sheet = await page.screenshot({ omitBackground:true })
    sheets.push(await sharp(sheet).ensureAlpha().raw().toBuffer())
  }
  const manifest = {}
  for (const [i, face] of faces.entries()) {
    const name = face.sheet + '-' + face.cell
    const pixels = Buffer.alloc(frames * size * size * 4)
    for (const [frame, sheet] of sheets.entries()) {
      for (let y = 0; y < size; y++) {
        const start = ((Math.floor(i / columns) * size + y) * columns + i % columns) * size * 4
        sheet.copy(pixels, (frame * size + y) * size * 4, start, start + size * 4)
      }
    }
    const delay = Array(frames).fill(Math.round((tracks[face.motion]?.[0] || 1500) / frames))
    delay[0] += 600
    await sharp(pixels, { raw: { width:size, height:size * frames, channels:4, pageHeight:size } })
      .webp({ quality: 78, loop: 0, delay }).toFile(out + '/' + name + '.webp')
    manifest[face.token] = name
  }
  await writeFile(out + '/catalog.json', JSON.stringify(manifest, null, 2) + '\n')
} finally {
  await browser.close()
  await server.close()
}
