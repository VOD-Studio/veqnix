<template>
  <PageShell title="知识库" description="管理文档、分片、索引与检索结果">
    <template #actions>
      <el-button v-hasPermi="['kb:doc:add']" type="primary" icon="Upload" :disabled="!catalog"
                 @click="openSetup('create', null, $event.currentTarget)">上传文档</el-button>
    </template>
    <div class="app-container kb-doc-admin">
      <dl v-if="statsReady" class="kb-doc-admin__stats" aria-label="知识库概览">
        <div v-for="card in statCards" :key="card.label" class="kb-doc-admin__stat">
          <dt>{{ card.label }}</dt>
          <dd>{{ card.value }}</dd>
        </div>
      </dl>
      <p v-else-if="statsFailed" class="kb-doc-admin__capabilities" role="status">暂时无法读取知识库概览。</p>

      <section class="kb-doc-admin__documents" aria-labelledby="kb-documents-title">
        <header class="kb-doc-admin__section-header">
          <div>
            <h2 id="kb-documents-title">文档</h2>
            <div v-if="statsReady" class="kb-doc-admin__capabilities">
              <span :title="embeddingTag.hint">向量模型 <strong>{{ embeddingTag.text }}</strong></span>
              <span :title="visionTag.hint">图片识别 <strong>{{ visionTag.text }}</strong></span>
            </div>
          </div>
          <el-button v-if="stats.embeddingConfigured" v-hasPermi="['kb:doc:rebuild']" icon="RefreshRight"
                     :loading="reembeddingAll"
                     @click="handleReembedAll">全量重新向量化</el-button>
        </header>
        <el-alert v-if="stats.embeddingConfigured && stats.staleDocuments > 0"
                  type="warning" :closable="false" class="kb-doc-admin__alert"
                  :title="`${stats.staleDocuments} 份文档的向量需要更新，当前仍可按关键词检索。`" />
        <el-alert v-if="catalogFailed" type="error" :closable="false" class="kb-doc-admin__alert">
          <template #title>
            分片策略暂未加载，编辑工作台暂不可用。
            <el-button link type="primary" @click="getCatalog">重试</el-button>
          </template>
        </el-alert>

        <el-form ref="queryRef" :model="queryParams" class="kb-doc-admin__filters" label-position="top" @submit.prevent="handleQuery">
          <el-form-item label="文档标题" prop="title" class="kb-doc-admin__filter-title">
            <el-input v-model="queryParams.title" placeholder="搜索标题" clearable />
          </el-form-item>
          <el-form-item label="索引状态" prop="status">
            <el-select v-model="queryParams.status" placeholder="全部" clearable>
              <el-option v-for="(s, key) in STATUS" :key="key" :label="s.text" :value="key" />
            </el-select>
          </el-form-item>
          <el-form-item label="启用" prop="enabled">
            <el-select v-model="queryParams.enabled" placeholder="全部" clearable>
              <el-option label="启用" :value="1" />
              <el-option label="停用" :value="0" />
            </el-select>
          </el-form-item>
          <div class="kb-doc-admin__filter-actions">
            <el-button type="primary" icon="Search" native-type="submit">搜索</el-button>
            <el-button @click="resetQuery">重置</el-button>
          </div>
        </el-form>

        <p class="kb-doc-admin__tip">重新分片可先试切，提交会覆盖原分片及手工修改。重新向量化保留分片和手工修改，只重算向量。</p>

        <el-alert v-if="refreshError" type="error" :closable="false" class="kb-doc-admin__alert">
          <template #title>
            {{ refreshError }}
            <el-button link type="primary" @click="getList()">重试</el-button>
          </template>
        </el-alert>
        <AdminTableState :loading="loading" :error="listError" :rows="list"
                         empty-text="没有符合条件的文档" @retry="getList">
          <el-table @row-click="previewYunduRow" ref="documentTable" :data="list" row-key="id" max-height="max(300px, calc(100dvh - 300px))">
            <el-table-column label="文档" :min-width="compact ? 156 : 230">
              <template #default="{ row }">
                <span class="kb-doc-admin__title">{{ row.title }}</span>
                <div class="kb-doc-admin__file">{{ row.fileName }}</div>
                <div v-if="compact" class="kb-doc-admin__mobile-state">
                  <el-tag :type="statusOf(row).type" effect="light" size="small">{{ statusOf(row).text }}</el-tag>
                  <span>{{ row.chunkCount }} 块</span>
                  <span>{{ row.enabled === 1 ? '已启用' : '已停用' }}</span>
                </div>
                <div v-if="compact && row.errorMsg" class="kb-doc-admin__error">{{ row.errorMsg }}</div>
              </template>
            </el-table-column>
            <el-table-column v-if="!compact" label="索引状态" min-width="150">
              <template #default="{ row }">
                <el-tag :type="statusOf(row).type" effect="light">
                  {{ statusOf(row).text }}
                </el-tag>
                <el-tooltip v-if="row.errorMsg" :content="row.errorMsg" placement="top" :show-after="200">
                  <div class="kb-doc-admin__error" :class="{ 'is-warn': row.status === 'READY' }">{{ row.errorMsg }}</div>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column v-if="!compact" label="分片信息" min-width="180">
              <template #default="{ row }">
                <span>{{ row.chunkCount }} 块 · {{ strategyLabel(row.chunkStrategy) }}</span>
                <div class="kb-doc-admin__file">
                  {{ row.charCount }} 字
                  <template v-if="row.editedChunks > 0"> · {{ row.editedChunks }} 手工修改</template>
                  <template v-if="row.disabledChunks > 0"> · {{ row.disabledChunks }} 停用</template>
                  <template v-if="row.imageCount > 0"> · {{ row.imageCount }} 张图片</template>
                  <template v-if="row.imageFailedCount > 0">（{{ row.imageFailedCount }} 未识别）</template>
                </div>
              </template>
            </el-table-column>
            <el-table-column v-if="!compact" label="上传信息" min-width="155">
              <template #default="{ row }">
                <span>{{ parseTime(row.createTime) }}</span>
                <div class="kb-doc-admin__file"><YunduAvatar v-if="row.createBy" :name="row.createBy" :account="row.createBy" :src="row.avatar" :size="23" />{{ [row.createBy, formatSize(row.fileSize)].filter(Boolean).join(' · ') }}</div>
              </template>
            </el-table-column>
            <el-table-column v-if="!compact" label="启用" width="76" align="center">
              <template #default="{ row }">
                <el-switch :model-value="row.enabled === 1" :disabled="!canEdit || pendingRows.has(row.id)"
                           :aria-label="`启用文档 ${row.title}`" @change="(v) => toggleEnabled(row, v)" />
              </template>
            </el-table-column>
            <el-table-column label="操作" :width="compact ? 114 : 153" align="center">
              <template #default="{ row }">
                <div class="kb-doc-admin__row-actions">
                  <el-button link type="primary" :disabled="isBusy(row) || !catalog"
                             @click="openChunks(row, $event.currentTarget)">分片</el-button>
                  <el-dropdown v-if="canManage" :id="`kb-doc-actions-${row.id}`" trigger="click" placement="bottom-end"
                               :disabled="pendingRows.has(row.id)" @command="(command) => onDocumentAction(command, row)">
                    <el-button link :aria-label="`${row.title}的更多操作`">
                      更多<el-icon><ArrowDown /></el-icon>
                    </el-button>
                    <template #dropdown>
                      <el-dropdown-menu class="admin-sliding-dropdown" v-sliding-highlight="adminDropdownHighlight">
                        <el-dropdown-item v-if="canRebuild" :disabled="isBusy(row) || !catalog" command="rechunk">重新分片</el-dropdown-item>
                        <el-dropdown-item v-if="stats.embeddingConfigured && canRebuild" :disabled="row.status !== 'READY'" command="reembed">重新向量化</el-dropdown-item>
                        <el-dropdown-item v-if="compact && canEdit" command="toggle">{{ row.enabled === 1 ? '停用文档' : '启用文档' }}</el-dropdown-item>
                        <el-dropdown-item v-if="canEdit" command="rename">改名</el-dropdown-item>
                        <el-dropdown-item v-if="canRemove" divided command="delete" class="kb-doc-admin__destructive">删除</el-dropdown-item>
                      </el-dropdown-menu>
                    </template>
                  </el-dropdown>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </AdminTableState>
        <pagination v-if="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize"
                    :total="total" :auto-scroll="false" :pager-count="compact ? 5 : 7"
                    :layout="compact ? 'prev, pager, next' : 'total, sizes, prev, pager, next'"
                    :page-sizes="[10, 20, 50]" class="kb-doc-admin__pagination" @pagination="handlePagination" />
      </section>

      <el-card shadow="never" class="kb-doc-admin__probe">
        <template #header>检索测试</template>
        <el-input v-model="probe.query" placeholder="输入要检索的问题" clearable @clear="resetProbe" @keyup.enter="runProbe">
          <template #append>
            <el-button icon="Search" :loading="probe.loading" @click="runProbe">检索</el-button>
          </template>
        </el-input>
        <p v-if="probe.loading" class="kb-doc-admin__probe-result" role="status">正在检索知识库…</p>
        <el-alert v-else-if="probe.error" class="kb-doc-admin__probe-result" type="error" :closable="false" :title="probe.error" />
        <div v-else-if="probe.done" class="kb-doc-admin__probe-result">
          <div class="kb-doc-admin__probe-mode">
            <span>「{{ probe.submitted }}」</span>
            <el-tag v-if="modeTag" :type="modeTag.type" size="small">{{ modeTag.text }}</el-tag>
            <span>命中 {{ probe.hits.length }} 块</span>
          </div>
          <el-empty v-if="!probe.hits.length" description="没有命中相关分片。可以换一组关键词再试。" :image-size="60" />
          <el-collapse v-else>
            <el-collapse-item v-for="(hit, i) in probe.hits" :key="hit.chunkId" :name="hit.chunkId">
              <template #title>
                <span class="kb-doc-admin__hit-title">[{{ i + 1 }}] 《{{ hit.title }}》#{{ hit.seq + 1 }}</span>
                <el-tag v-if="hit.imageUrl" type="primary" size="small" effect="light" class="kb-doc-admin__rank">图片</el-tag>
                <el-tag v-if="hit.keywordRank" size="small" type="info" class="kb-doc-admin__rank">关键词 第{{ hit.keywordRank }}</el-tag>
                <el-tag v-if="hit.vectorRank" size="small" type="success" class="kb-doc-admin__rank">向量 第{{ hit.vectorRank }}</el-tag>
                <span v-if="Number.isFinite(hit.score)" class="kb-doc-admin__score">RRF {{ hit.score.toFixed(4) }}</span>
              </template>
              <div class="kb-doc-admin__hit-body">
                <el-image v-if="hit.imageUrl" class="kb-doc-admin__hit-thumb" :src="adminPreview(hit.imageUrl)" loading="lazy" fit="contain"
                          :preview-src-list="[adminOriginal(hit.imageUrl)]" preview-teleported hide-on-click-modal />
                <pre class="kb-doc-admin__content">{{ hit.content }}</pre>
                <el-button v-if="catalog && hit.documentId" v-hasPermi="['kb:doc:list']"
                           link type="primary" :loading="probe.sourceId === hit.chunkId"
                           @click="openProbeSource(hit, $event.currentTarget)">
                  打开来源文档
                </el-button>
                <p v-if="probe.sourceError?.chunkId === hit.chunkId" role="status">{{ probe.sourceError.message }}</p>
              </div>
            </el-collapse-item>
          </el-collapse>
        </div>
      </el-card>

      <ChunkWorkbench v-if="catalog" v-model:visible="workbench.visible" :mode="workbench.mode" :kind="workbench.kind"
                      :document="workbench.document" :catalog="catalog"
                      :embedding-configured="!!stats.embeddingConfigured" :vision-configured="!!stats.visionConfigured"
                      @changed="onChunksChanged" @done="refreshAll(true)" @closed="restoreWorkbenchFocus" />

      <el-dialog v-model="rename.visible" title="修改标题" width="min(32rem, calc(100% - 2rem))" append-to-body
                 :show-close="!rename.saving" :close-on-press-escape="!rename.saving" :close-on-click-modal="false"
                 @open-auto-focus="focusRenameInput" @opened="focusRenameInput" @closed="restoreRenameFocus">
        <p class="kb-doc-admin__tip">标题会写进分片前缀与向量。改名后会自动重新分片，已有手工修改时保留当前分片。</p>
        <el-form ref="renameForm" :model="rename" :rules="renameRules" :disabled="rename.saving"
                 label-position="top" @submit.prevent="saveRename">
          <el-form-item label="文档标题" prop="title">
            <el-input ref="renameInput" v-model="rename.title" aria-label="文档标题" />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button :disabled="rename.saving" @click="rename.visible = false">取消</el-button>
          <el-button type="primary" :loading="rename.saving" @click="saveRename">保存</el-button>
        </template>
      </el-dialog>
    </div>
  </PageShell>
