<template>
  <div class="group-memories-workbench">
    <!-- 左栏：搜索、筛选与活跃群聊记忆列表 -->
    <section class="porcelain-card master-pane">
      <div class="pane-head">
        <div>
          <h2>全站群聊长期记忆库</h2>
          <p>每个群聊独立沉淀群定位、群规禁忌与关键信息，仅在该群回复时生效，严格防串群。</p>
        </div>
        <div class="summary-nums">
          <span>活跃群 <strong>{{ stats.totalGroups || 0 }}</strong></span>
          <span>已建档 <strong>{{ stats.memorizedGroups || 0 }}</strong></span>
          <span>锁定 <strong class="is-warn">{{ stats.lockedGroupMemories || 0 }}</strong></span>
        </div>
      </div>

      <div class="filter-row">
        <el-input
          v-model="query.keyword"
          placeholder="搜索群名称、群规、关键信息或标签"
          clearable
          style="flex: 1 1 200px"
          @keyup.enter="search"
          @clear="search"
        />
        <div class="filter-pills">
          <button type="button" :class="{ 'is-active': !query.onlyMemorized }" @click="setFilter(false)">全部群聊</button>
          <button type="button" :class="{ 'is-active': query.onlyMemorized }" @click="setFilter(true)">仅看已有记忆</button>
        </div>
        <el-button type="primary" size="small" @click="search">查询</el-button>
        <el-button size="small" @click="reset">重置</el-button>
      </div>

      <div v-loading="loading" class="group-list">
        <button
          v-for="row in list"
          :key="row.groupId"
          type="button"
          class="group-row"
          :class="{ 'is-selected': selectedGroup?.groupId === row.groupId }"
          @click="selectGroup(row)"
        >
          <div class="group-row__top">
            <div class="group-id">
              <span class="group-av">
                <img
                  v-if="avatarSrc(row)"
                  :src="avatarSrc(row)"
                  :alt="row.groupName || '群头像'"
                  @error="markAvatarBroken(row.groupId)"
                />
                <span v-else>{{ (row.groupName || '群').slice(0, 1) }}</span>
              </span>
              <div class="group-copy">
                <div class="group-name">
                  <strong>{{ row.groupName || `群聊 #${row.groupId}` }}</strong>
                  <code>#{{ row.groupId }} · {{ row.memberCount || 0 }} 人</code>
                </div>
                <span class="group-brief">
                  {{ row.groupRules || row.groupSummary || row.keyFacts || '暂无群记忆，等待群内对话自动学习或成员叮嘱记住' }}
                </span>
              </div>
            </div>
            <div class="group-right">
              <span class="state-pill" :class="statusClass(row)">{{ statusLabel(row) }}</span>
              <small>{{ row.messageCount || 0 }} 条群聊 · {{ row.lastInteractedAt || '无记录' }}</small>
            </div>
          </div>

          <div v-if="splitTags(row.memoryTags).length" class="group-tags">
            <span v-for="t in splitTags(row.memoryTags)" :key="t">{{ t }}</span>
          </div>
        </button>

        <el-empty v-if="!loading && !list.length" description="没有匹配的群聊记忆档案" :image-size="64" />
      </div>

      <div class="pager-wrap">
        <el-pagination
          v-model:current-page="query.pageNum"
          v-model:page-size="query.pageSize"
          :total="total"
          :page-sizes="[10, 15, 30, 50]"
          layout="total, sizes, prev, pager, next"
          @current-change="load"
          @size-change="load"
        />
      </div>
    </section>

    <!-- 右栏：群聊长期记忆检查与编辑面板 -->
    <aside class="inspector-pane">
      <div v-if="selectedGroup" v-loading="loadingDetail" class="inspector-shell">
        <div class="inspector-head">
          <div class="inspector-group">
            <span class="group-av is-lg">
              <img
                v-if="avatarSrc(selectedGroup)"
                :src="avatarSrc(selectedGroup)"
                :alt="selectedGroup.groupName || '群头像'"
                @error="markAvatarBroken(selectedGroup.groupId)"
              />
              <span v-else>{{ (selectedGroup.groupName || '群').slice(0, 1) }}</span>
            </span>
            <div>
              <strong>{{ selectedGroup.groupName || `群聊 #${selectedGroup.groupId}` }}</strong>
              <small>#{{ selectedGroup.groupId }} · {{ selectedGroup.memberCount || 0 }} 人 · {{ selectedGroup.messageCount || 0 }} 条群聊样本</small>
            </div>
          </div>
          <div class="lock-toggle">
            <span :class="{ 'is-locked': !autoLearnEnabled }">
              {{ autoLearnEnabled ? '自动学习' : '人工已锁定' }}
            </span>
            <el-switch
              v-model="autoLearnEnabled"
              :disabled="!canEditProfile"
              aria-label="允许该群聊记忆自动学习更新"
            />
          </div>
        </div>

        <div v-if="!memoryAutoLearn" class="global-pause-banner">
          当前全站「自动学习总开关」处于手工维护状态，群记忆暂不会随对话自动提炼；可前往「身份与性格设定」开启。
        </div>

        <div v-if="selectedGroup.announcement" class="announcement-note">
          <small>当前群公告参考</small>
          <p>{{ selectedGroup.announcement }}</p>
        </div>

        <el-form label-position="top" class="inspector-form" :disabled="!canEditProfile">
          <el-form-item label="群定位与氛围">
            <el-input
              v-model="editForm.groupSummary"
              type="textarea"
              :rows="2"
              maxlength="1000"
              show-word-limit
              placeholder="例如：后端研发与线上发布沟通群，偏技术实务、节奏紧凑"
            />
          </el-form-item>

          <el-form-item label="群规与注意事项 / 禁忌">
            <el-input
              v-model="editForm.groupRules"
              type="textarea"
              :rows="4"
              maxlength="2000"
              show-word-limit
              placeholder="例如：1. 群里不发广告和无关链接；2. 晚上 11 点后避免无故 @全员；3. 涉及生产发版须先同步主分支状态"
            />
          </el-form-item>

          <el-form-item label="群内关键信息与长期约定">
            <el-input
              v-model="editForm.keyFacts"
              type="textarea"
              :rows="4"
              maxlength="2000"
              show-word-limit
              placeholder="例如：每周五 17:00 固定发版；线上入口为 veqnix.cn；测试环境数据库每晚重置"
            />
          </el-form-item>

          <el-form-item label="群标签（英文逗号分隔）">
            <el-input v-model="editForm.memoryTags" maxlength="500" placeholder="研发群,发版同步,禁发广告,技术讨论" />
          </el-form-item>
        </el-form>

        <div class="sample-panel">
          <div class="sample-panel__head">近期采集到的群聊片段（{{ detailSamples.length }} 条）</div>
          <ul v-if="detailSamples.length" class="sample-items">
            <li v-for="(s, idx) in detailSamples" :key="idx">{{ s }}</li>
          </ul>
          <div v-else class="sample-empty">尚未采集到该群聊的有效发言片段；群成员也可以直接在群里 @机器人 叮嘱记住某条群规或关键信息。</div>
        </div>

        <div v-if="canEditProfile" class="inspector-actions">
          <el-button
            v-if="selectedGroup.memorized"
            size="small"
            plain
            type="danger"
            @click="handleReset"
          >
            清空群记忆
          </el-button>
          <div class="inspector-actions__right">
            <el-button
              v-if="(selectedGroup.messageCount || 0) > 0"
              size="small"
              :loading="reanalyzing"
              @click="handleReanalyze"
            >
              AI 重新提炼
            </el-button>
            <el-button type="primary" size="small" :loading="saving" @click="handleSave">
              保存群聊记忆
            </el-button>
          </div>
        </div>
      </div>

      <div v-else class="inspector-empty">
        <el-empty description="在左侧点击任一群聊查看并编辑其长期记忆" :image-size="70" />
      </div>
    </aside>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getGlobalBotGroupMemory,
  listGlobalBotGroupMemories,
  reanalyzeGlobalBotGroupMemory,
  resetGlobalBotGroupMemory,
  saveGlobalBotGroupMemory
} from '@/api/ai/bot'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'

