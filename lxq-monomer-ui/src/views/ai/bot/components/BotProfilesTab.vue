<template>
  <div class="profiles-workbench">
    <!-- 左栏：搜索、筛选与可扫视用户列表 -->
    <section class="porcelain-card master-pane">
      <div class="pane-head">
        <div>
          <h2>全站用户性格与说话风格记忆库</h2>
          <p>点击任一成员即可在右侧查看近期发言样本、人工微调风格或切换自动学习状态（默认开启自动学习）。</p>
        </div>
        <div class="pane-head__right">
          <div class="summary-nums">
            <span>活跃 <strong>{{ stats.totalUsers || 0 }}</strong></span>
            <span>已建档 <strong>{{ stats.profiledUsers || 0 }}</strong></span>
            <span>锁定 <strong class="is-warn">{{ stats.lockedUsers || 0 }}</strong></span>
            <span>样本 <strong>{{ stats.totalSamples || 0 }}</strong></span>
          </div>
          <el-button
            v-if="canEditProfile"
            size="small"
            plain
            :loading="batchReanalyzing"
            @click="handleBatchReanalyze"
          >
            按当前规则重析未锁定档案
          </el-button>
        </div>
      </div>

      <div class="filter-row">
        <el-input
          v-model="query.keyword"
          placeholder="搜索昵称、账号或风格标签"
          clearable
          style="flex: 1 1 200px"
          @keyup.enter="search"
          @clear="search"
        />
        <div class="filter-pills">
          <button type="button" :class="{ 'is-active': !query.onlyProfiled }" @click="setFilter(false)">全部用户</button>
          <button type="button" :class="{ 'is-active': query.onlyProfiled }" @click="setFilter(true)">仅看已建档</button>
        </div>
        <el-button type="primary" size="small" @click="search">查询</el-button>
        <el-button size="small" @click="reset">重置</el-button>
      </div>

      <div v-loading="loading" class="user-list">
        <button
          v-for="row in list"
          :key="row.userId"
          type="button"
          class="user-row"
          :class="{ 'is-selected': selectedUser?.userId === row.userId }"
          @click="selectUser(row)"
        >
          <div class="user-row__top">
            <div class="user-id">
              <span class="user-av">
                <img
                  v-if="avatarSrc(row)"
                  :src="avatarSrc(row)"
                  :alt="row.nickName || row.userName || '头像'"
                  @error="markAvatarBroken(row.userId)"
                />
                <span v-else>{{ (row.nickName || row.userName || '用').slice(0, 1) }}</span>
              </span>
              <div class="user-copy">
                <div class="user-name">
                  <strong>{{ row.nickName || row.userName }}</strong>
                  <code>@{{ row.userName }} #{{ row.userId }}</code>
                </div>
                <span class="user-brief">{{ row.personalitySummary || row.speakingStyle || '暂无风格提炼，等待后续对话自动学习' }}</span>
              </div>
            </div>
            <div class="user-right">
              <span class="state-pill" :class="statusClass(row)">{{ statusLabel(row) }}</span>
              <small>{{ row.messageCount || 0 }} 条样本 · {{ row.lastInteractedAt || '无记录' }}</small>
            </div>
          </div>

          <div v-if="splitTags(row.styleTags).length" class="user-tags">
            <span v-for="t in splitTags(row.styleTags)" :key="t">{{ t }}</span>
          </div>
        </button>

        <el-empty v-if="!loading && !list.length" description="没有匹配的用户风格档案" :image-size="64" />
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

    <!-- 右栏：实时风格检查与编辑面板 -->
    <aside class="inspector-pane">
      <div v-if="selectedUser" v-loading="loadingDetail" class="inspector-shell">
        <div class="inspector-head">
          <div class="inspector-user">
            <span class="user-av is-lg">
              <img
                v-if="avatarSrc(selectedUser)"
                :src="avatarSrc(selectedUser)"
                :alt="selectedUser.nickName || selectedUser.userName || '头像'"
                @error="markAvatarBroken(selectedUser.userId)"
              />
              <span v-else>{{ (selectedUser.nickName || selectedUser.userName || '用').slice(0, 1) }}</span>
            </span>
            <div>
              <strong>{{ selectedUser.nickName || selectedUser.userName }}</strong>
              <small>@{{ selectedUser.userName }} · {{ selectedUser.messageCount || 0 }} 条样本</small>
            </div>
          </div>
          <div class="lock-toggle">
            <span :class="{ 'is-locked': !autoLearnEnabled }">
              {{ autoLearnEnabled ? '自动学习' : '人工已锁定' }}
            </span>
            <el-switch
              v-model="autoLearnEnabled"
              :disabled="!canEditProfile"
              aria-label="允许该用户档案自动学习更新"
            />
          </div>
        </div>

        <div v-if="!memoryAutoLearn" class="global-pause-banner">
          当前全站「自动学习总开关」处于手工维护状态，单个用户开关暂不会触发自动提炼；可在「身份与性格设定」中开启。
        </div>

        <el-form label-position="top" class="inspector-form" :disabled="!canEditProfile">
          <el-form-item label="性格特征描述">
            <el-input
              v-model="editForm.personalitySummary"
              type="textarea"
              :rows="3"
              maxlength="1000"
              show-word-limit
              placeholder="例如：性格务实直接、喜欢先看结论，不喜客套"
            />
          </el-form-item>

          <el-form-item label="说话风格描述">
            <el-input
              v-model="editForm.speakingStyle"
              type="textarea"
              :rows="3"
              maxlength="1000"
              show-word-limit
              placeholder="例如：短句居多、自然口语、少用感叹号"
            />
          </el-form-item>

          <el-form-item label="风格标签（英文逗号分隔）">
            <el-input v-model="editForm.styleTags" maxlength="500" placeholder="短句直球,先给结论,务实克制" />
          </el-form-item>

          <el-form-item label="「以彼之道还施彼身」专属回复指令">
            <el-input
              v-model="editForm.mirrorPrompt"
              type="textarea"
              :rows="3"
              maxlength="1500"
              show-word-limit
              placeholder="告诉机器人与该成员对话时如何匹配语气、节奏与口癖"
            />
          </el-form-item>
        </el-form>

        <div class="sample-panel">
          <div class="sample-panel__head">近期采集到的真实发言样本（{{ detailSamples.length }} 条）</div>
          <ul v-if="detailSamples.length" class="sample-items">
            <li v-for="(s, idx) in detailSamples" :key="idx">“{{ s }}”</li>
          </ul>
          <div v-else class="sample-empty">尚未采集到该成员的有效发言样本。</div>
        </div>

        <div v-if="canEditProfile" class="inspector-actions">
          <el-button
            v-if="selectedUser.profiled"
            size="small"
            plain
            type="danger"
            @click="handleReset"
          >
            清空档案
          </el-button>
          <div class="inspector-actions__right">
            <el-button
              v-if="(selectedUser.messageCount || 0) > 0"
              size="small"
              :loading="reanalyzing"
              @click="handleReanalyze"
            >
              AI 重新提炼
            </el-button>
            <el-button type="primary" size="small" :loading="saving" @click="handleSave">
              保存用户档案
            </el-button>
          </div>
        </div>
      </div>

      <div v-else class="inspector-empty">
        <el-empty description="在左侧点击任一用户查看并编辑其风格档案" :image-size="70" />
      </div>
    </aside>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getGlobalBotProfile,
  listGlobalBotProfiles,
  reanalyzeGlobalBotProfile,
  reanalyzeUnlockedGlobalBotProfiles,
  resetGlobalBotProfile,
  saveGlobalBotProfile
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
const batchReanalyzing = ref(false)
const list = ref([])
const total = ref(0)
const selectedUser = ref(null)
const brokenAvatars = reactive({})
const baselineSnapshot = ref('')

