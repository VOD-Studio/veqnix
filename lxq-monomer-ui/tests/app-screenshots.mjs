import fs from 'node:fs'
import path from 'node:path'

const SHOT_DIR = process.env.VEQNIX_SHOTS || ''
export async function maybeShot(page, name) {
  if (!SHOT_DIR) return
  fs.mkdirSync(SHOT_DIR, { recursive: true })
  if (!name.includes('slide-mid')) {
    await page.evaluate(async () => {
      await document.fonts.ready
      await Promise.race([Promise.allSettled(Array.from(document.images, img => img.decode())), new Promise(resolve => setTimeout(resolve, 550))])
    })
    await page.waitForTimeout(320)
  }
  await page.screenshot({ path: path.join(SHOT_DIR, `${name}.png`) })
}