const props = defineProps({
  stats: { type: Object, required: true },
  canEditProfile: { type: Boolean, default: true },
  memoryAutoLearn: { type: Boolean, default: true }
})

const emit = defineEmits(['stats-changed'])

const loading = ref(false)
const loadingDetail = ref(false)
const saving = ref(false)
const reanalyzing = ref(false)
const list = ref([])
const total = ref(0)
const selectedGroup = ref(null)
const brokenAvatars = reactive({})
const baselineSnapshot = ref('')

const query = reactive({
  keyword: '',
  onlyMemorized: false,
  pageNum: 1,
  pageSize: 15
})

const editForm = reactive({
  groupSummary: '',
  groupRules: '',
  keyFacts: '',
  memoryTags: '',
  manualLocked: false
})

const autoLearnEnabled = computed({
  get: () => !editForm.manualLocked,
  set: (val) => {
    editForm.manualLocked = !val
  }
})

const detailSamples = computed(() => selectedGroup.value?.sampleList || [])

function currentSnapshot() {
  return JSON.stringify({
    groupSummary: editForm.groupSummary,
    groupRules: editForm.groupRules,
    keyFacts: editForm.keyFacts,
    memoryTags: editForm.memoryTags,
    manualLocked: editForm.manualLocked
  })
}

