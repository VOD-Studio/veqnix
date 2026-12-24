import DOMPurify from 'dompurify'
import { imageOriginal, imageVariant } from '@/utils/imageVariant'

// AI 回复渲染的安全边界（门户助手与后台 AI 页共用）。
// 模型输出不可信：提示词注入可让模型复述论坛帖子/聊天记录里的 HTML，对话记录里还有用户自己写的提问；
// 后台以管理员身份渲染，任何脚本执行都等于交出 Admin-Token（前端可读 cookie）。

/** marked 产出的 HTML 一律过 DOMPurify（只剥 <script> 拦不住 <img onerror> 等事件属性） */
export function sanitizeMarkdownHtml(html, base = import.meta.env.VITE_SCREEN_BASE_API) {
  const clean = DOMPurify.sanitize(html || '', {
    USE_PROFILES: { html: true },
    ADD_ATTR: ['target', 'rel'],
    FORBID_TAGS: ['style', 'source', 'audio', 'video', 'input'],
    FORBID_ATTR: ['style', 'srcset', 'background', 'data-original']
  })
  if (!clean.includes('<img')) return clean
  // template 内容不触发资源请求，先替换地址再交给 v-html。
  const template = document.createElement('template')
  template.innerHTML = clean
  for (const img of template.content.querySelectorAll('img[src]')) {
    const src = img.getAttribute('src')
    if (!src) continue
    img.dataset.original = imageOriginal(src, base)
    img.setAttribute('src', imageVariant(src, 'l', base))
    img.setAttribute('loading', 'lazy')
    img.setAttribute('decoding', 'async')
  }
  return template.innerHTML
}

export function markdownImageUrl(target) {
  const url = target?.tagName === 'IMG' && target.dataset.original
  if (!url) return ''
  try {
    return /^https?:$/.test(new URL(url, window.location.href).protocol) ? url : ''
  } catch {
    return ''
  }
}

/**
 * ```echarts 代码块 → ECharts option：仅接受数据型 JSON。
 * ECharts 的字符串 formatter / rich 等会以 HTML 渲染 tooltip，不过滤即是另一条 XSS 通道；
 * 拒绝原型键、外链资源、HTML 与超大配置，tooltip 强制 richText。解析失败调用方按纯文本展示。
 */
export function safeChartOption(source) {
  if (!source || source.length > 100_000) throw new Error('chart option too large')
  const forbiddenKeys = new Set(['__proto__', 'prototype', 'constructor'])
  const forbiddenOptionKeys = new Set(['href', 'image', 'link', 'target', 'url'])
  const value = JSON.parse(source, (key, current) => {
    if (forbiddenKeys.has(key)) throw new Error('unsafe chart key')
    return current
  })
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new Error('invalid option')
  let nodes = 0
  const inspect = (current, depth = 0) => {
    nodes += 1
    if (nodes > 10_000 || depth > 16) throw new Error('chart option too complex')
    if (typeof current === 'string') {
      if (current.length > 4_000 || /(?:https?:\/\/|\/\/|data:|image:\/\/|javascript:|vbscript:|file:|blob:)/i.test(current) || /<\/?[a-z][^>]*>/i.test(current)) {
        throw new Error('unsafe chart string')
      }
      return
    }
    if (Array.isArray(current)) {
      if (current.length > 2_000) throw new Error('chart array too large')
      current.forEach(item => inspect(item, depth + 1))
      return
    }
    if (current && typeof current === 'object') Object.entries(current).forEach(([key, item]) => {
      if (forbiddenOptionKeys.has(key.toLowerCase())) throw new Error('unsafe chart option')
      inspect(item, depth + 1)
    })
  }
  inspect(value)
  const series = Array.isArray(value.series) ? value.series : (value.series ? [value.series] : [])
  if (!series.length || series.length > 20 || series.some(item => !['bar', 'line', 'pie'].includes(item?.type))) {
    throw new Error('unsupported chart series')
  }
  value.tooltip = {
    ...(value.tooltip && typeof value.tooltip === 'object' && !Array.isArray(value.tooltip) ? value.tooltip : {}),
    renderMode: 'richText'
  }
  // 仅接受数据型 JSON；不允许原型键、外链资源、HTML 或超大配置进入 ECharts。
  return value
}
