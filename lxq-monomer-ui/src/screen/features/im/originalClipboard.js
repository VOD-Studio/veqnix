import { shallowRef } from 'vue'
import { getToken } from '@/screen/shared/api/token'
import { supports } from '@/screen/shared/native'
import { copyNativeImage } from '@/screen/shared/nativeFiles'

// 浏览器和输入法可能把剪贴板图片转为静态 PNG。仅对当前账号最近一次复制保留原件。
export const copiedPicture = shallowRef(null)
let expiry
let sequence = 0

export function pastedOriginal(data) {
  const item = copiedPicture.value
  if (!item || item.account !== getToken() || Date.now() >= item.until) {
    copiedPicture.value = null
    return null
  }
  if (data && !data.getData?.('text/html')?.includes(item.marker)) return null
  return item.file
}

export async function copyOriginal(src) {
  const url = new URL(src, location.href)
  if (url.origin !== location.origin || url.pathname.includes('/file/thumb/')) throw new Error()
  const request = ++sequence
  const account = getToken()
  const response = await fetch(url, { mode: 'same-origin' })
  if (!response.ok) throw new Error()
  const blob = await response.blob()
  const bytes = new Uint8Array(await blob.slice(0, 12).arrayBuffer())
  const header = String.fromCharCode(...bytes)
  const ext = header.startsWith('GIF8') ? 'gif'
    : header.startsWith('\x89PNG') ? 'png'
      : header.startsWith('\xff\xd8\xff') ? 'jpg'
        : header.startsWith('RIFF') && header.slice(8) === 'WEBP' ? 'webp' : ''
  if (!ext || blob.size > 20 * 1024 * 1024 || request !== sequence || account !== getToken()) throw new Error()
  const type = ext === 'jpg' ? 'image/jpeg' : 'image/' + ext
  const file = new File([blob], 'image.' + ext, { type })
  const marker = 'veqnix-' + crypto.getRandomValues(new Uint32Array(4)).join('-')
  clearTimeout(expiry)
  copiedPicture.value = { file, marker, account, until: Date.now() + 300000 }
  expiry = setTimeout(() => { copiedPicture.value = null }, 300000)
  try {
    if (await supports('copyImage')) {
      await copyNativeImage(file, account)
    } else {
      const image = document.createElement('img')
      image.title = marker
      image.src = url.href
      const html = new Blob([image.outerHTML], { type: 'text/html' })
      const formats = { ['web ' + type]: file, 'text/html': html }
      if (type === 'image/png') formats[type] = file
      await navigator.clipboard.write([new ClipboardItem(formats)])
    }
    return '已复制原图'
  } catch {
    return '原图已暂存，请在聊天输入框点「粘贴原图」'
  }
}
