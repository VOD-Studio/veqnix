<template>
  <div class="ai-content">
    <template v-for="(part, index) in parts" :key="index">
      <EChartsCard v-if="part.type === 'chart'" :option="part.option" />
      <div v-else-if="part.type === 'markdown'" class="markdown-body" v-html="part.html" @click="onMarkdownClick"></div>
      <div v-else-if="part.type === 'pending'" class="ai-content__chart-pending" role="status">
        <AppIcon v-if="appPhone" name="clock" /><i v-else class="fa-solid fa-spinner fa-spin" aria-hidden="true"></i>
        <span>{{ part.text }}</span>
      </div>
      <div v-else class="ai-content__chart-error" role="alert">
        <AppIcon v-if="appPhone" name="warning" /><i v-else class="fa-solid fa-triangle-exclamation" aria-hidden="true"></i>
        {{ part.text || '图表数据格式有误，暂时无法渲染。' }}
      </div>
    </template>
    <ImageLightbox preview-size="l" v-if="preview" visible :urls="[preview]" @close="preview = ''" />
  </div>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import feedback from '@/utils/feedback'
import { copyText } from '@/utils/clipboard'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import { markdownImageUrl, safeChartOption, sanitizeMarkdownHtml } from './safeRender'
import hljs from 'highlight.js/lib/core'
import bash from 'highlight.js/lib/languages/bash'
import css from 'highlight.js/lib/languages/css'
import java from 'highlight.js/lib/languages/java'
import javascript from 'highlight.js/lib/languages/javascript'
import json from 'highlight.js/lib/languages/json'
import python from 'highlight.js/lib/languages/python'
import sql from 'highlight.js/lib/languages/sql'
import xml from 'highlight.js/lib/languages/xml'
import { marked } from 'marked'
import { computed, defineAsyncComponent, ref } from 'vue'
import 'highlight.js/styles/github-dark.min.css'

const appPhone = useAppPhone()
const EChartsCard = defineAsyncComponent(() => import('./EChartsCard.vue'))

hljs.registerLanguage('bash', bash)
hljs.registerLanguage('shell', bash)
hljs.registerLanguage('css', css)
hljs.registerLanguage('java', java)
hljs.registerLanguage('javascript', javascript)
hljs.registerLanguage('js', javascript)
hljs.registerLanguage('json', json)
hljs.registerLanguage('python', python)
hljs.registerLanguage('sql', sql)
hljs.registerLanguage('xml', xml)
hljs.registerLanguage('html', xml)

const props = defineProps({
  content: { type: String, default: '' },
  // 生成期间用占位表示未闭合的围栏，结束后显示明确的失败状态。
  streaming: { type: Boolean, default: false }
})

const preview = ref('')
async function onMarkdownClick(event) {
  const target = event.target
  const image = markdownImageUrl(target)
  if (image) {
    event.preventDefault()
    preview.value = image
    return
  }
  const button = target?.closest?.('button[data-copy-code]')
  const code = button?.closest('.ai-code')?.querySelector('pre > code')
  if (!code) return
  if (await copyText(code.textContent)) feedback.success('代码已复制')
  else feedback.error('未能复制，请手动选择代码复制')
}