</template>

<script setup name="KbDoc">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import { adminOriginal, adminPreview } from '@/utils/adminImage'
import feedback from '@/utils/feedback'
import { ElMessageBox } from 'element-plus'
import { useMediaQuery } from '@vueuse/core'
import AdminTableState from '@/components/AdminTableState'
import PageShell from '@/components/PageShell'
import { focusFirstInvalidField } from '@/utils/adminForm'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { adminDropdownHighlight } from '@/layout/components/adminMenuHighlight'
import {
  deleteKbDocument,
  getChunkStrategies,
  getKbDocument,
  getKbStats,
  listKbDocuments,
  reembedKbDocument,
  rebuildAllKbDocuments,
  renameKbDocument,
  searchKb,
  setKbDocumentEnabled
} from '@/api/kb/document'
import ChunkWorkbench from './ChunkWorkbench.vue'

const { proxy } = getCurrentInstance()
const { parseTime } = proxy
const route = useRoute()
const router = useRouter()
const pagePath = route.path

const STATUS = {
  PARSING: { text: '解析中', type: 'warning' },
  EMBEDDING: { text: '向量化中', type: 'warning' },
  READY: { text: '就绪', type: 'success' },
  FAILED: { text: '失败', type: 'danger' }
}
const POLL_MS = 3000

