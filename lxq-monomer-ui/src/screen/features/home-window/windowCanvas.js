function fitCanvas(context, width, height, scale, limit) {
  const ratio = Math.min(scale, limit / Math.max(width, height))
  const canvas = context.canvas
  canvas.width = Math.max(1, Math.round(width * ratio))
  canvas.height = Math.max(1, Math.round(height * ratio))
  context.setTransform(canvas.width / width, 0, 0, canvas.height / height, 0, 0)
}

function drawLandscape(context, width, height, image) {
  context.clearRect(0, 0, width, height)
  if (!image) return

  const scale = Math.max(width / image.naturalWidth, height / image.naturalHeight)
  const drawWidth = image.naturalWidth * scale
  const drawHeight = image.naturalHeight * scale
  context.globalAlpha = .34
  // Blur the small backing image once so scrolling does not filter the viewport.
  context.filter = 'blur(2px)'
  context.drawImage(image, (width - drawWidth) * .8, (height - drawHeight) * .7, drawWidth, drawHeight)
  context.filter = 'none'
  context.globalAlpha = 1
}

function drawMist(context, width, height) {
  const mist = context.createLinearGradient(0, height * .15, width, height * .85)
  mist.addColorStop(0, 'rgba(235, 240, 226, .56)')
  mist.addColorStop(.44, 'rgba(253, 247, 234, .22)')
  mist.addColorStop(1, 'rgba(255, 250, 241, .70)')
  context.fillStyle = mist
  context.fillRect(0, 0, width, height)

  const bank = context.createRadialGradient(width * .18, height * .62, 0, width * .18, height * .62, Math.max(width, height) * .52)
  bank.addColorStop(0, 'rgba(210, 218, 200, .25)')
  bank.addColorStop(1, 'rgba(210, 218, 200, 0)')
  context.fillStyle = bank
  context.fillRect(0, 0, width, height)
}

function drawCondensation(context, width, height) {
  let seed = Math.trunc(width * 39 + height * 71)
  function next() {
    seed = (Math.imul(1664525, seed) + 1013904223) >>> 0
    return seed / 0x100000000
  }

  const count = Math.min(84, Math.max(30, Math.round((width * height) / 13500)))
  const margin = Math.min(200, width * .18)
  for (let index = 0; index < count; index++) {
    const edge = next() * margin
    const x = index % 2 ? width - edge : edge
    const y = next() * height
    const radius = 1 + next() ** 2 * 2.6

    context.beginPath()
    context.ellipse(x, y, radius, radius * 1.25, -.18, 0, Math.PI * 2)
    context.fillStyle = 'rgba(253, 250, 241, .46)'
    context.fill()
    context.strokeStyle = 'rgba(106, 118, 99, .20)'
    context.lineWidth = .95
    context.stroke()

    context.beginPath()
    context.ellipse(x - radius * .24, y - radius * .32, radius * .4, radius * .19, -.32, 0, Math.PI * 2)
    context.fillStyle = 'rgba(255, 254, 248, .53)'
    context.fill()
  }
}

function eraseStrokes(context, strokes, passes) {
  context.save()
  context.globalCompositeOperation = 'destination-out'
  context.lineCap = 'round'
  context.lineJoin = 'round'
  context.beginPath()
  for (const { from, to } of strokes) {
    context.moveTo(from.x, from.y)
    context.lineTo(to.x, to.y)
  }
  for (const [width, opacity] of passes) {
    context.lineWidth = width
    context.strokeStyle = `rgba(0, 0, 0, ${opacity})`
    context.stroke()
  }
  context.restore()
}

export function createWindowCanvas(layers) {
  const scene = layers.scene.getContext('2d')
  const fog = layers.fog.getContext('2d')
  const glass = layers.glass.getContext('2d')
  if (!scene || !fog || !glass) return null

  let width = 0
  let height = 0

  return {
    resize(nextWidth, nextHeight, image) {
      width = nextWidth
      height = nextHeight
      fitCanvas(scene, width, height, .34, 512)
      fitCanvas(fog, width, height, .47, 720)
      fitCanvas(glass, width, height, .6, 920)
      drawLandscape(scene, width, height, image)
      drawMist(fog, width, height)
      drawCondensation(glass, width, height)
    },
    setLandscape(image) {
      if (width && height) drawLandscape(scene, width, height, image)
    },
    wipe(strokes) {
      eraseStrokes(fog, strokes, [[96, .14], [78, .27], [60, .48], [42, .8]])
      eraseStrokes(glass, strokes, [[72, .7], [48, .93]])
    },
    restoreMist() {
      if (!width || !height) return
      fog.clearRect(0, 0, width, height)
      glass.clearRect(0, 0, width, height)
      drawMist(fog, width, height)
      drawCondensation(glass, width, height)
    }
  }
}
