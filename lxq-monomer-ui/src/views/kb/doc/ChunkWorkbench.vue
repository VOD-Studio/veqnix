<template>
  <el-drawer :model-value="visible" :title="headerTitle" size="100%" :direction="mobileDrawer ? 'btt' : 'rtl'"
             append-to-body class="kb-workbench-drawer" :with-header="false" :before-close="confirmClose"
             @update:model-value="(v) => emit('update:visible', v)" @closed="onClosed">
    <div v-if="active" class="kb-workbench">
      <header class="kb-workbench__header">
        <div class="kb-workbench__heading">
          <span class="kb-workbench__title">{{ headerTitle }}</span>
          <el-tag effect="plain" size="small">{{ strategyLabel }}</el-tag>
          <el-tag v-if="isDocument" :type="statusType" effect="light" size="small">{{ statusText }}</el-tag>
          <el-tag v-if="isSetup && !isCreate" type="warning" effect="plain" size="small">重新分片</el-tag>
        </div>
        <div class="kb-workbench__summary">
          <template v-if="isDocument">
            <span>共 {{ total }} 块 · {{ document?.charCount || 0 }} 字</span>
            <span v-if="document?.imageCount > 0">{{ document.imageCount }} 张图片<span v-if="document.imageFailedCount > 0" class="kb-workbench__warn">（{{ document.imageFailedCount }} 张未识别）</span></span>
            <span v-if="document?.editedChunks > 0" class="kb-workbench__warn">{{ document.editedChunks }} 块手工修改</span>
            <span v-if="document?.disabledChunks > 0" class="kb-workbench__warn">{{ document.disabledChunks }} 块停用</span>
          </template>
          <template v-else>
            <span v-if="preview">共 {{ preview.totalChunks }} 块 · 原文 {{ preview.charCount }} 字 · 平均 {{ preview.avgChars }} 字 · 最长 {{ preview.maxChars }} 字</span>
            <span v-if="editCount > 0" class="kb-workbench__warn">已改动 {{ editCount }} 处（未保存）</span>
          </template>
        </div>
        <el-button v-if="isDocument && embeddingConfigured" v-hasPermi="['kb:doc:rebuild']" plain icon="RefreshRight"
                   aria-describedby="kb-reembed-effect" :loading="reembedding"
                   :disabled="!editable" @click="reembed">重新向量化</el-button>
        <el-button icon="Close" :disabled="mutationPending" @click="confirmClose(close)">关闭</el-button>
      </header>
      <p v-if="isSetup && !isCreate" class="kb-workbench__effect">
        试切不会保存改动。提交重新分片会覆盖原分片及已保存的手工修改。
      </p>
      <p v-else-if="isDocument && embeddingConfigured" id="kb-reembed-effect" class="kb-workbench__effect">
        重新向量化只重算向量，保留分片文本和手工修改。
      </p>

      <div class="kb-workbench__pane-switch" role="group" aria-label="工作台面板"
           v-sliding-highlight="{ items: 'button', selected: 'button[aria-pressed=true]' }">
        <button type="button" :aria-pressed="mobilePane === 'source'" aria-controls="kb-source-pane"
                @click="mobilePane = 'source'">{{ isDocument ? '原文' : '设置与原文' }}</button>
        <button type="button" :aria-pressed="mobilePane === 'chunks'" aria-controls="kb-chunk-pane"
                @click="mobilePane = 'chunks'">{{ isDocument ? '分片' : '试切结果' }}</button>
      </div>

      <div class="kb-workbench__main" :data-pane="mobilePane" :class="{ 'is-setup': isSetup }">
        <!-- ============ 左栏 ============ -->
        <section id="kb-source-pane" class="kb-workbench__src" :style="{ '--kb-source-width': srcWidth + '%' }" :aria-label="isDocument ? '原文' : '设置与原文'">
          <!-- setup-create：先选文件与标题 -->
          <div v-if="isSetup && isCreate" class="kb-workbench__upload">
            <el-upload ref="uploadRef" class="kb-workbench__upload-zone" drag :action="uploadUrl" :headers="uploadHeaders"
                       :disabled="submitting"
                       :limit="1" :file-list="fileList" accept=".txt,.md,.pdf,.docx,.doc,.xlsx,.xls" :before-upload="beforeUpload"
                       :on-success="onUploaded" :on-error="onUploadError" :on-remove="onRemove" :on-exceed="onExceed">
              <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
              <div class="el-upload__text">把文件拖到这里，或<em>点击选择</em></div>
              <template #tip>
                <div class="kb-workbench__upload-tip">支持 txt / md / pdf / docx / doc / xlsx / xls，单文件 ≤ 20MB。扫描版 PDF 需要文字层，Excel 默认行分块。启用视觉模型后可识别内嵌图片。</div>
              </template>
            </el-upload>
            <el-input v-if="uploaded" v-model="title" maxlength="120" :disabled="submitting" show-word-limit class="kb-workbench__title-input"
                      placeholder="文档标题（默认取文件名；标题会写进分片前缀，影响检索）">
              <template #prepend>标题</template>
            </el-input>
          </div>

          <!-- setup：分片配置（实时改，右侧实时重新试切） -->
          <div v-if="isSetup" class="kb-workbench__config">
            <div class="kb-workbench__pane-head kb-workbench__config-head">
              <span>分片设置</span>
              <span class="kb-workbench__live" :class="{ 'is-busy': previewing }">
                {{ liveText }}
              </span>
            </div>
            <div class="kb-workbench__config-body">
              <el-form :disabled="submitting" label-position="top" @submit.prevent>
                <ChunkConfigForm :model-value="config" :catalog="catalog" />
              </el-form>
            </div>
          </div>

          <!-- 原文 -->
          <div class="kb-workbench__pane-head">
            <span>原文</span>
            <span class="kb-workbench__pane-meta">{{ textMeta }}</span>
            <el-tag v-if="text.truncated" type="warning" size="small" effect="plain">超长已截断</el-tag>
            <el-button v-if="isDocument" link type="primary" icon="Refresh" :loading="text.loading" @click="loadText">重新解析</el-button>
          </div>
          <div v-loading="text.loading" class="kb-workbench__src-body">
            <pre v-if="text.value">{{ text.value }}</pre>
            <el-empty v-else-if="isDocument && !text.loading" :description="text.error || '没有解析出文本'" :image-size="60" />
            <el-empty v-else-if="!text.loading" :description="isCreate ? '上传文件后在这里预览原文' : '没有解析出文本'" :image-size="60" />
          </div>
        </section>

        <div class="kb-workbench__divider" role="separator" tabindex="0" aria-label="调整原文与分片面板宽度"
             aria-orientation="vertical" aria-controls="kb-source-pane" :aria-valuenow="Math.round(srcWidth)"
             aria-valuemin="32" aria-valuemax="68" @pointerdown="startDrag" @pointermove="moveDivider"
             @lostpointercapture="dragStart = null" @keydown.left.prevent="setSourceWidth(srcWidth - 4)"
             @keydown.right.prevent="setSourceWidth(srcWidth + 4)" />

        <!-- ============ 右栏 ============ -->
        <section id="kb-chunk-pane" class="kb-workbench__chunks" :aria-label="isDocument ? '分片' : '试切结果'">
          <div class="kb-workbench__pane-head kb-workbench__pane-head--bar">
            <template v-if="isDocument">
              <el-input v-model="query.keyword" aria-label="搜索分片" placeholder="搜索分片内容" clearable class="kb-workbench__chunk-search" @keyup.enter="reload" @clear="reload">
                <template #append><el-button icon="Search" aria-label="搜索分片" @click="reload" /></template>
              </el-input>
              <el-button icon="Refresh" @click="load">刷新</el-button>
              <el-button v-hasPermi="['kb:doc:edit']" type="primary" plain icon="Plus" :disabled="!canEditRow || adding.open"
                         @click="startAdd">新增分片</el-button>
            </template>
            <template v-else>
              <span class="kb-workbench__pane-meta">每块最多 {{ catalog.maxSize }} 字。预览中的改动随提交保存。</span>
              <el-button type="primary" plain icon="Plus" :disabled="!preview || previewing || configStale || submitting || addingLocal"
                         @click="addLocal">新增分片</el-button>
            </template>
          </div>

          <!-- 配置变更但右侧有手工编辑：暂停自动刷新，等人工确认 -->
          <el-alert v-if="isSetup && configStale" type="warning" :closable="false" class="kb-workbench__alert">
            <template #title>
              分片设置已变更（当前展示的仍是旧配置的结果，含 {{ editCount }} 处手工编辑）
              <el-button link type="primary" :disabled="previewing || submitting" @click="discardEditsAndPreview">按新设置重新生成</el-button>
            </template>
          </el-alert>
          <el-alert v-if="previewError || chunkError" type="error" :closable="false" class="kb-workbench__alert">
            <template #title>
              {{ previewError || chunkError }}
              <el-button link type="primary" @click="isDocument ? load() : runPreview()">重试</el-button>
            </template>
          </el-alert>
          <el-alert v-if="isSetup && imageHint" type="info" :closable="false" class="kb-workbench__alert" :title="imageHint" />

          <el-alert v-if="isDocument && !editable" type="warning" :closable="false" class="kb-workbench__alert"
                    title="文档正在处理或索引失败，暂时不能编辑分片；处理完成后点刷新" />
          <el-alert v-else-if="isDocument && document?.errorMsg" type="warning" :closable="false" class="kb-workbench__alert" :title="document.errorMsg" />

          <div v-if="!isDocument && addingLocal" class="kb-workbench__item kb-workbench__item--new">
            <div class="kb-workbench__item-head">
              <span class="kb-workbench__seq">新分片</span>
              <span class="kb-workbench__count">{{ draftLocal.length }}/{{ catalog.maxSize }} 字</span>
              <span class="kb-workbench__actions">
                <el-button link type="primary" @click="confirmAddLocal">加入</el-button>
                <el-button link @click="addingLocal = false">取消</el-button>
              </span>
            </div>
            <el-input id="kb-workbench-add-content" v-model="draftLocal" type="textarea" aria-label="新分片内容"
                      :aria-invalid="addError || undefined" :aria-describedby="addError ? 'kb-workbench-add-error' : undefined"
                      :autosize="{ minRows: 3, maxRows: 14 }" :maxlength="catalog.maxSize"
                      placeholder="输入新分片内容，加入后会排在最后" @input="addError = false" />
            <p v-if="addError" id="kb-workbench-add-error" class="kb-workbench__field-error" role="alert">请输入新分片内容</p>
          </div>

          <div v-loading="loading || previewing" class="kb-workbench__list"
               v-sliding-highlight="{ items: '.kb-workbench__item:not(.kb-workbench__item--new)' }">
            <el-empty v-if="!isDocument && !previewing && !visibleRows.length"
                      :description="isCreate ? '上传文件并选好设置后，这里实时展示试切结果' : '没有切出分片'" :image-size="60" />
            <el-empty v-else-if="isDocument && !loading && !visibleRows.length" description="没有分片" :image-size="60" />

            <div v-if="isDocument && adding.open" class="kb-workbench__item kb-workbench__item--new">
              <div class="kb-workbench__item-head">
                <span class="kb-workbench__seq">新分片</span>
                <span class="kb-workbench__count">{{ adding.draft.length }}/{{ catalog.maxSize }} 字</span>
                <span class="kb-workbench__actions">
                  <el-button link type="primary" :loading="adding.saving" @click="confirmAdd">保存到文档末尾</el-button>
                  <el-button link :disabled="adding.saving" @click="adding.open = false">取消</el-button>
                </span>
              </div>
              <el-input id="kb-workbench-add-content" v-model="adding.draft" type="textarea" aria-label="新分片内容"
                        :aria-invalid="addError || undefined" :aria-describedby="addError ? 'kb-workbench-add-error' : undefined"
                        :disabled="adding.saving" :autosize="{ minRows: 3, maxRows: 14 }" :maxlength="catalog.maxSize"
                        placeholder="输入新分片内容，保存后会追加到文档末尾" @input="addError = false" />
              <p v-if="addError" id="kb-workbench-add-error" class="kb-workbench__field-error" role="alert">请输入新分片内容</p>
            </div>

            <div v-for="(row, index) in visibleRows" :key="row.key" class="kb-workbench__item"
                 :class="{ 'is-disabled': row.enabled === 0 }">
              <div class="kb-workbench__item-head">
                <span class="kb-workbench__seq">#{{ row.seq + 1 }}</span>
                <el-tag v-if="row.imageUrl" type="primary" size="small" effect="light">图片</el-tag>
                <span class="kb-workbench__count">{{ row.charCount }} 字</span>
                <el-tag v-if="isDocument" :type="vectorTag(row).type" size="small" effect="plain">{{ vectorTag(row).text }}</el-tag>
                <el-tag v-if="isDocument && row.enabled !== 1" type="info" size="small">已停用</el-tag>
                <el-tag v-if="isDocument && row.edited === 1" type="warning" size="small" effect="plain">手工修改</el-tag>
                <el-tag v-if="!isDocument && row.fresh" type="success" size="small" effect="plain">新增</el-tag>
                <el-tag v-if="!isDocument && row.dirty" type="warning" size="small" effect="plain">已编辑</el-tag>
                <span class="kb-workbench__actions">
                  <template v-if="editingKey === row.key">
                    <el-button link type="primary" :loading="saving" @click="saveEdit(row)">保存</el-button>
                    <el-button link :disabled="saving" @click="editingKey = null">取消</el-button>
                  </template>
                  <template v-else>
                    <el-button v-hasPermi="['kb:doc:edit']" link type="primary" icon="Edit" :disabled="!canEditRow"
                               @click="startEdit(row)">编辑</el-button>
                    <el-button v-if="isDocument" v-hasPermi="['kb:doc:edit']" link type="primary"
                               :icon="row.enabled === 1 ? 'Hide' : 'View'" :disabled="!canEditRow"
                               @click="toggle(row)">{{ row.enabled === 1 ? '停用' : '启用' }}</el-button>
                    <el-button v-hasPermi="['kb:doc:edit']" link type="danger" icon="Delete" :disabled="!canEditRow"
                               @click="remove(row, index)">删除</el-button>
                  </template>
                </span>
              </div>
              <!-- 图片分片：缩略图（点击放大）+ 描述正文 -->
              <el-image v-if="row.imageUrl" class="kb-workbench__thumb" :src="adminPreview(row.imageUrl)" loading="lazy" fit="contain"
                        :preview-src-list="[adminOriginal(row.imageUrl)]" preview-teleported hide-on-click-modal />
              <template v-if="editingKey === row.key">
                <el-input id="kb-workbench-edit-content" v-model="draft" type="textarea" aria-label="分片内容"
                          :aria-invalid="editError || undefined" :aria-describedby="editError ? 'kb-workbench-edit-error' : undefined"
                          :disabled="saving" :autosize="{ minRows: 3, maxRows: 16 }" :maxlength="catalog.maxSize"
                          show-word-limit @input="editError = false" />
                <p v-if="editError" id="kb-workbench-edit-error" class="kb-workbench__field-error" role="alert">请输入分片内容</p>
              </template>
              <pre v-else class="kb-workbench__content">{{ row.content }}</pre>
            </div>
          </div>

          <pagination v-if="isDocument && total > 0" v-model:page="query.pageNum" v-model:limit="query.pageSize"
                      :total="total" :page-sizes="[20, 50, 100]" :auto-scroll="false" @pagination="load" />
        </section>
      </div>

      <footer v-if="isSetup" class="kb-workbench__footer">
        <span class="kb-workbench__footer-tip">
          {{ isCreate
            ? '确认无误后提交；没有手工改动时按当前设置自动分片（含图片自动识别），有改动则按编辑结果落库'
            : '提交会按当前设置重新分片（覆盖现有全部分片）；没有手工改动时走自动分片（含图片自动识别）' }}
        </span>
        <span class="kb-workbench__footer-actions">
          <el-button :disabled="submitting" @click="confirmClose(close)">取消</el-button>
          <el-button type="primary" :loading="submitting" :disabled="!canSubmit" @click="submit">{{ submitText }}</el-button>
        </span>
      </footer>
    </div>
  </el-drawer>