const query = reactive({
  keyword: '',
  onlyProfiled: false,
  pageNum: 1,
  pageSize: 15
})

const editForm = reactive({
  personalitySummary: '',
  speakingStyle: '',
  styleTags: '',
  mirrorPrompt: '',
  manualLocked: false
})

const autoLearnEnabled = computed({
  get: () => !editForm.manualLocked,
  set: (val) => {
    editForm.manualLocked = !val
  }
})

const detailSamples = computed(() => selectedUser.value?.sampleList || [])

function currentSnapshot() {
  return JSON.stringify({
    personalitySummary: editForm.personalitySummary,
    speakingStyle: editForm.speakingStyle,
    styleTags: editForm.styleTags,
    mirrorPrompt: editForm.mirrorPrompt,
    manualLocked: editForm.manualLocked
  })
}

const isDirty = computed(() => Boolean(selectedUser.value) && baselineSnapshot.value !== '' && currentSnapshot() !== baselineSnapshot.value)

function avatarSrc(row) {
  if (!row || brokenAvatars[row.userId]) return ''
  return resolveAvatarUrl(row.avatar || '')
}

function markAvatarBroken(userId) {
  if (userId != null) brokenAvatars[userId] = true
}

function splitTags(str) {
  return String(str || '').split(/[,，]/).map((s) => s.trim()).filter(Boolean)
}

function statusLabel(row) {
  if (row.manualLocked) return '人工锁定'
  if (row.profiled) return '自动学习'
  return '待学习'
}

function statusClass(row) {
  if (row.manualLocked) return 'is-warn'
  if (row.profiled) return 'is-ok'
  return 'is-muted'
}

function applyRowToForm(row) {
  editForm.personalitySummary = row?.personalitySummary || ''
  editForm.speakingStyle = row?.speakingStyle || ''
  editForm.styleTags = row?.styleTags || ''
  editForm.mirrorPrompt = row?.mirrorPrompt || ''
  editForm.manualLocked = Boolean(row?.manualLocked)
  baselineSnapshot.value = currentSnapshot()
}

