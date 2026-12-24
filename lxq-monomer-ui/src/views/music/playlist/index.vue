<template>
  <div class="app-container music-playlist-admin">
    <MusicStatusCard ref="statusRef" />

    <el-form ref="queryRef" :model="queryParams" :inline="true" @submit.prevent>
      <el-form-item label="所属平台" prop="provider">
        <el-select v-model="queryParams.provider" placeholder="全部平台" clearable style="width: 140px" @change="handleQuery">
          <el-option v-for="p in providerOptions" :key="p.code" :label="p.name" :value="p.code" />
        </el-select>
      </el-form-item>
      <el-form-item label="关键词" prop="keyword">
        <el-input v-model="queryParams.keyword" placeholder="歌单名 / 备注 / 歌单ID" clearable style="width: 240px"
                  @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="状态" prop="enabled">
        <el-select v-model="queryParams.enabled" placeholder="全部" clearable style="width: 110px" @change="handleQuery">
          <el-option label="启用" :value="1" />
          <el-option label="停用" :value="0" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button v-hasPermi="['music:playlist:add']" type="primary" plain icon="Plus" @click="handleAdd">新增</el-button>
      </el-col>
      <el-col :span="1.5" class="music-playlist-admin__summary">
        启用的歌单按排序出现在门户播放器的播放列表中，也是未登录访客唯一可播放的范围
      </el-col>
    </el-row>

    <AdminTableState :loading="loading" :error="loadError" :rows="list" :selected="selectedIds.length" @retry="getList">
      <template #batch>
        <el-button v-hasPermi="['music:playlist:remove']" type="danger" plain size="small" @click="handleDelete()">批量删除</el-button>
      </template>
    <el-table ref="tableRef" :data="list" row-key="id" max-height="max(300px, calc(100dvh - 250px))"
              :row-class-name="({ row }) => selectedIds.includes(row.id) ? 'admin-table-row--selected' : ''"
              @selection-change="(rows) => (selectedIds = rows.map((r) => r.id))">
      <el-table-column type="selection" width="50" align="center" />
      <el-table-column label="封面" width="80" align="center">
        <template #default="{ row }">
          <el-image v-if="row.coverUrl" :src="musicPreview(row.coverUrl)" fit="cover" class="music-playlist-admin__cover"
                    referrerpolicy="no-referrer" :preview-src-list="[adminOriginal(row.coverUrl)]" preview-teleported />
        </template>
      </el-table-column>
      <el-table-column label="所属平台" width="100" align="center">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ providerName(row.provider) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="歌单" min-width="220">
        <template #default="{ row }">
          <div class="music-playlist-admin__name">{{ row.name || '（未同步）' }}</div>
          <el-link v-if="row.provider === 'netease'" :href="`https://music.163.com/#/playlist?id=${row.playlistId}`"
                   target="_blank" type="info" :underline="false">
            ID {{ row.playlistId }}
          </el-link>
          <span v-else class="music-playlist-admin__id">编号 {{ row.playlistId }}</span>
        </template>
      </el-table-column>
      <el-table-column label="曲目数" prop="trackCount" width="90" align="center" />
      <el-table-column label="排序" prop="sort" width="80" align="center" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.enabled === 1 ? 'success' : 'info'">{{ row.enabled === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="备注" prop="remark" min-width="160" show-overflow-tooltip />
      <el-table-column label="同步时间" width="170" align="center">
        <template #default="{ row }">{{ parseTime(row.syncTime) || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="220" align="center" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" icon="View" @click="openPreview(row)">曲目</el-button>
          <el-button v-hasPermi="['music:playlist:edit']" link type="primary" icon="Refresh" :loading="syncingId === row.id"
                     @click="handleSync(row)">同步</el-button>
          <el-button v-hasPermi="['music:playlist:edit']" link type="primary" icon="Edit" @click="handleEdit(row)">修改</el-button>
          <el-button v-hasPermi="['music:playlist:remove']" link type="danger" icon="Delete" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    </AdminTableState>

    <pagination v-show="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize"
                :total="total" :auto-scroll="false" @pagination="getList" />

    <el-dialog v-model="dialogVisible" :title="form.id ? '修改站点歌单' : '新增站点歌单'" width="min(560px, 94%)" append-to-body
               :close-on-click-modal="!submitting" :close-on-press-escape="!submitting" :show-close="!submitting">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
        <el-form-item label="所属平台" prop="provider">
          <el-select v-model="form.provider" placeholder="请选择平台" style="width: 100%">
            <el-option v-for="p in providerOptions" :key="p.code" :label="p.name" :value="p.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="歌单" prop="playlistId">
          <el-input v-model="form.playlistId" placeholder="歌单 ID 或分享链接（如 https://music.163.com/playlist?id=3778678）" />
        </el-form-item>
        <el-form-item label="展示排序" prop="sort">
          <el-input-number v-model="form.sort" :min="0" :max="9999" controls-position="right" />
          <span class="music-playlist-admin__tip">数值越小越靠前，第一个歌单作为播放器初始队列</span>
        </el-form-item>
        <el-form-item label="是否启用" prop="enabled">
          <el-switch v-model="form.enabled" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.remark" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="submitting" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">确定</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="preview.visible" :title="preview.title" :direction="isMobile ? 'btt' : 'rtl'"
               :size="isMobile ? '84dvh' : 'min(560px, 96%)'" append-to-body>
      <div v-loading="preview.loading">
        <MusicPreviewTable :tracks="preview.tracks" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="MusicSitePlaylist">