const isDirty = computed(() => Boolean(selectedGroup.value) && baselineSnapshot.value !== '' && currentSnapshot() !== baselineSnapshot.value)

function avatarSrc(row) {
  if (!row || brokenAvatars[row.groupId]) return ''
  return resolveAvatarUrl(row.groupAvatar || '')
}

function markAvatarBroken(groupId) {
  if (groupId != null) brokenAvatars[groupId] = true
}

function splitTags(str) {
  return String(str || '').split(/[,，]/).map((s) => s.trim()).filter(Boolean)
}

function statusLabel(row) {
  if (row.manualLocked) return '人工锁定'
  if (row.memorized) return '自动学习'
  return '待学习'
}

function statusClass(row) {
  if (row.manualLocked) return 'is-warn'
  if (row.memorized) return 'is-ok'
  return 'is-muted'
}

function applyRowToForm(row) {
  editForm.groupSummary = row?.groupSummary || ''
  editForm.groupRules = row?.groupRules || ''
  editForm.keyFacts = row?.keyFacts || ''
  editForm.memoryTags = row?.memoryTags || ''
  editForm.manualLocked = Boolean(row?.manualLocked)
  baselineSnapshot.value = currentSnapshot()
}

async function selectGroup(row, skipDirtyGuard = false) {
  if (!skipDirtyGuard && isDirty.value && selectedGroup.value?.groupId !== row?.groupId) {
    try {
      await ElMessageBox.confirm('当前群聊记忆有未保存的修改，切换群聊将丢弃这些修改，是否继续？', '未保存修改', { type: 'warning' })
    } catch {
      return
    }
  }
  selectedGroup.value = row
  applyRowToForm(row)
  loadingDetail.value = true
  try {
    const res = await getGlobalBotGroupMemory(row.groupId)
    if (res?.data && selectedGroup.value?.groupId === row.groupId) {
      selectedGroup.value = res.data
      applyRowToForm(res.data)
    }
  } catch {
    // 保留列表行已有数据
  } finally {
    loadingDetail.value = false
  }
}

