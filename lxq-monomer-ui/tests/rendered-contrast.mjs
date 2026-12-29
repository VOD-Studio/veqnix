import assert from 'node:assert/strict'

export function relativeLuminance(rgb) {
  const channels = rgb.slice(0, 3).map((channel) => {
    const srgb = channel / 255
    return srgb <= 0.04045 ? srgb / 12.92 : ((srgb + 0.055) / 1.055) ** 2.4
  })
  return channels[0] * 0.2126 + channels[1] * 0.7152 + channels[2] * 0.0722
}

function mix(front, back) {
  const alpha = front[3] / 255
  return front.slice(0, 3).map((channel, index) => alpha * channel + (1 - alpha) * back[index]).concat(255)
}

function contrast(front, back) {
  const luminance = [relativeLuminance(mix(front, back)), relativeLuminance(back)]
  return (Math.max(...luminance) + 0.05) / (Math.min(...luminance) + 0.05)
}

export async function measure(page, definitions) {
  const samples = await page.evaluate((definitions) => {
    // Let Chromium resolve CSS Color 4 and blend each actual ancestor background on the same sRGB canvas.
    const canvas = document.createElement('canvas')
    canvas.width = canvas.height = 1
    const pixel = canvas.getContext('2d', { willReadFrequently: true })
    const paint = (color) => {
      pixel.fillStyle = 'transparent'
      pixel.fillStyle = color
      pixel.fillRect(0, 0, 1, 1)
    }
    const read = () => Array.from(pixel.getImageData(0, 0, 1, 1).data)
    return definitions.map(({ label, selector, pseudo, property = 'color', parent, keyboardFocus, minimum }) => {
      const node = document.querySelector(selector)
      if (!node) throw new Error(`Missing visible sample: ${selector}`)
      const ancestors = []
      for (let element = parent ? node.parentElement : node; element; element = element.parentElement) ancestors.unshift(element)
      pixel.clearRect(0, 0, 1, 1)
      paint('#ffffff')
      ancestors.forEach((element) => paint(getComputedStyle(element).backgroundColor))
      const back = read()
      const computed = getComputedStyle(node, pseudo)
      const color = computed[property]
      pixel.clearRect(0, 0, 1, 1)
      paint(color)
      const front = read()
      let visible
      if (property === 'outlineColor') {
        visible = computed.outlineStyle !== 'none' && parseFloat(computed.outlineWidth) >= 1
          && (!keyboardFocus || node.matches(':focus-visible'))
      }
      return { label, color, front, back, minimum, visible }
    })
  }, definitions)
  for (const sample of samples) {
    const ratio = contrast(sample.front, sample.back)
    assert.ok(sample.visible !== false && ratio >= sample.minimum,
      `${sample.label} = ${ratio.toFixed(3)}:1, minimum ${sample.minimum}:1, ${sample.color} on rgb(${sample.back.slice(0, 3).join(',')})`)
  }
  return samples.map(({ label, front, back }) => `${label} ${contrast(front, back).toFixed(2)}`).join('，')
}

// A moving backdrop can be a sibling rather than an ancestor of the text.
// Sample the rendered gradient across the whole label with only the glyphs hidden.
export async function measureLabelBackdrop(page, selector, minimum) {
  const label = page.locator(selector)
  await label.waitFor({ state: 'visible' })
  const color = await label.evaluate(node => getComputedStyle(node).color)
  const png = await label.screenshot({
    animations: 'disabled', scale: 'css',
    style: selector + ' { color: transparent !important; text-shadow: none !important }'
  })
  const { front, pixels } = await page.evaluate(async ({ data, color }) => {
    const img = new Image()
    img.src = 'data:image/png;base64,' + data
    await img.decode()
    const canvas = document.createElement('canvas')
    canvas.width = img.width
    canvas.height = img.height
    const ctx = canvas.getContext('2d')
    ctx.fillStyle = color
    ctx.fillRect(0, 0, 1, 1)
    const front = [...ctx.getImageData(0, 0, 1, 1).data]
    ctx.drawImage(img, 0, 0)
    return { front, pixels: [...ctx.getImageData(0, 0, img.width, img.height).data] }
  }, { data: png.toString('base64'), color })
  let ratio = Infinity
  for (let i = 0; i < pixels.length; i += 4) ratio = Math.min(ratio, contrast(front, pixels.slice(i, i + 4)))
  assert.ok(Number.isFinite(ratio) && ratio >= minimum, selector + ' contrast ' + ratio + ', minimum ' + minimum)
  return ratio.toFixed(2)
}