</template>

<script setup>
import { adminOriginal, adminPreview } from '@/utils/adminImage'
import feedback from '@/utils/feedback'
/**
 * 全屏左右分栏的分片工作台（Dify 式）：
 * - setup 模式：左栏 = 文件与标题（create）+ 分片设置 + 原文，右栏 = 试切结果——
 *   分片设置任何变更都防抖 700ms 重新试切、实时刷新右栏；右栏可就地编辑/删除/新增，
 *   有手工编辑时暂停自动刷新（防止覆盖），提供"放弃编辑并重新生成"。上传新文档与重新分片都从这里进，
 *   提交按钮在本组件内完成（无改动走自动分片含图片识别，有改动按编辑结果整体落库）。
 * - document 模式：左栏 = 按需重新解析的源文件原文，右栏 = 该文档已入库的分片，
 *   编辑/停用/删除/新增即时落库；图片分片带缩略图（imageUrl）。
 * 中间分隔条可拖拽调整两栏比例。
 */
import { ElMessageBox } from 'element-plus'
import { useMediaQuery } from '@vueuse/core'
import {
  addKbChunk,
  addKbDocument,
  deleteKbChunk,
  getKbDocumentText,
  listKbChunks,
  previewChunks,
  rechunkKbDocument,
  reembedKbDocument,
  setKbChunkEnabled,
  updateKbChunk
} from '@/api/kb/document'
import { getToken } from '@/utils/auth'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import ChunkConfigForm, { defaultChunkConfig } from './ChunkConfigForm.vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  /** document = 编辑已入库文档的分片；setup = 上传/重新分片的全屏实时试切 */
  mode: { type: String, default: 'document' },
  /** setup 子类型：create = 上传新文档（工作台内选文件）；rechunk = 对已有文档重新分片（需传 document） */
  kind: { type: String, default: 'create' },
  document: { type: Object, default: null },
  catalog: { type: Object, required: true },
  embeddingConfigured: { type: Boolean, default: false },
  visionConfigured: { type: Boolean, default: false }
})
const emit = defineEmits(['update:visible', 'changed', 'done', 'closed'])