const compact = useMediaQuery('(max-width: 900px)')
const loading = ref(true)
const listError = ref('')
const refreshError = ref('')
let listRequest = 0
const statsFailed = ref(false)
const catalogFailed = ref(false)
const list = ref([])
const total = ref(0)
const stats = ref({})
const statsReady = ref(false)
const catalog = ref(null)
const queryRef = ref(null)
const documentTable = ref(null)
const queryParams = reactive({ pageNum: 1, pageSize: 50, title: undefined, status: undefined, enabled: undefined })
const pendingRows = reactive(new Set())
const reembeddingAll = ref(false)
const rename = reactive({ visible: false, saving: false, title: '', row: null })
const renameForm = ref(null)
const renameInput = ref(null)
const renameRules = { title: [{ required: true, whitespace: true, message: '标题不能为空' }] }
const probe = reactive({
  query: '', submitted: '', loading: false, done: false, mode: '', hits: [], error: '',
  sourceId: null, sourceError: null
})
let probeRequest = 0
/** 工作台三形态：document=编辑已入库分片；setup+create=上传新文档；setup+rechunk=重新分片 */
const workbench = reactive({ visible: false, mode: 'document', kind: 'create', document: null })
let workbenchOpener
let renameOpener

const canEdit = computed(() => proxy.$auth.hasPermi('kb:doc:edit'))
const canRebuild = computed(() => proxy.$auth.hasPermi('kb:doc:rebuild'))
const canRemove = computed(() => proxy.$auth.hasPermi('kb:doc:remove'))
const canManage = computed(() => canEdit.value || canRebuild.value || canRemove.value)

