<template>
  <div class="chat-md" v-face-text="{ text: renderedHtml, animate: animateFaces }" v-html="renderedHtml" @click="onMarkdownClick" />
</template>

<script>
// 轻量 Markdown 探测：仅当文本含明确 Markdown 结构语法时启用富文本渲染，普通口语聊天气泡仍走极速纯文本路径。
const MARKDOWN_SYNTAX_RE = /(?:```[\s\S]*?```|`[^`\n]+`|\*\*(?=\S)[^*\n]+(?<=\S)\*\*|__(?=\S)[^_\n]+(?<=\S)__|~~(?=\S)[^~\n]+(?<=\S)~~|^#{1,6}\s+\S|^(?:[ \t]*[-*+]\s+\S|[ \t]*\d+\.\s+\S)|^>\s+\S|\[[^\]\n]+\]\(https?:\/\/[^)\s]+\)|^\|.+\|\s*\n\|[\s:|-]+\||^(?:---+|\*\*\*+|___+)\s*$)/m

export function hasChatMarkdown(text) {
  const source = String(text || '')
  if (source.length < 3) return false
  return MARKDOWN_SYNTAX_RE.test(source)
}
</script>

<script setup>
import { computed } from 'vue'
import { vFaceText } from './faces/render'
import DOMPurify from 'dompurify'
import { marked } from 'marked'
import hljs from 'highlight.js/lib/core'
import bash from 'highlight.js/lib/languages/bash'
import css from 'highlight.js/lib/languages/css'
import java from 'highlight.js/lib/languages/java'
import javascript from 'highlight.js/lib/languages/javascript'
import json from 'highlight.js/lib/languages/json'
import python from 'highlight.js/lib/languages/python'
import sql from 'highlight.js/lib/languages/sql'
import xml from 'highlight.js/lib/languages/xml'
import { splitMessageMentions } from '@/screen/entities/im/mentions'
import { copyText } from '@/utils/clipboard'
import { resolveMediaUrl } from '@/screen/entities/im/media'

hljs.registerLanguage('bash', bash)
hljs.registerLanguage('sh', bash)
hljs.registerLanguage('shell', bash)
hljs.registerLanguage('css', css)
hljs.registerLanguage('java', java)
hljs.registerLanguage('javascript', javascript)
hljs.registerLanguage('js', javascript)
hljs.registerLanguage('json', json)
hljs.registerLanguage('python', python)
hljs.registerLanguage('py', python)
hljs.registerLanguage('sql', sql)
hljs.registerLanguage('xml', xml)
hljs.registerLanguage('html', xml)

const props = defineProps({
  animateFaces: Boolean,
  text: { type: String, default: '' },
  mentionList: { type: Array, default: null },
  formatMention: { type: Function, default: null },
  isMentionMe: { type: Function, default: null }
})

function escapeHtml(str) {
  return String(str || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function safeHref(raw) {
  const href = String(raw || '').trim()
  if (!href) return ''
  try {
    const parsed = new URL(href, window.location.origin)
    if (['http:', 'https:', 'mailto:'].includes(parsed.protocol)) {
      return parsed.href
    }
  } catch {
    return ''
  }
  return ''
}

function isTrustedLocalImage(raw) {
  const src = String(raw || '').trim()
  if (!src) return false
  if (src.startsWith('/file/statics/') || src.startsWith('/statics/') || src.startsWith('/images/')) {
    return true
  }
  try {
    const parsed = new URL(src, window.location.origin)
    return parsed.origin === window.location.origin
      && (parsed.pathname.startsWith('/file/statics/') || parsed.pathname.startsWith('/statics/') || parsed.pathname.startsWith('/images/'))
  } catch {
    return false
  }
}

const renderer = new marked.Renderer()

renderer.code = (code, infoString) => {
  const langRaw = String(infoString || '').trim().split(/\s+/)[0].toLowerCase()
  const validLang = /^[a-z\d+#_-]+$/i.test(langRaw) && Boolean(hljs.getLanguage(langRaw))
  const highlighted = validLang
    ? hljs.highlight(code, { language: langRaw }).value
    : escapeHtml(code)
  const label = langRaw ? escapeHtml(langRaw) : 'code'
  return `<div class="chat-md__codeblock"><div class="chat-md__codehead"><span>${label}</span><button type="button" class="chat-md__copy" data-code-copy="1">复制</button></div><pre><code class="hljs${validLang ? ` language-${escapeHtml(langRaw)}` : ''}">${highlighted}</code></pre></div>`
}

renderer.link = (href, title, text) => {
  const safe = safeHref(href)
  if (!safe) return text || ''
  const titleAttr = title ? ` title="${escapeHtml(title)}"` : ''
  return `<a href="${escapeHtml(safe)}" target="_blank" rel="noopener noreferrer"${titleAttr}>${text || escapeHtml(safe)}</a>`
}

renderer.image = (href, title, text) => {
  const alt = escapeHtml(text || title || '图片')
  if (isTrustedLocalImage(href)) {
    const resolved = escapeHtml(resolveMediaUrl(href))
    return `<img src="${resolved}" alt="${alt}" loading="lazy" decoding="async" class="chat-md__img" />`
  }
  // 拦截第三方未知外链 Markdown 图片（防止追踪像素泄露客户端 IP），降级为安全外链
  const safe = safeHref(href)
  if (!safe) return `[图片: ${alt}]`
  return `<a href="${escapeHtml(safe)}" target="_blank" rel="noopener noreferrer">[图片: ${alt}]</a>`
}

renderer.table = (header, body) =>
  `<div class="chat-md__table-wrap"><table><thead>${header}</thead><tbody>${body}</tbody></table></div>`

const renderedHtml = computed(() => {
  const raw = String(props.text || '')
  if (!raw) return ''

  // 先把群聊 @提及 置换成不含 Markdown 特殊字符的惰性占位符，解析与净化后再还原高亮 span
  const mentions = []
  let prepared = raw
  if (props.mentionList?.length && props.formatMention) {
    const segs = splitMessageMentions(raw, props.mentionList, props.formatMention)
    if (segs) {
      prepared = segs.map((seg) => {
        if (!seg.mention) return seg.text
        const idx = mentions.length
        mentions.push({
          text: seg.text,
          isMe: Boolean(props.isMentionMe?.(seg.mention))
        })
        return `VXMENTIONTOKEN${idx}ENDTOKEN`
      }).join('')
    }
  }

  let html = ''
  try {
    html = marked.parse(prepared, {
      renderer,
      gfm: true,
      breaks: true
    })
  } catch {
    html = `<p>${escapeHtml(prepared)}</p>`
  }

  const clean = DOMPurify.sanitize(html, {
    USE_PROFILES: { html: true },
    ADD_TAGS: ['button'],
    ADD_ATTR: ['target', 'rel', 'class', 'type', 'data-code-copy', 'loading', 'decoding'],
    FORBID_TAGS: ['style', 'script', 'iframe', 'object', 'embed', 'form', 'input', 'textarea', 'audio', 'video', 'source'],
    FORBID_ATTR: ['style', 'srcset', 'background']
  })

  if (!mentions.length) return clean
  return clean.replace(/VXMENTIONTOKEN(\d+)ENDTOKEN/g, (_match, rawIdx) => {
    const item = mentions[Number(rawIdx)]
    if (!item) return ''
    const cls = item.isMe ? 'message-row__mention is-me' : 'message-row__mention'
    return `<span class="${cls}">${escapeHtml(item.text)}</span>`
  })
})

function onMarkdownClick(event) {
  const copyBtn = event.target?.closest?.('[data-code-copy]')
  if (copyBtn) {
    event.preventDefault()
    event.stopPropagation()
    const codeText = copyBtn.closest('.chat-md__codeblock')?.querySelector('pre code')?.textContent || ''
    if (!codeText) return
    copyText(codeText).then((ok) => {
      if (!ok) return
      const prev = copyBtn.textContent
      copyBtn.textContent = '已复制'
      copyBtn.classList.add('is-copied')
      window.setTimeout(() => {
        copyBtn.textContent = prev || '复制'
        copyBtn.classList.remove('is-copied')
      }, 1500)
    })
    return
  }
  if (event.target?.closest?.('a')) {
    event.stopPropagation()
  }
}
</script>

<style scoped>
.chat-md {
  white-space: normal;
  word-break: break-word;
  overflow-wrap: anywhere;
  line-height: 1.62;
  color: inherit;
  min-width: 0;
  max-width: 100%;
}

.chat-md :deep(> *:first-child) {
  margin-top: 0;
}

.chat-md :deep(> *:last-child) {
  margin-bottom: 0;
}

.chat-md :deep(p) {
  margin: 0.35em 0;
}

.chat-md :deep(h1),
.chat-md :deep(h2),
.chat-md :deep(h3),
.chat-md :deep(h4),
.chat-md :deep(h5),
.chat-md :deep(h6) {
  margin: 0.55em 0 0.3em;
  font-weight: 700;
  line-height: 1.38;
  color: inherit;
}

.chat-md :deep(h1) { font-size: 1.18em; }
.chat-md :deep(h2) { font-size: 1.1em; }
.chat-md :deep(h3) { font-size: 1.03em; }
.chat-md :deep(h4),
.chat-md :deep(h5),
.chat-md :deep(h6) { font-size: 0.98em; }

.chat-md :deep(ul),
.chat-md :deep(ol) {
  margin: 0.35em 0;
  padding-left: 1.35em;
}

.chat-md :deep(li) {
  margin: 0.18em 0;
}

.chat-md :deep(li > p) {
  margin: 0.15em 0;
}

.chat-md :deep(strong) {
  font-weight: 700;
}

.chat-md :deep(blockquote) {
  margin: 0.45em 0;
  padding: 4px 10px;
  border-left: 3px solid color-mix(in srgb, currentColor 35%, transparent);
  background: color-mix(in srgb, currentColor 6%, transparent);
  border-radius: 0 8px 8px 0;
  opacity: 0.92;
}

.chat-md :deep(hr) {
  border: 0;
  height: 1px;
  margin: 0.65em 0;
  background: color-mix(in srgb, currentColor 16%, transparent);
}

.chat-md :deep(a) {
  color: var(--portal-accent, var(--on, var(--screen-color-primary, #1e6fe8)));
  text-decoration: underline;
  text-underline-offset: 2px;
}

.chat-md :deep(:not(pre) > code) {
  font-family: var(--vx-mono, var(--portal-mono, ui-monospace, SFMono-Regular, Consolas, monospace));
  font-size: 0.88em;
  padding: 1px 5px;
  border-radius: 5px;
  background: color-mix(in srgb, currentColor 10%, transparent);
}

.chat-md :deep(.chat-md__codeblock) {
  margin: 0.5em 0;
  border-radius: 10px;
  overflow: hidden;
  border: 1px solid color-mix(in srgb, currentColor 14%, transparent);
  background: #161b22;
  color: #e6edf3;
  max-width: 100%;
}

.chat-md :deep(.chat-md__codehead) {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 5px 10px;
  font-size: 11px;
  color: rgba(230, 237, 243, 0.72);
  background: rgba(255, 255, 255, 0.05);
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  font-family: var(--vx-mono, var(--portal-mono, ui-monospace, monospace));
}

.chat-md :deep(.chat-md__copy) {
  border: 0;
  border-radius: 6px;
  padding: 2px 8px;
  font-size: 11px;
  color: #e6edf3;
  background: rgba(255, 255, 255, 0.12);
  cursor: pointer;
}

.chat-md :deep(.chat-md__copy:hover) {
  background: rgba(255, 255, 255, 0.22);
}

.chat-md :deep(.chat-md__copy.is-copied) {
  color: #7ee787;
}

.chat-md :deep(.chat-md__codeblock pre) {
  margin: 0;
  padding: 9px 11px;
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
  max-width: 100%;
}

.chat-md :deep(.chat-md__codeblock pre code) {
  white-space: pre;
  font-family: var(--vx-mono, var(--portal-mono, ui-monospace, SFMono-Regular, Consolas, monospace));
  font-size: 12.5px;
  line-height: 1.5;
  background: transparent;
  padding: 0;
  color: #e6edf3;
}

.chat-md :deep(.hljs-keyword),
.chat-md :deep(.hljs-selector-tag),
.chat-md :deep(.hljs-doctag) { color: #ff7b72; }
.chat-md :deep(.hljs-string),
.chat-md :deep(.hljs-meta .hljs-string),
.chat-md :deep(.hljs-regexp) { color: #a5d6ff; }
.chat-md :deep(.hljs-title),
.chat-md :deep(.hljs-section),
.chat-md :deep(.hljs-function) { color: #d2a8ff; }
.chat-md :deep(.hljs-number),
.chat-md :deep(.hljs-literal),
.chat-md :deep(.hljs-variable),
.chat-md :deep(.hljs-attr) { color: #79c0ff; }
.chat-md :deep(.hljs-built_in),
.chat-md :deep(.hljs-symbol),
.chat-md :deep(.hljs-type) { color: #ffa657; }
.chat-md :deep(.hljs-comment),
.chat-md :deep(.hljs-quote) { color: #8b949e; font-style: italic; }

.chat-md :deep(.chat-md__table-wrap) {
  margin: 0.45em 0;
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
  max-width: 100%;
  border-radius: 8px;
  border: 1px solid color-mix(in srgb, currentColor 14%, transparent);
}

.chat-md :deep(table) {
  border-collapse: collapse;
  width: 100%;
  font-size: 0.9em;
}

.chat-md :deep(th),
.chat-md :deep(td) {
  padding: 5px 9px;
  text-align: left;
  border-bottom: 1px solid color-mix(in srgb, currentColor 11%, transparent);
  white-space: nowrap;
}

.chat-md :deep(th) {
  font-weight: 600;
  background: color-mix(in srgb, currentColor 6%, transparent);
}

.chat-md :deep(tr:last-child td) {
  border-bottom: 0;
}

.chat-md :deep(.chat-md__img) {
  display: block;
  max-width: min(240px, 100%);
  border-radius: 10px;
  margin: 6px 0;
}
</style>