const MAX_SIZE = 20 * 1024 * 1024
const uploadUrl = import.meta.env.VITE_APP_BASE_API + '/file/upload'
const uploadHeaders = { Authorization: 'Bearer ' + getToken() }
const PREVIEW_DEBOUNCE = 700

const STATUS = { PARSING: ['解析中', 'warning'], EMBEDDING: ['向量化中', 'warning'], READY: ['就绪', 'success'], FAILED: ['失败', 'danger'] }

const isDocument = computed(() => props.mode === 'document')
const isSetup = computed(() => props.mode === 'setup')
const isCreate = computed(() => isSetup.value && props.kind === 'create')
const active = ref(false)
const mobileDrawer = useMediaQuery('(max-width: 780px)')
const mobilePane = ref('source')

const headerTitle = computed(() => {
  if (isDocument.value) return `分片编辑：${props.document?.title || ''}`
  return isCreate.value ? '上传文档到知识库' : `重新分片：${props.document?.title || ''}`
})
const submitText = computed(() => (isCreate.value ? '保存并建立索引' : '应用并重新分片'))

// ---- 左栏：setup-create 的文件与标题 ----
const uploadRef = ref(null)
const uploaded = ref(null)
const fileList = ref([])
const uploading = ref(false)
const title = ref('')