async function load() {
  loading.value = true
  try {
    const res = await listGlobalBotGroupMemories({
      keyword: query.keyword || undefined,
      onlyMemorized: query.onlyMemorized,
      pageNum: query.pageNum,
      pageSize: query.pageSize
    })
    const page = res?.data || {}
    list.value = page.records || []
    total.value = Number(page.total || 0)
    if (list.value.length) {
      const keep = selectedGroup.value
        ? list.value.find((g) => g.groupId === selectedGroup.value.groupId)
        : null
      selectGroup(keep || list.value[0], true)
    } else {
      selectedGroup.value = null
      baselineSnapshot.value = ''
    }
  } finally {
    loading.value = false
  }
}

function setFilter(onlyMemorized) {
  query.onlyMemorized = onlyMemorized
  query.pageNum = 1
  load()
}

function search() {
  query.pageNum = 1
  load()
}

function reset() {
  query.keyword = ''
  query.onlyMemorized = false
  query.pageNum = 1
  load()
}

async function handleSave() {
  if (!selectedGroup.value || !props.canEditProfile) return
  saving.value = true
  try {
    const res = await saveGlobalBotGroupMemory(selectedGroup.value.groupId, { ...editForm })
    if (res?.data) {
      selectedGroup.value = res.data
      applyRowToForm(res.data)
    }
    ElMessage.success('群聊长期记忆档案已保存')
    await load()
    emit('stats-changed')
  } finally {
    saving.value = false
  }
}

async function handleReanalyze() {
  if (!selectedGroup.value || !props.canEditProfile) return
  reanalyzing.value = true
  try {
    const res = await reanalyzeGlobalBotGroupMemory(selectedGroup.value.groupId)
    if (res?.data) {
      selectedGroup.value = res.data
      applyRowToForm(res.data)
    }
    ElMessage.success(`已完成「${selectedGroup.value.groupName || '该群聊'}」的 AI 群记忆重析`)
    await load()
    emit('stats-changed')
  } finally {
    reanalyzing.value = false
  }
}

async function handleReset() {
  if (!selectedGroup.value || !props.canEditProfile) return
  try {
    await ElMessageBox.confirm(
      `确认清空「${selectedGroup.value.groupName || '该群聊'}」的群规与长期记忆档案？清空后将随后续对话重新学习。`,
      '清空群记忆',
      { type: 'warning' }
    )
  } catch {
    return
  }
  await resetGlobalBotGroupMemory(selectedGroup.value.groupId)
  ElMessage.success('已清空该群聊的长期记忆档案')
  await load()
  emit('stats-changed')
}

defineExpose({ reload: load })
onMounted(load)
</script>

<style scoped>
.group-memories-workbench {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(340px, 1fr);
  gap: 18px;
  align-items: start;
}

@media (max-width: 1120px) {
  .group-memories-workbench {
    grid-template-columns: 1fr;
  }
}

.porcelain-card {
  background: var(--admin-surface, var(--el-bg-color));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 16px;
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.pane-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.pane-head h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 650;
  color: var(--admin-text, var(--el-text-color-primary));
}

.pane-head p {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.summary-nums {
  display: flex;
  gap: 12px;
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
  font-variant-numeric: tabular-nums;
  flex-wrap: wrap;
}

.summary-nums strong {
  color: var(--admin-text, var(--el-text-color-primary));
}

.summary-nums strong.is-warn {
  color: #9a520a;
}

.filter-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.filter-pills {
  display: inline-flex;
  gap: 4px;
  background: var(--admin-header, var(--el-fill-color-light));
  padding: 3px;
  border-radius: 999px;
}

.filter-pills button {
  border: 0;
  border-radius: 999px;
  padding: 5px 12px;
  font-size: 12px;
  font-weight: 600;
  background: transparent;
  color: var(--admin-muted, var(--el-text-color-secondary));
  cursor: pointer;
}

.filter-pills button.is-active {
  background: var(--admin-surface, var(--el-bg-color));
  color: var(--admin-text, var(--el-text-color-primary));
}

.group-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-height: 200px;
}