async function selectUser(row, skipDirtyGuard = false) {
  if (!skipDirtyGuard && isDirty.value && selectedUser.value?.userId !== row?.userId) {
    try {
      await ElMessageBox.confirm('当前用户档案有未保存的修改，切换用户将丢弃这些修改，是否继续？', '未保存修改', { type: 'warning' })
    } catch {
      return
    }
  }
  selectedUser.value = row
  applyRowToForm(row)
  loadingDetail.value = true
  try {
    const res = await getGlobalBotProfile(row.userId)
    if (res?.data && selectedUser.value?.userId === row.userId) {
      selectedUser.value = res.data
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
    const res = await listGlobalBotProfiles({
      keyword: query.keyword || undefined,
      onlyProfiled: query.onlyProfiled,
      pageNum: query.pageNum,
      pageSize: query.pageSize
    })
    const page = res?.data || {}
    list.value = page.records || []
    total.value = Number(page.total || 0)
    if (list.value.length) {
      const keep = selectedUser.value
        ? list.value.find((u) => u.userId === selectedUser.value.userId)
        : null
      selectUser(keep || list.value[0], true)
    } else {
      selectedUser.value = null
      baselineSnapshot.value = ''
    }
  } finally {
    loading.value = false
  }
}

function setFilter(onlyProfiled) {
  query.onlyProfiled = onlyProfiled
  query.pageNum = 1
  load()
}

function search() {
  query.pageNum = 1
  load()
}

function reset() {
  query.keyword = ''
  query.onlyProfiled = false
  query.pageNum = 1
  load()
}

async function handleSave() {
  if (!selectedUser.value || !props.canEditProfile) return
  saving.value = true
  try {
    const res = await saveGlobalBotProfile(selectedUser.value.userId, { ...editForm })
    if (res?.data) {
      selectedUser.value = res.data
      applyRowToForm(res.data)
    }
    ElMessage.success('用户性格与说话风格档案已更新')
    await load()
    emit('stats-changed')
  } finally {
    saving.value = false
  }
}

async function handleReanalyze() {
  if (!selectedUser.value || !props.canEditProfile) return
  reanalyzing.value = true
  try {
    const res = await reanalyzeGlobalBotProfile(selectedUser.value.userId)
    if (res?.data) {
      selectedUser.value = res.data
      applyRowToForm(res.data)
    }
    ElMessage.success(`已完成「${selectedUser.value.nickName || selectedUser.value.userName}」的 AI 风格重析`)
    await load()
    emit('stats-changed')
  } finally {
    reanalyzing.value = false
  }
}

async function handleBatchReanalyze() {
  if (!props.canEditProfile) return
  try {
    await ElMessageBox.confirm(
      '将按当前全局「排除学习的用户行为」规则，异步重新提炼所有未锁定且有发言样本的用户档案。已人工锁定的档案不会被覆盖，是否继续？',
      '批量重析未锁定档案',
      { type: 'info' }
    )
  } catch {
    return
  }
  batchReanalyzing.value = true
  try {
    const res = await reanalyzeUnlockedGlobalBotProfiles()
    const count = Number(res?.data?.scheduled ?? 0)
    ElMessage.success(count > 0 ? `已提交 ${count} 位用户的后台重析任务，稍后刷新查看最新档案` : '当前没有需要重析的未锁定用户档案')
  } finally {
    batchReanalyzing.value = false
  }
}

async function handleReset() {
  if (!selectedUser.value || !props.canEditProfile) return
  try {
    await ElMessageBox.confirm(
      `确认清空「${selectedUser.value.nickName || selectedUser.value.userName}」的性格与说话风格记忆档案？清空后将随后续对话重新学习。`,
      '清空风格档案',
      { type: 'warning' }
    )
  } catch {
    return
  }
  await resetGlobalBotProfile(selectedUser.value.userId)
  ElMessage.success('已清空该用户的风格记忆档案')
  await load()
  emit('stats-changed')
}

defineExpose({ reload: load })
onMounted(load)
</script>

<style scoped>
.profiles-workbench {
  display: grid;
  grid-template-columns: minmax(0, 1.35fr) minmax(340px, 1fr);
  gap: 18px;
  align-items: start;
}

@media (max-width: 1120px) {
  .profiles-workbench {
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

.pane-head__right {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 8px;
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

.user-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-height: 200px;
}

.user-row {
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

.user-row.is-selected {
  border-color: var(--admin-accent, #5a3fd9);
  background: var(--admin-selected, #f7f5ff);
}

.user-row__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.user-id {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  flex: 1;
}

.user-av {
  width: 36px;
  height: 36px;
  border-radius: 50%;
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

.user-av img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.user-av.is-lg {
  width: 42px;
  height: 42px;
  font-size: 15px;
}

.user-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.user-name {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.user-name strong {
  font-size: 14px;
  color: var(--admin-text, var(--el-text-color-primary));
}

.user-name code {
  font-size: 11px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.user-brief {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-right {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
  flex: none;
}

.user-right small {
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

.user-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding-left: 46px;
}

.user-tags span {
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

.inspector-user {
  display: flex;
  align-items: center;
  gap: 10px;
}

.inspector-user strong {
  display: block;
  font-size: 15px;
  color: var(--admin-text, var(--el-text-color-primary));
}

.inspector-user small {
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