const SUPPORTED = ['txt', 'md', 'pdf', 'docx', 'doc', 'xlsx', 'xls']

function beforeUpload(file) {
  const ext = file.name.includes('.') ? file.name.split('.').pop().toLowerCase() : ''
  if (!SUPPORTED.includes(ext)) {
    feedback.error('仅支持 txt / md / pdf / docx / doc / xlsx / xls 文件')
    return false
  }
  if (file.size > MAX_SIZE) {
    feedback.error('文件不能超过 20MB')
    return false
  }
  uploading.value = true
  return true
}

/** 上传新文件时把策略重置为该文件类型的默认（Excel → 行分块）；上一份文件的策略偏好不跨文件保留 */
function onUploaded(res, file) {
  uploading.value = false
  if (res?.code !== 200 || !res.data?.url) {
    feedback.error(res?.msg || `「${file.name}」上传失败`)
    fileList.value = []
    return
  }
  uploaded.value = { url: res.data.url, name: file.name, size: file.size }
  if (!title.value) title.value = file.name.replace(/\.[^.]+$/, '')
  const ext = file.name.includes('.') ? file.name.split('.').pop().toLowerCase() : ''
  const preferred = (ext === 'xlsx' || ext === 'xls') ? 'EXCEL' : 'PARAGRAPH'
  if (config.value && config.value.strategy !== preferred) {
    config.value = defaultChunkConfig(props.catalog, preferred)
    feedback.info(preferred === 'EXCEL' ? '已为 Excel 文件选用「Excel 行分块」策略，可在左侧更换' : '已重置为默认分片策略')
  }
  runPreview()
}

function onUploadError() {
  uploading.value = false
  feedback.error('上传失败，请稍后重试')
}

function onRemove() {
  previewSeq += 1
  previewing.value = false
  previewError.value = ''
  previewSignature.value = ''
  uploaded.value = null
  preview.value = null
  resetLocal()
  text.value = ''
  text.charCount = 0
}

function onExceed() {
  feedback.warning('一次只能上传一个文件；要换文件请先移除当前文件')
}

// ---- 左栏：分片设置（实时试切） ----
const config = ref(null)
const preview = ref(null)
const previewing = ref(false)
const previewError = ref('')
const previewSignature = ref('')
/** 配置已变更但右侧仍展示旧结果（有手工编辑时暂停自动刷新，等人工确认） */
const configStale = ref(false)
let previewSeq = 0
let debounceTimer = null
let inFlightPreviewKey = ''

const canPreview = computed(() => (isCreate.value ? !!uploaded.value : !!props.document?.fileUrl))
const previewPayload = computed(() => {
  const source = props.visible && isSetup.value && setupSource()
  return source && config.value ? { ...source, chunk: chunkPayload(), full: true } : null
})
const previewKey = computed(() => previewPayload.value ? JSON.stringify(previewPayload.value) : '')

const liveText = computed(() => {
  if (!canPreview.value) return ''
  if (previewing.value) return '正在按当前设置重新试切…'
  return '修改设置后自动更新试切结果'
})

const imageHint = computed(() => {
  if (!preview.value?.imageCount) return ''
  if (!props.visionConfigured) {
    return `该文档含 ${preview.value.imageCount} 张图片：当前未启用视觉模型，图片只会存储不会识别（无法被检索与展示）。到「AI助手 → 模型配置」启用「视觉」类型模型后重新分片即可补齐`
  }
  return `该文档含 ${preview.value.imageCount} 张图片，保存后自动识别描述并追加为图片分片（不占上方的分片数）`
})

/** setup 模式的试切来源（文件地址与标题） */
function setupSource() {
  if (isCreate.value) {
    return uploaded.value ? { fileUrl: uploaded.value.url, fileName: uploaded.value.name, title: title.value } : null
  }
  const doc = props.document
  return doc?.fileUrl ? { fileUrl: doc.fileUrl, fileName: doc.fileName, title: doc.title } : null
}

function chunkPayload() {
  const c = config.value
  return { strategy: c.strategy, chunkSize: c.chunkSize, overlap: c.overlap, prefix: c.prefix, headingLevel: c.headingLevel, separator: c.separator }
}