import { musicPreview, adminOriginal } from '@/utils/adminImage'
import feedback from '@/utils/feedback'
import { ElMessageBox } from 'element-plus'
import AdminTableState from '@/components/AdminTableState'
import { useAdminCreate } from '@/layout/components/adminCreate'
import { focusFirstInvalidField } from '@/utils/adminForm'
import { useDevice } from '@/composables/useDevice'
import MusicStatusCard from '../MusicStatusCard.vue'
import MusicPreviewTable from '../MusicPreviewTable.vue'
import {
  addSitePlaylist,
  deleteSitePlaylists,
  listSitePlaylists,
  previewLibraryPlaylist,
  syncSitePlaylist,
  updateSitePlaylist
} from '@/api/music/admin'
import { fetchMusicProviders, formatMusicId } from '@/screen/entities/music/api'

const { proxy } = getCurrentInstance()
const { parseTime } = proxy

const loading = ref(false)
const loadError = ref(false)
const tableRef = ref(null)
const { isMobile } = useDevice()
const submitting = ref(false)
const syncingId = ref(null)
const list = ref([])
const total = ref(0)
const selectedIds = ref([])
const dialogVisible = ref(false)
const queryRef = ref(null)
const formRef = ref(null)
const statusRef = ref(null)
const providerOptions = ref([])
const form = ref(defaultForm())
const preview = reactive({ visible: false, loading: false, title: '', tracks: [] })
const queryParams = reactive({ pageNum: 1, pageSize: 50, keyword: undefined, enabled: undefined, provider: undefined })
let listRequest = 0

const rules = {
  provider: [{ required: true, message: '请选择所属平台', trigger: 'change' }],
  playlistId: [{ required: true, message: '请填写歌单 ID 或链接', trigger: 'blur' }]
}

useAdminCreate('playlist', handleAdd)

onMounted(() => {
  getList()
  fetchMusicProviders().then((data) => {
    providerOptions.value = (data || []).filter((p) => p.capabilities?.includes('PLAYLIST'))
  }).catch(() => {})
})

function providerName(code) {
  return providerOptions.value.find((p) => p.code === code)?.name || code
}

function defaultForm() {
  return { id: undefined, provider: providerOptions.value[0]?.code || 'netease', playlistId: '', sort: 10, enabled: 1, remark: '' }
}

async function getList() {
  const request = ++listRequest
  loading.value = true
  loadError.value = false
  try {
    const response = await listSitePlaylists(queryParams)
    if (request !== listRequest) return
    list.value = response.data?.records || []
    total.value = Number(response.data?.total || 0)
    await nextTick()
    if (request === listRequest) tableRef.value?.setScrollTop(0)
  } catch {
    if (request === listRequest) loadError.value = true
  } finally {
    if (request === listRequest) loading.value = false
  }
}

function handleQuery() {
  queryParams.pageNum = 1
  getList()
}

function resetQuery() {
  queryRef.value?.resetFields()
  handleQuery()
}

function handleAdd() {
  form.value = defaultForm()
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

function handleEdit(row) {
  form.value = {
    id: row.id, provider: row.provider, playlistId: row.playlistId, sort: row.sort ?? 0,
    enabled: row.enabled ?? 1, remark: row.remark || ''
  }
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

async function submitForm() {
  if (submitting.value || !formRef.value) return
  submitting.value = true
  try {
    const valid = await formRef.value.validate().catch(async fields => {
      await focusFirstInvalidField(formRef.value, fields)
      return false
    })
    if (!valid) return
    const payload = {
      provider: form.value.provider, playlistId: form.value.playlistId.trim(), sort: form.value.sort,
      enabled: form.value.enabled, remark: form.value.remark
    }
    if (form.value.id) await updateSitePlaylist(form.value.id, payload)
    else await addSitePlaylist(payload)
    feedback.success('保存成功')
    dialogVisible.value = false
    await getList()
    statusRef.value?.reload()
  } catch {
    // Request feedback is handled by the shared interceptor.
  } finally {
    submitting.value = false
  }
}

async function handleSync(row) {
  syncingId.value = row.id
  try {
    await syncSitePlaylist(row.id)
    feedback.success('已同步')
    await getList()
  } finally {
    syncingId.value = null
  }
}

function handleDelete(row) {
  const ids = row ? [row.id] : selectedIds.value
  if (!ids.length) return
  ElMessageBox.confirm(`确认删除选中的 ${ids.length} 个站点歌单吗？`, '删除确认', {
    type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消'
  }).then(async () => {
    await deleteSitePlaylists(ids.join(','))
    feedback.success('删除成功')
    if (list.value.length === ids.length && queryParams.pageNum > 1) queryParams.pageNum -= 1
    await getList()
    statusRef.value?.reload()
  }).catch(() => {})
}

async function openPreview(row) {
  Object.assign(preview, { visible: true, loading: true, title: row.name || `歌单 ${row.playlistId}`, tracks: [] })
  try {
    const response = await previewLibraryPlaylist(formatMusicId(row.provider, row.playlistId))
    preview.tracks = response.data?.tracks || []
    preview.title = `${response.data?.name || preview.title}（${response.data?.trackCount ?? preview.tracks.length} 首）`
  } finally {
    preview.loading = false
  }
}
</script>

<style scoped>
.music-playlist-admin__summary { display:flex;align-items:center;width:auto;color:var(--el-text-color-secondary);font-size:13px;line-height:32px; }
.music-playlist-admin__tip { margin-left:12px;color:var(--el-text-color-secondary);font-size:12px; }
.music-playlist-admin__cover { width:48px;height:48px;border-radius:6px; }
.music-playlist-admin__name { font-weight:600; }
.music-playlist-admin__id { color:var(--el-text-color-secondary);font-size:12px; }
</style>
