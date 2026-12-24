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