/** 按当前设置试切（full 取数：全部分片 + 原文）；乱序响应只认最新一次；在途期间出现了手工编辑则不覆盖 */
async function runPreview() {
  const payload = previewPayload.value
  const key = previewKey.value
  if (!payload || hasLocalDraft.value || (previewing.value && inFlightPreviewKey === key)) return
  const requestId = ++previewSeq
  inFlightPreviewKey = key
  previewing.value = true
  previewError.value = ''
  configStale.value = false
  try {
    const res = await previewChunks(payload)
    if (requestId !== previewSeq || key !== previewKey.value) return
    if (hasLocalDraft.value) {
      // 请求在途时用户已经开始编辑：新结果挂起等人工确认，不覆盖编辑
      configStale.value = true
      return
    }
    preview.value = res.data
    previewSignature.value = key
    resetLocal()
    text.value = res.data?.text || ''
    text.charCount = res.data?.charCount || 0
    text.truncated = !!res.data?.textTruncated
    text.error = ''
  } catch (e) {
    if (requestId !== previewSeq || key !== previewKey.value) return
    previewError.value = e?.message || '暂时无法生成试切结果。'
    if (!hasLocalDraft.value) {
      preview.value = null
      previewSignature.value = ''
      resetLocal()
      text.value = ''
      text.charCount = 0
    }
    // 失败原因（如问答对策略没找到问答格式）由请求拦截器弹出
  } finally {
    if (requestId === previewSeq) previewing.value = false
  }
}

/** 配置变更（防抖）：没有手工编辑就实时重新试切；有则挂起等人工确认 */
function watchConfig() {
  clearTimeout(debounceTimer)
  if (!previewKey.value) return
  configStale.value = hasLocalDraft.value && previewKey.value !== previewSignature.value
  debounceTimer = setTimeout(() => {
    if (!previewKey.value || previewKey.value === previewSignature.value || hasLocalDraft.value) return
    runPreview()
  }, PREVIEW_DEBOUNCE)
}

watch(previewKey, watchConfig)

// ---- 左栏原文（document 按需重新解析；setup 直接用预览返回） ----
const text = reactive({ value: '', loading: false, error: '', truncated: false, charCount: 0 })
let textRequest = 0

async function loadText() {
  if (!props.document?.id) return
  const request = ++textRequest
  text.loading = true
  text.error = ''
  try {
    const res = await getKbDocumentText(props.document.id)
    if (request !== textRequest) return
    text.value = res.data?.text || ''
    text.charCount = res.data?.charCount || 0
    text.truncated = !!res.data?.truncated
  } catch (e) {
    if (request !== textRequest) return
    text.value = ''
    text.error = '源文件解析失败（文件可能已被清理）；编辑分片不受影响'
  } finally {
    if (request === textRequest) text.loading = false
  }
}

const textMeta = computed(() => (text.loading ? '解析中…' : text.charCount ? `${text.charCount} 字` : ''))

// ---- 右栏：document 模式（分页 + 即时落库） ----
const loading = ref(false)
const chunkError = ref('')
let chunkRequest = 0
const rows = ref([])
const total = ref(0)
const query = reactive({ pageNum: 1, pageSize: 50, keyword: '' })
const editingKey = ref(null)
const draft = ref('')
const editError = ref(false)
const saving = ref(false)
const adding = reactive({ open: false, draft: '', saving: false })
const addError = ref(false)

const editable = computed(() => props.document?.status === 'READY')
const mutationPending = computed(() => submitting.value || saving.value || adding.saving || reembedding.value)
const canEditRow = computed(() => !mutationPending.value && (isDocument.value ? editable.value : !previewing.value))
const strategyLabel = computed(() => {
  const code = isDocument.value ? props.document?.chunkStrategy : (config.value?.strategy || preview.value?.strategy)
  return props.catalog.strategies.find((s) => s.code === code)?.label || '段落合并（推荐）'
})
const statusText = computed(() => (STATUS[props.document?.status] || [props.document?.status])[0])
const statusType = computed(() => (STATUS[props.document?.status] || [])[1] || 'info')

async function load() {
  if (!props.document?.id) return
  const request = ++chunkRequest
  loading.value = true
  chunkError.value = ''
  try {
    const res = await listKbChunks(props.document.id, { ...query })
    if (request !== chunkRequest) return
    rows.value = (res.rows || []).map((r) => ({ ...r, key: 'c' + r.id }))
    total.value = Number(res.total || 0)
  } catch {
    if (request === chunkRequest) chunkError.value = '分片加载失败，请重试。'
  } finally {
    if (request === chunkRequest) loading.value = false
  }
}

function reload() {
  query.pageNum = 1
  load()
}

/** 向量状态标签：未启用向量模型时统一说明，避免"过期"误导 */
function vectorTag(row) {
  if (!props.embeddingConfigured) return { type: 'info', text: row.vectorStatus === 'NONE' ? '无向量' : '向量未启用' }
  if (row.vectorStatus === 'OK') return { type: 'success', text: '已向量化' }
  if (row.vectorStatus === 'STALE') return { type: 'warning', text: '向量过期' }
  return { type: 'info', text: '无向量' }
}

function startEdit(row) {
  editingKey.value = row.key
  draft.value = row.content
  editError.value = false
  focusChunkField('kb-workbench-edit-content')
}

async function focusChunkField(id) {
  await nextTick()
  const input = document.getElementById(id)
  input?.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'instant' })
  input?.focus({ preventScroll: true })
}

async function toggle(row) {
  const enable = row.enabled !== 1
  await setKbChunkEnabled(row.id, enable ? 1 : 0)
  row.enabled = enable ? 1 : 0
  feedback.success(enable ? '已启用，参与检索' : '已停用，不再参与检索')
  emit('changed')
}