const renderer = new marked.Renderer()
renderer.code = (code, infoString) => {
  const language = String(infoString || '').trim().split(/\s+/)[0]
  const validLanguage = /^[a-z\d+#_-]+$/i.test(language) && hljs.getLanguage(language)
  const highlighted = validLanguage
    ? hljs.highlight(code, { language }).value
    : hljs.highlightAuto(code).value
  const languageLabel = validLanguage ? language : '代码'
  return `<div class="ai-code">
  <div class="ai-code__bar"><span>${languageLabel}</span><button type="button" data-copy-code>${appPhone.value ? '' : '<i class="fa-regular fa-copy" aria-hidden="true"></i>'} <span aria-live="polite">复制</span></button></div>
  <pre tabindex="0" aria-label="${validLanguage ? languageLabel + ' 代码块' : '代码块'}"><code class="hljs">${highlighted}</code></pre>
</div>`
}
renderer.table = (header, body) => `<div class="ai-table" tabindex="0" role="region" aria-label="回答中的表格"><table><thead>${header}</thead>${body ? `<tbody>${body}</tbody>` : ''}</table></div>`

/**
 * CommonMark 中文坑：闭合 `**` 前是全角标点（如 **结论：**）且后紧跟 CJK 字符时，
 * flanking 规则判定不构成闭合定界符 → 加粗整段失效（大模型高频写法）。
 * 在该场景的闭合 `**` 后补一个空格（视觉无感）恢复配对；行首紧跟 CJK 的开启同理兜底。
 */
/** 中文 Markdown 规范化：模型常省略标记后的空格（##标题 / -项目 / 1.要点），
 *  CommonMark 又强制要求标记后有空格，导致有的消息渲染有的不渲染——统一补上 */
function normalizeMd(text) {
  return String(text || '')
    .replace(/^(#{1,6})(?=[^\s#])/gm, '$1 ')
    .replace(/^(\s*)-(?=[^\s-])/gm, '$1- ')
    .replace(/^(\s*)(\d{1,2})\.(?=[^\s\d])/gm, '$1$2. ')
}

function cjkEmphasisFix(value) {
  return String(value || '')
    .replace(/\*\*(?=\S)([^*\n]*?\S)\*\*(?=[　-〿！-～一-鿿])/g, '**$1** ')
    .replace(/(^|[一-鿿　-〿！-～])(\*\*(?=\S)[^*\n]*?\S\*\*)/g, '$1 $2')
}

function markdown(value) {
  const normalized = value.split(/(```[\s\S]*?```|~~~[\s\S]*?~~~)/g)
    .map((segment, index) => index % 2 ? segment : normalizeMd(cjkEmphasisFix(segment)))
    .join('')
  return sanitizeMarkdownHtml(marked.parse(normalized, { renderer, breaks: true, gfm: true }))
}

const parts = computed(() => {
  const value = props.content || ''
  const result = []
  const pattern = /```echarts\s*\r?\n([\s\S]*?)```/gi
  let cursor = 0
  let match
  while ((match = pattern.exec(value))) {
    if (match.index > cursor) result.push({ type: 'markdown', html: markdown(value.slice(cursor, match.index)) })
    try { result.push({ type: 'chart', option: safeChartOption(match[1].trim()) }) }
    catch { result.push({ type: 'chart-error' }) }
    cursor = pattern.lastIndex
  }
  if (cursor < value.length) {
    const rest = value.slice(cursor)
    // 等到围栏闭合再渲染代码或图表，生成已停止时把未完成状态告诉用户。
    const fenceStart = lastUnclosedFenceStart(rest)
    if (fenceStart !== -1) {
      if (fenceStart > 0) result.push({ type: 'markdown', html: markdown(rest.slice(0, fenceStart)) })
      const isChart = /^```echarts\b/i.test(rest.slice(fenceStart))
      if (props.streaming) result.push({ type: 'pending', text: isChart ? '正在生成图表…' : '正在生成代码…' })
      else result.push({ type: 'chart-error', text: isChart ? '图表内容不完整，暂无法显示。' : '代码块内容不完整，暂无法显示。' })
    } else {
      result.push({ type: 'markdown', html: markdown(rest) })
    }
  } else if (!result.length) result.push({ type: 'markdown', html: markdown('') })
  return result
})

/** 扫描围栏开合（``` 交替开关），返回最后一个"开着"的围栏起始位置；全部闭合返回 -1 */
function lastUnclosedFenceStart(text) {
  let start = -1
  const re = /```/g
  let m
  while ((m = re.exec(text))) {
    start = start === -1 ? m.index : -1
  }
  return start
}
</script>

<style scoped>
.ai-content {
  min-width: 0;
  color: var(--portal-text, var(--screen-text-primary));
  font-size: 15px;
  line-height: 1.8;
  overflow-wrap: anywhere;
}

.ai-content > :first-child,
.markdown-body :deep(> :first-child) { margin-block-start: 0; }
.ai-content > :last-child,
.markdown-body :deep(> :last-child) { margin-block-end: 0; }

.ai-content__chart-error {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 12px 0;
  padding: 8px 0;
  color: var(--screen-color-danger);
}

.ai-content__chart-pending {
  display: flex;
  align-items: center;
  gap: 9px;
  margin: 12px 0;
  padding: 8px 0;
  color: var(--screen-text-secondary);
  font-size: 13px;
}

.markdown-body {
  --answer-rule: var(--portal-hairline, var(--screen-border-color-light));
  --answer-code: color-mix(in srgb, var(--portal-soft, var(--screen-bg-soft)) 65%, var(--portal-surface, var(--screen-bg-card)));
}

.markdown-body :deep(:is(h1, h2, h3, h4, h5, h6)) {
  margin-block: 28px 12px;
  font-weight: 700;
  line-height: 1.45;
  letter-spacing: 0;
}

.markdown-body :deep(h1) { font-size: 24px; }
.markdown-body :deep(h2) { font-size: 20px; }
.markdown-body :deep(h3) { font-size: 17px; }
.markdown-body :deep(:is(h4, h5, h6)) { font-size: 15px; }
.markdown-body :deep(p) { margin-block: 12px; }

.markdown-body :deep(ul),
.markdown-body :deep(ol) {
  margin-block: 12px;
  padding-inline-start: 1.45em;
}

.markdown-body :deep(ul) { list-style: disc; }
.markdown-body :deep(ol) { list-style: decimal; }
.markdown-body :deep(li + li) { margin-block-start: 5px; }
.markdown-body :deep(li > :is(ul, ol, p)) { margin-block: 5px; }
.markdown-body :deep(.task-list-item) { list-style: none; }
.markdown-body :deep(input[type='checkbox']) { margin-inline-end: 7px; }
.markdown-body :deep(hr) { margin-block: 20px; border: 0; border-top: 1px solid var(--answer-rule); }

.markdown-body :deep(code) {
  padding: .12em .4em;
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--answer-code);
  border-radius: 5px;
  font-family: var(--portal-mono, monospace);
  font-size: .87em;
}

.markdown-body :deep(.ai-code) {
  min-width: 0;
  margin-block: 16px;
  background: var(--answer-code);
  border: 1px solid var(--answer-rule);
  border-radius: 12px;
}

.markdown-body :deep(.ai-code__bar) {
  display: flex;
  min-height: 40px;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-inline: 14px 7px;
  border-block-end: 1px solid var(--answer-rule);
  color: var(--screen-text-secondary);
  font: 12px/1.4 var(--portal-mono, monospace);
}

.markdown-body :deep(.ai-code__bar button) {
  min-height: 34px;
  padding-inline: 8px;
  color: var(--screen-text-secondary);
  border-radius: 6px;
  font: 12px var(--portal-sans, var(--screen-font-sans));
}

.markdown-body :deep(.ai-code__bar button:hover) {
  color: var(--screen-text-primary);
  background: var(--portal-soft, var(--screen-bg-soft));
}

html[data-portal-theme='porcelain'] .markdown-body :deep(.ai-code__bar button) {
  background: transparent;
  border: 1px solid transparent;
}

html[data-portal-theme='porcelain'] .markdown-body :deep(.ai-code__bar button:hover) {
  background: var(--porcelain-hover);
  border-color: var(--portal-control-border);
}

.markdown-body :deep(pre) {
  max-width: 100%;
  margin: 0;
  overflow-x: auto;
  overscroll-behavior-inline: contain;
  white-space: pre;
}

.markdown-body :deep(pre code) {
  display: block;
  padding: 13px 14px 16px;
  overflow: visible;
  color: var(--portal-text, var(--screen-text-primary));
  background: transparent;
  line-height: 1.65;
  overflow-wrap: normal;
}

.markdown-body :deep(pre :is(.hljs-keyword, .hljs-type, .hljs-meta, .hljs-doctag, .hljs-template-tag, .hljs-template-variable)) {
  color: var(--portal-accent, var(--screen-color-accent));
}
html[data-portal-theme='porcelain'] .markdown-body :deep(pre :is(.hljs-keyword, .hljs-type, .hljs-meta, .hljs-doctag, .hljs-template-tag, .hljs-template-variable)) {
  color: var(--portal-ember);
}
.markdown-body :deep(pre :is(.hljs-string, .hljs-regexp, .hljs-selector-tag, .hljs-name, .hljs-quote)) {
  color: var(--portal-success, var(--screen-color-success));
}
.markdown-body :deep(pre :is(.hljs-title, .hljs-variable, .hljs-attr, .hljs-attribute, .hljs-number, .hljs-literal, .hljs-operator, .hljs-section, .hljs-subst)) {
  color: var(--portal-info, var(--screen-color-info));
}
.markdown-body :deep(pre :is(.hljs-built_in, .hljs-symbol, .hljs-bullet)) {
  color: var(--portal-warning, var(--screen-color-warning));
}
.markdown-body :deep(pre :is(.hljs-comment, .hljs-code, .hljs-formula)) { color: var(--screen-text-secondary); }

.markdown-body :deep(.ai-table) {
  max-width: 100%;
  margin-block: 16px;
  overflow-x: auto;
  overscroll-behavior-inline: contain;
}

.markdown-body :deep(table) {
  width: 100%;
  border-collapse: collapse;
  font-size: .94em;
}

.markdown-body :deep(:is(th, td)) {
  min-width: 84px;
  padding: 10px 12px;
  border-block-end: 1px solid var(--answer-rule);
  text-align: start;
  vertical-align: top;
}

.markdown-body :deep(:is(th, td)[align='center']) { text-align: center; }
.markdown-body :deep(:is(th, td)[align='right']) { text-align: right; }
.markdown-body :deep(:is(th, td):first-child) { padding-inline-start: 0; }
.markdown-body :deep(:is(th, td):last-child) { padding-inline-end: 0; }
.markdown-body :deep(th) { font-weight: 650; }

.markdown-body :deep(blockquote) {
  margin-block: 14px;
  padding: 1px 0 1px 13px;
  color: var(--screen-text-secondary);
  border-inline-start: 2px solid var(--portal-border, var(--screen-border-color));
}

.markdown-body :deep(blockquote > p) { margin-block: 3px; }

.markdown-body :deep(a) {
  color: var(--portal-accent, var(--screen-color-accent));
  text-decoration: underline;
  text-underline-offset: .22em;
}

.markdown-body :deep(img) {
  display: block;
  max-width: 100%;
  max-height: 420px;
  margin: 10px 0;
  border: 1px solid var(--screen-border-color);
  border-radius: var(--screen-radius-md);
  cursor: zoom-in;
}

@media (max-width: 600px) {
  .markdown-body :deep(:is(th, td)) { padding-inline: 8px; }
  .markdown-body :deep(.ai-code__bar button) { min-height: 40px; }
}
</style>
