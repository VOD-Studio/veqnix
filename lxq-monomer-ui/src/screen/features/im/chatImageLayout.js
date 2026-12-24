// 容器保留图片比例。极端长宽比仅扩大点击区域，内部图片始终 contain。
export function chatImageLayout(item, natural) {
  const source = item?.width > 0 && item?.height > 0 ? item : natural
  const ratio = source?.width / source?.height
  const known = Number.isFinite(ratio) && ratio > 0
  const label = ratio < .35 ? '长图' : ratio > 2.8 ? '宽图' : ''
  const [width, height, phoneWidth, phoneHeight, vw] = !known ? [180, 135, 180, 135, 60]
    : ratio > 1.2 ? [300, 220, 260, 200, 68]
    : ratio < .8 ? [220, 320, 210, 280, 56]
    : [240, 240, 220, 220, 60]
  const aspect = known ? ratio : 4 / 3
  function fit(w, h) {
    const fitted = Math.min(w, h * aspect)
    const boxWidth = Math.max(label ? 76 : 0, fitted)
    return { width: boxWidth + 'px', ratio: boxWidth / Math.max(label ? 68 : 0, fitted / aspect) }
  }
  const desktop = fit(width, height)
  const phone = fit(phoneWidth, phoneHeight)
  return {
    label: known ? label : '',
    style: {
      '--photo-width': desktop.width,
      '--photo-ratio': desktop.ratio,
      '--photo-mobile-width': 'min(' + phone.width + ', ' + vw + 'vw)',
      '--photo-mobile-ratio': phone.ratio
    }
  }
}

export function naturalSize(image) {
  return { width: image.naturalWidth, height: image.naturalHeight }
}