async function remove(row, index) {
  if (isDocument.value) {
    const action = await ElMessageBox.confirm(`确认删除分片 #${row.seq + 1}？删除后无法恢复（重新分片可重新生成）。`, '删除分片', { type: 'warning' })
      .catch(() => 'cancel')
    if (action === 'cancel') return
    await deleteKbChunk(row.id)
    feedback.success('已删除')
    await load()
    emit('changed')
  } else {
    localChunks.value.splice(index, 1)
    renumber()
  }
}
async function saveEdit(row) {
  if (saving.value || editingKey.value !== row.key) return
  const content = draft.value
  if (!content.trim()) {
    editError.value = true
    await focusChunkField('kb-workbench-edit-content')
    return
  }
  if (isDocument.value) {
    saving.value = true
    try {
      const res = await updateKbChunk(row.id, content)
      const warning = res.data?.warning
      if (warning) feedback.warning(warning)
      else feedback.success(res.data?.vectorized ? '已保存，向量已重新生成' : '已保存分片')
      row.content = content.trim()
      row.charCount = row.content.length
      row.edited = 1
      row.vectorStatus = res.data?.vectorized ? 'OK' : 'NONE'
      editingKey.value = null
      emit('changed')
    } catch (e) {
      /* 校验失败由请求拦截器弹出 */
    } finally {
      saving.value = false
    }
  } else {
    row.content = content.trim()
    row.charCount = row.content.length
    row.dirty = true
    row.fresh = false
    editingKey.value = null
  }
}

function startAdd() {
  adding.open = true
  adding.draft = ''
  addError.value = false
  focusChunkField('kb-workbench-add-content')
}

/** 保存新分片：追加到文档末尾，然后跳到最后一页让用户看见它 */
async function confirmAdd() {
  if (adding.saving || !adding.open) return
  const content = adding.draft
  if (!content.trim()) {
    addError.value = true
    await focusChunkField('kb-workbench-add-content')
    return
  }
  adding.saving = true
  try {
    const res = await addKbChunk(props.document.id, content)
    const warning = res.data?.warning
    if (warning) feedback.warning(warning)
    adding.open = false
    await load()
    query.pageNum = Math.max(1, Math.ceil(total.value / query.pageSize))
    await load()
    feedback.success(`已追加为第 ${total.value} 块`)
    emit('changed')
  } catch (e) {
    /* 校验失败由请求拦截器弹出 */
  } finally {
    adding.saving = false
  }
}

const reembedding = ref(false)

async function reembed() {
  const doc = props.document
  if (!doc?.id || reembedding.value) return
  reembedding.value = true
  try {
    await ElMessageBox.confirm(`只重算「${doc.title}」的向量，保留当前分片和手工修改。`, '重新向量化', {
      confirmButtonText: '提交重新向量化', cancelButtonText: '取消', type: 'info'
    })
    await reembedKbDocument(doc.id)
    feedback.success('已提交重新向量化')
    emit('changed')
  } catch {
    // 取消确认或接口拒绝时保留现有内容。
  } finally {
    reembedding.value = false
  }
}

// ---- 右栏：setup 模式（本地编辑，提交时整体交给提交逻辑） ----
const localChunks = ref([])
const addingLocal = ref(false)
const draftLocal = ref('')
let originalContents = []

function resetLocal() {
  localChunks.value = (preview.value?.items || []).map((i) => ({ key: 'p' + i.seq, seq: i.seq, content: i.content, charCount: i.charCount, enabled: 1, edited: 0, imageUrl: null, dirty: false, fresh: false }))
  originalContents = localChunks.value.map((c) => c.content)
  addingLocal.value = false
  draftLocal.value = ''
  editingKey.value = null
}

const editCount = computed(() => {
  if (isDocument.value) return 0
  const edited = localChunks.value.filter((c) => c.dirty || c.fresh).length
  const survivors = localChunks.value.filter((c) => !c.fresh).length
  return edited + Math.max(0, originalContents.length - survivors)
})
const hasLocalDraft = computed(() => isSetup.value && (editCount.value > 0 || editingKey.value != null || addingLocal.value))

async function discardEditsAndPreview() {
  const confirmed = await ElMessageBox.confirm('继续将放弃本次试切中的编辑、删除和新增。', '放弃试切编辑', {
    type: 'warning', confirmButtonText: '放弃并重新生成', cancelButtonText: '继续编辑'
  }).catch(() => false)
  if (!confirmed || !props.visible) return
  resetLocal()
  runPreview()
}

function renumber() {
  localChunks.value.forEach((c, i) => { c.seq = i })
}

function addLocal() {
  addingLocal.value = true
  draftLocal.value = ''
  addError.value = false
  focusChunkField('kb-workbench-add-content')
}

async function confirmAddLocal() {
  if (!addingLocal.value) return
  const content = draftLocal.value.trim()
  if (!content) {
    addError.value = true
    await focusChunkField('kb-workbench-add-content')
    return
  }
  localChunks.value.push({ key: 'n' + Date.now(), seq: localChunks.value.length, content, charCount: content.length, enabled: 1, edited: 0, imageUrl: null, dirty: false, fresh: true })
  addingLocal.value = false
  draftLocal.value = ''
}

const visibleRows = computed(() => (isDocument.value ? rows.value : localChunks.value))

// ---- 提交（setup 模式） ----
const submitting = ref(false)
const canSubmit = computed(() => Boolean(
  preview.value && previewKey.value === previewSignature.value && !previewing.value &&
  !editingKey.value && !addingLocal.value && !submitting.value
))