const statCards = computed(() => [
  { label: '文档总数', value: stats.value.documentCount ?? 0 },
  { label: '就绪', value: stats.value.readyCount ?? 0 },
  { label: '失败', value: stats.value.failedCount ?? 0 },
  { label: '可检索分片', value: stats.value.searchableChunks ?? 0 }
])

const embeddingTag = computed(() => {
  if (!stats.value.embeddingConfigured) return { type: 'info', text: '未启用', hint: '没有启用的向量模型：仅使用关键词检索（到「AI助手→模型配置」新增并启用向量模型）' }
  if (!stats.value.embeddingAvailable) return { type: 'warning', text: '已熔断', hint: '向量模型连续调用失败，已临时降级为关键词检索，约 30 秒后自动重试' }
  return { type: 'success', text: '已启用', hint: '关键词 + 向量混合检索' }
})

const visionTag = computed(() => {
  if (!stats.value.visionConfigured) return { type: 'info', text: '未启用', hint: '没有启用的视觉模型：docx 图片只存储不识别（到「AI助手→模型配置」新增并启用视觉模型）' }
  return { type: 'success', text: '已启用', hint: 'docx 图片自动识别描述，检索命中后可在对话中展示' }
})

const modeTag = computed(() => {
  switch (probe.mode) {
    case 'hybrid': return { type: 'success', text: '混合（关键词 + 向量）' }
    case 'keyword-degraded': return { type: 'warning', text: '关键词（向量路本次不可用，已降级）' }
    case 'keyword': return { type: 'info', text: '仅关键词（向量模型未启用）' }
    default: return null
  }
})

