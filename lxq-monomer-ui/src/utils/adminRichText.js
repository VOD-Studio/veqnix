import { markdownImageUrl } from '@/screen/features/ai-assistant/safeRender'
import DOMPurify from 'dompurify'
import { adminOriginal, adminPreview } from './adminImage'

// 在惰性 template 中替换图片，防止挂载到编辑器或公告详情时触发原图请求。
function mapImages(html, transform) {
  const template = document.createElement('template')
  template.innerHTML = html
  for (const node of template.content.querySelectorAll('[style]')) {
    if (/url\s*\(/i.test(node.getAttribute('style'))) node.removeAttribute('style')
  }
  for (const image of template.content.querySelectorAll('img[src],video[poster]')) {
    const attr = image.tagName === 'IMG' ? 'src' : 'poster'
    const src = image.getAttribute(attr)
    if (src) image.setAttribute(attr, transform(src, image))
  }
  for (const frame of template.content.querySelectorAll('iframe')) {
    const src = frame.getAttribute('src') || ''
    if (!frame.classList.contains('ql-video') || !/^https?:\/\//i.test(src)) frame.remove()
  }
  return template.innerHTML
}

export function noticePreview(html) {
  return mapImages(cleanHtml(html), (src, image) => {
    if (image.tagName === 'IMG') {
      image.dataset.original = adminOriginal(src)
      image.loading = 'lazy'
    }
    return adminPreview(src, 'l')
  })
}

function cleanHtml(html, editing = false) {
  return DOMPurify.sanitize(html, {
    USE_PROFILES: { html: true },
    ADD_TAGS: editing ? ['iframe'] : [],
    ADD_ATTR: editing ? ['allowfullscreen', 'frameborder'] : [],
    FORBID_TAGS: ['style', 'source', 'input'],
    FORBID_ATTR: ['srcset', 'background', 'data-original', 'srcdoc']
  })
}

// 保存时由实例内的映射还原，避免误将用户粘贴的 data 属性当成原图地址。
export function editorImages() {
  const originals = new Map()
  function preview(src) {
    const url = adminPreview(src, 'l')
    if (url !== src) originals.set(url, src)
    return url
  }
  return {
    preview,
    forDisplay: html => mapImages(cleanHtml(html, true), preview),
    forSave: html => mapImages(html, src => originals.get(src) || src)
  }
}

export function openImage(event) {
  const url = markdownImageUrl(event.target)
  if (!url) return
  event.preventDefault()
  window.open(url, '_blank', 'noopener')
}