/** 没有手工改动 → chunks 传 undefined 走自动分片（图片识别/向量都由后台补）；有改动 → 按编辑结果整体落库 */
async function submit() {
  if (!canSubmit.value) return
  const edited = editCount.value > 0
  const chunks = edited ? localChunks.value.map((c) => c.content.trim()).filter(Boolean) : undefined
  const chunk = chunkPayload()
  if (edited && !chunks.length) {
    feedback.error('请至少保留一个分片')
    return
  }
  submitting.value = true
  try {
    if (isCreate.value) {
      await addKbDocument({ fileUrl: uploaded.value.url, fileName: uploaded.value.name, fileSize: uploaded.value.size,
        title: title.value, chunk, chunks })
      feedback.success(chunks
        ? `「${uploaded.value.name}」已按编辑结果（${chunks.length} 块）上传，正在建立索引`
        : `「${uploaded.value.name}」已上传，正在后台分片并建立索引`)
    } else {
      const docEdited = props.document.editedChunks || 0
      if (docEdited > 0) {
        await ElMessageBox.confirm(`将覆盖全部分片，其中 ${docEdited} 个手工修改过的分片会丢失，且无法恢复。确定继续？`,
          '覆盖手工修改', { type: 'warning', confirmButtonText: '覆盖并重新分片', cancelButtonText: '取消' })
      }
      await rechunkKbDocument(props.document.id, { chunk, chunks, force: docEdited > 0 })
      feedback.success(chunks ? '已按编辑结果覆盖全部分片' : '已提交重新分片')
    }
    close()
    emit('done')
  } catch (e) {
    /* 取消确认或接口失败：错误提示由请求拦截器统一弹出 */
  } finally {
    submitting.value = false
  }
}

// ---- 打开 / 关闭 ----
watch(() => props.visible, (open) => {
  if (!open) {
    editingKey.value = null
    clearTimeout(debounceTimer)
    previewSeq += 1
    textRequest += 1
    chunkRequest += 1
    return
  }
  active.value = isDocument.value ? !!props.document : true
  mobilePane.value = isDocument.value ? 'chunks' : 'source'
  configStale.value = false
  previewing.value = false
  previewError.value = ''
  previewSignature.value = ''
  chunkError.value = ''
  adding.open = false
  adding.draft = ''
  addError.value = false
  editError.value = false
  if (isDocument.value) {
    Object.assign(query, { pageNum: 1, keyword: '' })
    Object.assign(text, { value: '', error: '', charCount: 0, truncated: false })
    rows.value = []
    total.value = 0
    loadText()
    load()
  } else {
    // setup：create 从默认策略开始（清空上传状态）；rechunk 沿用文档当前的策略与参数
    uploaded.value = null
    fileList.value = []
    title.value = ''
    preview.value = null
    resetLocal()
    text.value = ''
    text.charCount = 0
    text.truncated = false
    config.value = isCreate.value
      ? defaultChunkConfig(props.catalog)
      : storedConfig(props.document)
    // el-upload 自己维护着已选文件列表（limit=1 时上次的文件会一直占着名额），显式清空
    nextTick(() => uploadRef.value?.clearFiles())
  }
})

function storedConfig(doc) {
  const base = defaultChunkConfig(props.catalog, doc?.chunkStrategy || 'PARAGRAPH')
  try {
    return { ...base, ...(doc?.chunkParams ? JSON.parse(doc.chunkParams) : {}) }
  } catch (e) {
    return base
  }
}

function close() {
  emit('update:visible', false)
}

function onClosed() {
  active.value = false
  emit('closed')
}

async function confirmClose(done) {
  if (mutationPending.value) return
  if (hasLocalDraft.value || editingKey.value != null || adding.open) {
    const confirmed = await ElMessageBox.confirm('关闭工作台会丢失本次未保存的分片编辑。', '关闭分片工作台', {
      type: 'warning', confirmButtonText: '关闭', cancelButtonText: '继续编辑'
    }).catch(() => false)
    if (!confirmed) return
  }
  done()
}

// ---- 拖拽分隔 ----
const srcWidth = ref(46)
let dragStart = null

function setSourceWidth(width) {
  srcWidth.value = Math.min(68, Math.max(32, width))
}

function startDrag(e) {
  if (e.button !== 0) return
  const width = e.currentTarget.parentElement?.clientWidth
  if (!width) return
  e.preventDefault()
  dragStart = { x: e.clientX, startWidth: srcWidth.value, width }
  e.currentTarget.setPointerCapture(e.pointerId)
  e.currentTarget.focus()
}

function moveDivider(e) {
  if (!dragStart) return
  setSourceWidth(dragStart.startWidth + ((e.clientX - dragStart.x) / dragStart.width) * 100)
}
</script>

