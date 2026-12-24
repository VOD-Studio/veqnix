// 门户头像裁剪（用户中心与 IM 资料卡共用）：居中方形裁到 512×512，
// png/webp 保原类型、其余转 JPEG（质量 0.88）；webp 编码失败自动降级 JPEG。

function loadImage(file) {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file)
    const image = new Image()
    image.onload = () => { URL.revokeObjectURL(url); resolve(image) }
    image.onerror = () => { URL.revokeObjectURL(url); reject(new Error('图片读取失败')) }
    image.src = url
  })
}

/**
 * 头像居中方裁。
 * @param {File} file 原始图片文件
 * @returns {Promise<File>} 裁剪后的 512×512 方形头像文件
 */
export async function squareCropAvatar(file) {
  const image = await loadImage(file)
  const side = Math.min(image.naturalWidth, image.naturalHeight)
  const canvas = document.createElement('canvas')
  canvas.width = 512; canvas.height = 512
  const context = canvas.getContext('2d')
  context.drawImage(image, (image.naturalWidth - side) / 2, (image.naturalHeight - side) / 2, side, side, 0, 0, 512, 512)
  let type = file.type === 'image/png' ? 'image/png' : file.type === 'image/webp' ? 'image/webp' : 'image/jpeg'
  let blob = await new Promise((resolve) => canvas.toBlob(resolve, type, .88))
  if (!blob && type === 'image/webp') {
    type = 'image/jpeg'
    blob = await new Promise((resolve) => canvas.toBlob(resolve, type, .88))
  }
  if (!blob) throw new Error('头像裁剪失败')
  const extension = type.split('/')[1].replace('jpeg', 'jpg')
  return new File([blob], `avatar.${extension}`, { type })
}