.group-row {
  width: 100%;
  text-align: left;
  padding: 13px 14px;
  border-radius: 14px;
  border: 1.5px solid var(--admin-divider, var(--el-border-color-lighter));
  background: var(--admin-surface, var(--el-bg-color));
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 9px;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.group-row.is-selected {
  border-color: var(--admin-accent, #5a3fd9);
  background: var(--admin-selected, #f7f5ff);
}

.group-row__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.group-id {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  flex: 1;
}

.group-av {
  width: 36px;
  height: 36px;
  border-radius: 12px;
  overflow: hidden;
  background: var(--admin-action, #16151d);
  color: var(--admin-on-color, #ffffff);
  font-size: 13px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.group-av img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.group-av.is-lg {
  width: 42px;
  height: 42px;
  font-size: 15px;
}

.group-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.group-name {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.group-name strong {
  font-size: 14px;
  color: var(--admin-text, var(--el-text-color-primary));
}

.group-name code {
  font-size: 11px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.group-brief {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.group-right {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
  flex: none;
}

.group-right small {
  font-size: 11px;
  color: var(--admin-muted, var(--el-text-color-secondary));
  font-variant-numeric: tabular-nums;
}

.state-pill {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 9px;
  border-radius: 999px;
}

.state-pill.is-ok {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 12%, transparent);
}

.state-pill.is-warn {
  color: #9a520a;
  background: color-mix(in srgb, #d97706 14%, transparent);
}

.state-pill.is-muted {
  color: var(--admin-muted, var(--el-text-color-secondary));
  background: var(--admin-header, var(--el-fill-color-light));
}

.group-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding-left: 46px;
}

.group-tags span {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  color: var(--admin-text, var(--el-text-color-regular));
  background: var(--admin-surface, var(--el-bg-color));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
}

.pager-wrap {
  display: flex;
  justify-content: flex-end;
}

.inspector-pane {
  position: sticky;
  top: 16px;
  background: transparent;
  padding: 0;
  margin: 0;
  border-radius: 0;
  line-height: inherit;
}

.inspector-shell {
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 16px;
  padding: 18px 20px;
  background: var(--admin-striped, var(--el-fill-color-lighter));
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.inspector-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  flex-wrap: wrap;
}

.inspector-group {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.inspector-group strong {
  display: block;
  font-size: 15px;
  color: var(--admin-text, var(--el-text-color-primary));
}

.inspector-group small {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.lock-toggle {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  font-weight: 600;
  color: #0f7b48;
}

.lock-toggle .is-locked {
  color: #9a520a;
}

.global-pause-banner {
  background: color-mix(in srgb, #d97706 10%, var(--admin-surface, #fff));
  border: 1px solid color-mix(in srgb, #d97706 30%, transparent);
  color: #9a520a;
  font-size: 12px;
  line-height: 1.5;
  padding: 9px 12px;
  border-radius: 10px;
}

.announcement-note {
  background: var(--admin-surface, var(--el-bg-color));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 10px;
  padding: 9px 12px;
}

.announcement-note small {
  font-size: 11px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.announcement-note p {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.5;
  color: var(--admin-text, var(--el-text-color-regular));
  white-space: pre-wrap;
}

.sample-panel {
  background: var(--admin-surface, var(--el-bg-color));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 12px;
  padding: 12px;
}

.sample-panel__head {
  font-size: 12px;
  font-weight: 600;
  color: var(--admin-text, var(--el-text-color-primary));
  margin-bottom: 8px;
}

.sample-items {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 180px;
  overflow-y: auto;
}

.sample-items li {
  font-size: 12px;
  line-height: 1.5;
  color: var(--admin-text, var(--el-text-color-regular));
  background: var(--admin-header, var(--el-fill-color-light));
  padding: 6px 10px;
  border-radius: 8px;
}

.sample-empty {
  font-size: 12px;
  line-height: 1.55;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.inspector-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.inspector-actions__right {
  display: flex;
  gap: 8px;
  margin-left: auto;
}

.inspector-empty {
  border: 1px dashed var(--admin-divider, var(--el-border-color));
  border-radius: 16px;
  padding: 40px 20px;
}
</style>