<style lang="scss" scoped>
.kb-workbench {
  display: flex;
  flex-direction: column;
  height: 100%;
  color: var(--admin-text);
  background: var(--admin-overlay);

  &__header {
    display: flex;
    flex-wrap: wrap;
    gap: 10px;
    align-items: center;
    padding: 12px 20px;
    border-bottom: 1px solid var(--admin-divider);
  }

  &__heading {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
    min-width: 0;
  }

  &__title {
    font-size: 15px;
    font-weight: 600;
    overflow-wrap: anywhere;
  }

  &__effect {
    margin: 0;
    padding: 8px 20px;
    border-bottom: 1px solid var(--el-border-color-lighter);
    color: var(--el-text-color-secondary);
    background: var(--el-fill-color-light);
    font-size: 13px;
  }

  &__summary {
    display: flex;
    flex-wrap: wrap;
    gap: 10px;
    align-items: center;
    margin-left: auto;
    font-size: 13px;
    color: var(--el-text-color-regular);
  }

  &__warn {
    color: var(--el-color-warning);
  }

  &__field-error {
    margin: 4px 0 0;
    color: var(--el-color-danger);
    font-size: 12px;
  }

  &__main {
    display: flex;
    flex: 1;
    min-height: 0;
  }

  &__pane-switch {
    display: none;
  }

  &__src {
    display: flex;
    flex-direction: column;
    min-width: 0;
    width: var(--kb-source-width);
    overflow: hidden;
    background: var(--admin-surface);
  }

  // setup-create：上传区 + 标题
  &__upload {
    padding: 14px 16px 4px;
  }

  &__upload-zone {
    width: 100%;

    :deep(.el-upload-dragger) {
      padding: 18px 10px;
    }
  }

  &__upload-tip {
    margin-top: 4px;
    font-size: 12px;
    line-height: 1.5;
    color: var(--el-text-color-secondary);
  }

  &__title-input {
    margin-top: 10px;
  }

  // setup：配置卡
  &__config {
    display: flex;
    flex-direction: column;
    margin: 12px 16px 0;
    border: 1px solid var(--el-border-color-lighter);
    border-radius: 8px;
    background: var(--el-fill-color-extra-light);
  }

  &__config-head {
    border-bottom: 1px solid var(--el-border-color-lighter);
  }

  &__config-body {
    padding: 12px 14px 2px;
    max-height: 46vh;
    overflow: auto;
  }

  &__live {
    display: inline-flex;
    gap: 5px;
    align-items: center;
    font-size: 12px;
    font-weight: 400;
    color: var(--el-text-color-secondary);

    &.is-busy {
      color: var(--el-color-primary);
    }
  }

  &__src-body {
    flex: 1;
    overflow: auto;
    padding: 12px 16px;

    pre {
      margin: 0;
      font-family: inherit;
      font-size: 13px;
      line-height: 1.7;
      white-space: pre-wrap;
      word-break: break-all;
    }
  }

  &__divider {
    width: 8px;
    flex-shrink: 0;
    cursor: col-resize;
    touch-action: none;
    background: var(--el-border-color-lighter);
    transition: background 0.2s;

    &:hover,
    &:focus-visible {
      background: var(--el-color-primary-light-7);
    }
  }

  &__chunks {
    display: flex;
    flex-direction: column;
    flex: 1;
    min-width: 0;
  }

  &__pane-head {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
    padding: 8px 16px;
    font-size: 13px;
    font-weight: 600;
    border-bottom: 1px solid var(--admin-divider);

    &--bar {
      font-weight: 400;
    }
  }

  &__pane-meta {
    font-weight: 400;
    color: var(--el-text-color-secondary);
  }

  &__chunk-search {
    flex: 1 1 160px;
    width: 220px;
    max-width: 260px;
  }

  &__alert {
    margin: 8px 16px 0;
  }

  &__list {
    --sliding-highlight-background: var(--admin-hover);
    --sliding-highlight-radius: 8px;
    flex: 1;
    min-height: 120px;
    overflow: auto;
    padding: 12px 16px;
  }

  &__item {
    margin-bottom: 10px;
    padding: 8px 12px;
    border: 1px solid var(--el-border-color-lighter);
    border-radius: 8px;
    transition: border-color 0.2s, box-shadow 0.2s;

    &:hover {
      border-color: var(--el-color-primary-light-5);
    }

    &.is-disabled {
      background: var(--el-fill-color-lighter);
      opacity: 0.7;
    }

    &--new {
      border-color: var(--el-color-primary-light-5);
    }
  }

  &__item-head {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    align-items: center;
    margin-bottom: 4px;
    font-size: 12px;
  }

  &__seq {
    padding: 1px 7px;
    font-size: 12px;
    font-weight: 600;
    color: var(--el-color-primary);
    background: var(--el-color-primary-light-9);
    border-radius: 10px;
  }

  &__count {
    color: var(--el-text-color-secondary);
  }

  &__actions {
    margin-left: auto;
  }

  &__thumb {
    display: block;
    width: 200px;
    max-width: 100%;
    height: 120px;
    margin: 4px 0;
    border-radius: 6px;
    cursor: zoom-in;
  }

  &__content {
    max-height: 320px;
    margin: 4px 0 0;
    overflow: auto;
    font-family: inherit;
    font-size: 13px;
    line-height: 1.6;
    white-space: pre-wrap;
    word-break: break-all;
  }

  &__footer {
    display: flex;
    gap: 12px;
    align-items: center;
    justify-content: space-between;
    padding: 10px 20px;
    border-top: 1px solid var(--admin-divider);
  }

  &__footer-tip {
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  &__footer-actions {
    display: flex;
    flex: none;
    gap: 8px;

    :deep(.el-button + .el-button) {
      margin-left: 0;
    }
  }
}

@media (max-width: 780px) {
  .kb-workbench {
    &__header,
    &__effect,
    &__footer {
      padding-inline: 12px;
    }

    &__heading {
      flex-basis: 100%;
    }

    &__summary {
      margin-left: 0;
      margin-right: auto;
    }

    &__pane-switch {
      --sliding-highlight-background: var(--admin-hover);
      --sliding-highlight-radius: 6px;
      --sliding-selected-background: var(--admin-selected);
      --sliding-selected-radius: 6px;
      display: flex;
      gap: 6px;
      padding: 4px 12px;
      border-bottom: 1px solid var(--el-border-color-lighter);
      background: var(--el-bg-color);

      button {
        flex: 1;
        min-height: 42px;
        padding: 0 4px;
        border: 0;
        border-bottom: 2px solid transparent;
        color: var(--el-text-color-regular);
        background: transparent;
        cursor: pointer;
      }

      button[aria-pressed='true'] {
        border-bottom-color: var(--el-color-primary);
        color: var(--el-color-primary);
        font-weight: 600;
      }
    }

    &__main {
      &[data-pane='source'] .kb-workbench__chunks,
      &[data-pane='chunks'] .kb-workbench__src,
      .kb-workbench__divider { display: none; }
    }

    &__src {
      width: 100%;
      overflow: auto;
    }

    &__src-body {
      flex: 1 0 auto;
      overflow: visible;
    }

    &__config {
      flex-shrink: 0;
      margin-inline: 12px;
    }

    &__config-body {
      max-height: none;
      overflow: visible;
    }

    &__footer {
      flex-wrap: wrap;
      gap: 6px;
    }

    &__footer-actions {
      justify-content: flex-end;
      margin-left: auto;
    }

    &__header :deep(.el-button),
    &__footer-actions :deep(.el-button),
    &__pane-head--bar :deep(.el-button) {
      min-height: 40px;
    }
  }
}
</style>

<style lang="scss">
/* 全屏抽屉：去掉默认内边距让左右分栏撑满（抽屉本体是传送门元素，scoped 够不着） */
html.admin-editorial-shell .kb-workbench-drawer {
  .el-drawer__body {
    display: flex;
    flex: 1;
    padding: 0;

    .kb-workbench {
      flex: 1;
      min-width: 0;
    }
  }
}
</style>
