<template>
  <div class="md-content">
    <template v-for="(seg, j) in segments" :key="j">
      <EchartsBlock v-if="seg.type === 'chart'" :option="seg.option" />
      <div v-else class="markdown-body" v-html="renderMd(seg.value)" @click="openImage"></div>
    </template>
  </div>
</template>

<script setup name="MarkdownContent">
import { openImage } from '@/utils/adminRichText'
import { marked } from 'marked'
import { sanitizeMarkdownHtml, safeChartOption } from '@/screen/features/ai-assistant/safeRender'

const EchartsBlock = defineAsyncComponent(() => import('../chat/EchartsBlock.vue'))

const props = defineProps({
  content: { type: String, default: '' }
})

/** 把内容拆成文本段和 echarts 图表段 */
const segments = computed(() => {
  const content = props.content
  if (!content) return []
  const result = []
  const regex = /```echarts\s*([\s\S]*?)```/g
  let last = 0, match
  while ((match = regex.exec(content)) !== null) {
    if (match.index > last) result.push({ type: 'text', value: content.slice(last, match.index) })
    try {
      result.push({ type: 'chart', option: safeChartOption(match[1].trim()) })
    } catch (e) {
      result.push({ type: 'text', value: match[0] })
    }
    last = regex.lastIndex
  }
  if (last < content.length) result.push({ type: 'text', value: content.slice(last) })
  return result
})

/** 中文 Markdown 规范化：模型常省略标记后的空格，CommonMark 规范又强制要求，统一补上 */
function normalizeMd(text) {
  return text
    .replace(/^(#{1,6})(?=[^\s#])/gm, '$1 ')
    .replace(/^(\s*)-(?=[^\s-])/gm, '$1- ')
    .replace(/^(\s*)(\d{1,2})\.(?=[^\s\d])/gm, '$1$2. ')
    // CJK 强调配对修复：闭合 ** 前是全角标点且后紧跟 CJK（**结论：**你好）时 CommonMark
    // 判定不构成闭合 → 加粗失效；补一个空格恢复配对（视觉无感），开启侧同理兜底
    .replace(/\*\*([^*\n]+?)\*\*(?=[　-〿！-～一-鿿])/g, '**$1** ')
    .replace(/(^|[一-鿿　-〿！-～])(\*\*[^*\n]+?\*\*)/g, '$1 $2')
}

/** Markdown 渲染：经 DOMPurify 净化（原先只剥 <script>，<img onerror> 等事件属性可直接执行） */
function renderMd(text) {
  if (!text) return ''
  return sanitizeMarkdownHtml(marked.parse(normalizeMd(text), { breaks: true, gfm: true }), import.meta.env.VITE_APP_BASE_API)
}
</script>

<style scoped>
.md-content {
  --md-ink: var(--admin-text);
  --md-heading: var(--admin-text);
  --md-mid: var(--admin-muted);
  --md-accent: var(--admin-accent);
  --md-code-bg: var(--admin-selected);
  --md-code-text: var(--admin-accent);
  --md-line: var(--admin-divider);
}

.markdown-body { font-size: 14px; line-height: 1.75; word-break: break-word; color: var(--md-ink); }
.markdown-body :deep(h1), .markdown-body :deep(h2), .markdown-body :deep(h3), .markdown-body :deep(h4) {
  margin: 14px 0 8px; line-height: 1.4; color: var(--md-heading);
}
.markdown-body :deep(h1) { font-size: 18px; }
.markdown-body :deep(h2) { font-size: 16px; }
.markdown-body :deep(h3) { font-size: 15px; }
.markdown-body :deep(p) { margin: 6px 0; }
.markdown-body :deep(ul), .markdown-body :deep(ol) { margin: 6px 0; padding-left: 22px; }
.markdown-body :deep(li) { margin: 3px 0; }
.markdown-body :deep(table) {
  border-collapse: collapse; margin: 10px 0; width: 100%;
  font-size: 13px; display: block; overflow-x: auto;
}
.markdown-body :deep(th), .markdown-body :deep(td) {
  border: 1px solid var(--md-line); padding: 7px 10px; text-align: left; white-space: nowrap;
}
.markdown-body :deep(th) { background: var(--admin-header); font-weight: 600; }
.markdown-body :deep(tr:nth-child(even) td) { background: var(--admin-hover); }
.markdown-body :deep(code) {
  background: var(--md-code-bg); color: var(--md-code-text);
  padding: 2px 6px; border-radius: 5px; font-size: 12.5px;
}
.markdown-body :deep(pre) {
  background: var(--admin-bg); color: var(--admin-text);
  padding: 12px 14px; border-radius: 10px; overflow-x: auto; margin: 10px 0;
}
.markdown-body :deep(pre code) { background: none; color: inherit; padding: 0; }
.markdown-body :deep(blockquote) {
  margin: 8px 0; padding: 6px 14px;
  border-left: 3px solid var(--md-accent);
  background: var(--admin-hover);
  border-radius: 0 8px 8px 0; color: var(--md-mid);
}
.markdown-body :deep(a) { color: var(--admin-accent); }
.markdown-body :deep(hr) { border: none; border-top: 1px solid var(--md-line); margin: 12px 0; }
.markdown-body :deep(img) {
  max-width: 100%;
  max-height: 420px;
  margin: 8px 0;
  border: 1px solid var(--md-line);
  border-radius: 8px;
  cursor: zoom-in;
}
</style>