function statusOf(row) {
  return STATUS[row.status] || { text: row.status, type: 'info' }
}

function isBusy(row) {
  return row.status === 'PARSING' || row.status === 'EMBEDDING'
}

function strategyLabel(code) {
  return catalog.value?.strategies.find((s) => s.code === code)?.label || '段落合并（推荐）'
}

function formatSize(bytes) {
  const n = Number(bytes || 0)
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / 1024 / 1024).toFixed(1)} MB`
}

async function getList(silent = false) {
  const request = ++listRequest
  if (!silent) {
    loading.value = true
    listError.value = ''
    refreshError.value = ''
  }
  try {
    const res = await listKbDocuments({ ...queryParams })
    if (request !== listRequest) return
    listError.value = ''
    refreshError.value = ''
    list.value = res.rows || []
    total.value = Number(res.total || 0)
  } catch (error) {
    if (request !== listRequest) return
    const denied = error?.response?.status === 403
    if (silent && list.value.length && !loading.value && !listError.value && !denied) {
      refreshError.value = '文档列表暂时无法刷新。'
    } else {
      listError.value = denied ? '当前账号没有查看文档的权限。' : '文档列表加载失败。'
    }
  } finally {
    if (request === listRequest) loading.value = false
  }
}

async function getStats() {
  try {
    const res = await getKbStats()
    statsFailed.value = false
    if (res.data) {
      stats.value = res.data
      statsReady.value = true
    }
  } catch {
    statsFailed.value = true
  }
}

function refreshAll(silent = false) {
  return Promise.all([getList(silent === true), getStats()])
}

function handleQuery() {
  queryParams.pageNum = 1
  handlePagination()
}

function handlePagination() {
  documentTable.value?.setScrollTop(0)
  return getList()
}

function resetQuery() {
  queryRef.value?.resetFields()
  if (route.query.status !== undefined) {
    router.replace({ query: { ...route.query, status: undefined } })
    if (previousLinkedStatus !== undefined) return
  }
  handleQuery()
}

// 有文档处于处理中时每 3 秒静默刷新，处理完自动停；打开着的分片抽屉对应的文档同步刷新
let timer = null
let polling = false
function schedulePoll() {
  clearTimeout(timer)
  if (polling && list.value.some(isBusy)) {
    timer = setTimeout(async () => {
      if (!loading.value) await refreshAll(true)
      syncWorkbenchDocument()
      schedulePoll()
    }, POLL_MS)
  }
}
watch(list, schedulePoll)

async function getCatalog() {
  catalogFailed.value = false
  try {
    const res = await getChunkStrategies()
    catalog.value = res.data
  } catch {
    catalogFailed.value = true
  }
}

let previousLinkedStatus

function applyLinkedStatus() {
  const { status } = route.query
  const next = typeof status === 'string' && Object.hasOwn(STATUS, status) ? status : undefined
  if (route.path !== pagePath || (next === undefined && previousLinkedStatus === undefined)) return false
  previousLinkedStatus = next
  queryParams.status = next
  return true
}

watch([() => route.path, () => route.query.status], () => {
  if (applyLinkedStatus()) handleQuery()
})

onMounted(() => {
  applyLinkedStatus()
  polling = true
  refreshAll()
  getCatalog()
})
onBeforeUnmount(() => {
  probeRequest += 1
  listRequest += 1
  stopPolling()
})

onActivated(() => {
  polling = true
  schedulePoll()
})
onDeactivated(stopPolling)

function stopPolling() {
  polling = false
  clearTimeout(timer)
}

// ---- 上传 / 重新分片：直接进全屏工作台（左设置右结果，实时试切） ----
function openSetup(kind, row, opener) {
  workbenchOpener = opener
  Object.assign(workbench, { visible: true, mode: 'setup', kind, document: row || null })
}

// ---- 全屏分片工作台 ----
function openChunks(row, opener) {
  workbenchOpener = opener
  Object.assign(workbench, { visible: true, mode: 'document', kind: 'create', document: row })
}

function restoreWorkbenchFocus() {
  if (workbenchOpener?.isConnected) workbenchOpener.focus({ preventScroll: true })
  workbenchOpener = undefined
}

/** 工作台里改了分片：刷新文档行，并让工作台拿到最新的文档信息（分片数/字数/修改数/图片数） */
async function onChunksChanged() {
  await refreshAll(true)
  syncWorkbenchDocument()
}

function syncWorkbenchDocument() {
  if (!workbench.visible || !workbench.document) return
  const fresh = list.value.find((d) => d.id === workbench.document.id)
  if (fresh) workbench.document = fresh
}

// ---- 行操作 ----
function onDocumentAction(command, row) {
  const opener = document.getElementById('kb-doc-actions-' + row.id)
  if (command === 'rechunk') openSetup('rechunk', row, opener)
  else if (command === 'reembed') handleReembed(row)
  else if (command === 'toggle') toggleEnabled(row, row.enabled !== 1)
  else if (command === 'rename') handleRename(row, opener)
  else if (command === 'delete') handleDelete(row)
}
async function runRowAction(row, action) {
  if (pendingRows.has(row.id)) return
  pendingRows.add(row.id)
  try {
    await action()
  } catch {
    // 取消确认或请求失败时保留现有文档。
  } finally {
    pendingRows.delete(row.id)
  }
}

function toggleEnabled(row, value) {
  return runRowAction(row, async () => {
    try {
      await setKbDocumentEnabled(row.id, value ? 1 : 0)
      feedback.success(value ? '已启用，AI 助手可检索该文档' : '已停用，AI 助手不再检索该文档')
    } finally {
      await refreshAll(true)
    }
  })
}

function handleRename(row, opener) {
  renameOpener = opener
  Object.assign(rename, { visible: true, row, title: row.title })
  renameForm.value?.clearValidate()
}

async function focusRenameInput() {
  await nextTick()
  await nextTick()
  const input = renameInput.value
  const dialog = input?.$el.closest('.el-dialog')
  const active = document.activeElement
  if (rename.visible && dialog && (!dialog.contains(active) || active === dialog)) input.focus()
}

function restoreRenameFocus() {
  if (renameOpener?.isConnected) renameOpener.focus({ preventScroll: true })
  renameOpener = undefined
}

let validatingRename = false
async function saveRename() {
  if (validatingRename || rename.saving || !renameForm.value) return
  validatingRename = true
  try {
    await renameForm.value.validate()
  } catch (fields) {
    await focusFirstInvalidField(renameForm.value, fields)
    return
  } finally {
    validatingRename = false
  }
  if (!rename.visible) return
  const title = rename.title.trim()
  if (title === rename.row.title) {
    rename.visible = false
    return
  }
  rename.saving = true
  try {
    const res = await renameKbDocument(rename.row.id, title)
    if (res.data) feedback.warning(res.data)
    else feedback.success('已修改')
    rename.visible = false
    await refreshAll(true)
  } catch {
    // 请求层会提示原因，保留标题供重试。
  } finally {
    rename.saving = false
  }
}

function handleReembed(row) {
  return runRowAction(row, async () => {
    await ElMessageBox.confirm(`将保留「${row.title}」的全部分片文本（含手工修改），仅按当前向量模型重新生成向量。继续？`,
      '重新向量化', { type: 'info' })
    await reembedKbDocument(row.id)
    feedback.success('已提交重新向量化')
    await refreshAll(true)
  })
}

async function handleReembedAll() {
  if (reembeddingAll.value) return
  reembeddingAll.value = true
  try {
    await ElMessageBox.confirm('将对所有就绪文档保留分片文本（含手工修改）、仅按当前向量模型重算向量；失败的文档会重新分片重试。期间这些文档暂不可检索。确定继续？',
      '全量重新向量化', { type: 'warning' })
    const res = await rebuildAllKbDocuments()
    feedback.success(`已提交 ${res.data ?? 0} 个文档`)
    await refreshAll(true)
  } catch {
    // 取消确认或请求失败时保留现有文档。
  } finally {
    reembeddingAll.value = false
  }
}

function handleDelete(row) {
  return runRowAction(row, async () => {
    await ElMessageBox.confirm(`确认删除「${row.title}」？其分片与向量将一并删除（上传的源文件保留）。`, '删除文档',
      { type: 'warning', autofocus: false })
    await deleteKbDocument(row.id)
    feedback.success('已删除')
    if (workbench.document?.id === row.id) workbench.visible = false
    await refreshAll(true)
  })
}

// ---- 检索测试 ----
function resetProbe() {
  probeRequest += 1
  Object.assign(probe, {
    submitted: '', loading: false, done: false, mode: '', hits: [], error: '',
    sourceId: null, sourceError: null
  })
}

async function runProbe() {
  const text = probe.query.trim()
  if (!text) return
  resetProbe()
  const request = probeRequest
  probe.submitted = text
  probe.loading = true
  try {
    const res = await searchKb(text)
    if (probeRequest !== request) return
    if (!Array.isArray(res.data?.hits)) throw new Error('缺少检索结果')
    probe.mode = res.data.mode
    probe.hits = res.data.hits
    probe.done = true
  } catch (error) {
    if (probeRequest !== request) return
    probe.error = (error?.code === 403 || error?.response?.status === 403)
      ? '当前账号没有检索权限。'
      : navigator.onLine ? '检索暂时失败，请重试。' : '当前离线。联网后可重新检索。'
  } finally {
    if (probeRequest === request) probe.loading = false
  }
}

async function openProbeSource(hit, opener) {
  if (probe.sourceId != null) return
  const request = probeRequest
  probe.sourceId = hit.chunkId
  probe.sourceError = null
  try {
    const { data } = await getKbDocument(hit.documentId)
    if (probeRequest !== request) return
    if (!data?.id || String(data.id) !== String(hit.documentId)) throw new Error('缺少来源文档')
    openChunks(data, opener)
  } catch (error) {
    if (probeRequest === request) {
      const denied = error?.code === 403 || error?.response?.status === 403
      probe.sourceError = {
        chunkId: hit.chunkId,
        message: denied ? '当前账号没有查看来源文档的权限。' : '暂时无法打开来源文档，请刷新检索结果后重试。'
      }
    }
  } finally {
    if (probeRequest === request) probe.sourceId = null
  }
}

const previewYunduRow = useYunduRows({
  rows: () => list.value,
  fields: { 标题: 'title', 文件: 'fileName', 分片数量: 'chunkCount', 更新时间: 'createTime' },
  person: row => ({ name: row.createBy, account: row.createBy, src: row.avatar }),
})
</script>

<style lang="scss" scoped>
.kb-doc-admin {
  min-width: 0;

  &__section-header {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    flex-wrap: wrap;
    gap: 8px 16px;
  }

  &__stats {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    margin: 0 0 16px;
    border: 1px solid var(--el-border-color-lighter);
    border-radius: 8px;
    background: var(--el-bg-color);
  }

  &__stat {
    padding: 9px 14px;

    + .kb-doc-admin__stat {
      border-left: 1px solid var(--el-border-color-lighter);
    }

    dt {
      font-size: 12px;
      color: var(--el-text-color-secondary);
    }

    dd {
      margin: 3px 0 0;
      color: var(--el-text-color-primary);
      font-size: 21px;
      font-weight: 650;
      font-variant-numeric: tabular-nums;
    }
  }

  &__documents {
    padding: 14px;
    border: 1px solid var(--el-border-color-lighter);
    border-radius: 8px;
    background: var(--el-bg-color);
  }

  &__section-header {
    margin-bottom: 10px;

    h2 {
      margin: 0;
      color: var(--el-text-color-primary);
      font-size: 16px;
    }
  }

  &__capabilities {
    display: flex;
    flex-wrap: wrap;
    gap: 4px 12px;
    margin-top: 4px;
    color: var(--el-text-color-secondary);
    font-size: 12px;
  }

  &__filters {
    display: grid;
    grid-template-columns: minmax(140px, 1fr) minmax(130px, 150px) minmax(105px, 120px) auto;
    align-items: end;
    gap: 6px 12px;
    margin-top: 12px;

    :deep(.el-form-item) {
      margin: 0;
    }

    :deep(.el-form-item__label) {
      margin-bottom: 4px;
      font-size: 12px;
    }
  }

  &__filter-actions {
    display: flex;
    gap: 6px;

    :deep(.el-button + .el-button) {
      margin-left: 0;
    }
  }

  &__alert {
    margin-bottom: 12px;
  }

  &__tip {
    margin: 9px 0;
    font-size: 12px;
    line-height: 1.55;
    color: var(--el-text-color-secondary);
  }

  &__title {
    font-weight: 600;
    overflow-wrap: anywhere;
  }

  &__file {
    font-size: 12px;
    color: var(--el-text-color-secondary);
    overflow-wrap: anywhere;
  }

  &__mobile-state {
    display: flex;
    flex-wrap: wrap;
    gap: 4px 9px;
    align-items: center;
    margin-top: 4px;
    color: var(--el-text-color-secondary);
    font-size: 12px;
  }

  &__row-actions {
    display: flex;
    justify-content: center;
    align-items: center;
    gap: 10px;

    :deep(.el-button) { min-height: 36px; }
  }

  &__pagination {
    display: flex;
    justify-content: flex-end;
    margin-top: 12px;
    padding: 0;
  }

  &__error {
    margin-top: 4px;
    overflow: hidden;
    font-size: 12px;
    color: var(--el-color-danger);
    text-overflow: ellipsis;
    white-space: nowrap;
    max-width: 170px;

    &.is-warn {
      color: var(--el-color-warning);
    }
  }

  &__probe {
    margin-top: 16px;
  }

  &__probe-result {
    margin-top: 12px;
  }

  &__probe-mode {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
    margin-bottom: 8px;
    font-size: 13px;
  }

  &__hit-title {
    margin-right: 8px;
    font-weight: 500;
  }

  &__rank {
    margin-right: 6px;
  }

  &__score {
    margin-left: auto;
    margin-right: 12px;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  &__hit-body {
    display: flex;
    flex-wrap: wrap;
    gap: 12px;
    align-items: flex-start;
  }

  &__hit-thumb {
    flex-shrink: 0;
    width: 160px;
    height: 100px;
    border-radius: 6px;
    cursor: zoom-in;
  }

  &__content {
    flex: 1 1 160px;
    min-width: 0;
    margin: 0;
    font-family: inherit;
    font-size: 13px;
    line-height: 1.7;
    white-space: pre-wrap;
    overflow-wrap: anywhere;
  }
}

.kb-doc-admin__destructive {
  color: var(--el-color-danger);
}

@media (max-width: 991px) {
  .kb-doc-admin {
    padding: 12px;

    &__stat { padding-inline: 8px; }
    &__stat dd { font-size: 18px; }
    &__documents { padding: 10px; }

    &__filters {
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 8px;
    }

    &__filter-title,
    &__filter-actions { grid-column: 1 / -1; }
    &__filter-actions :deep(.el-button) { min-height: 40px; }
    &__filters :deep(.el-input__wrapper),
    &__filters :deep(.el-select__wrapper) { min-height: 40px; }
    &__row-actions { gap: 7px; }
    &__row-actions :deep(.el-button) { min-height: 44px; }
    &__probe :deep(.el-card__body) { padding: 12px; }
    &__rank,
    &__score { display: none; }

    &__hit-title { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  }
}
</style>
