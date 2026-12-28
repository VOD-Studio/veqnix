<template>
  <div class="app-container global-bot-workbench">
    <!-- 顶部主工作台头（Porcelain 风格：白底细线、深墨主操作、克制状态色） -->
    <header class="wb-head">
      <div class="wb-head__left">
        <div class="wb-title-row">
          <h1>全局机器人</h1>
          <code class="wb-handle">@{{ config.botUserName || 'lxq_global_bot' }}</code>
          <span class="wb-status" :class="botEnabled ? 'is-on' : 'is-off'">
            <i />{{ headerStatusText }}
          </span>
        </div>
        <p class="wb-desc">
          {{ headerDescText }}
        </p>
      </div>

      <div class="wb-head__actions">
        <el-button @click="openLogsDrawer">实际回复日志</el-button>
        <el-button :icon="Refresh" :loading="loading" @click="loadAll">刷新</el-button>
        <el-button
          v-if="canEdit"
          :type="botEnabled ? 'default' : 'primary'"
          :loading="savingFeatures"
          @click="quickToggleMaster"
        >
          {{ botEnabled ? '暂停全部响应' : '恢复全局运行' }}
        </el-button>
      </div>
    </header>

    <!-- 统一单入口四分栏切换胶囊 -->
    <nav class="wb-tabs-bar" aria-label="全局机器人配置分区">
      <div class="wb-tab-pills" role="tablist">
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'trigger'"
          :class="{ 'is-active': activeTab === 'trigger' }"
          @click="activeTab = 'trigger'"
        >
          触发策略与运行
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'persona'"
          :class="{ 'is-active': activeTab === 'persona' }"
          @click="activeTab = 'persona'"
        >
          身份与性格设定
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'profiles'"
          :class="{ 'is-active': activeTab === 'profiles' }"
          @click="activeTab = 'profiles'"
        >
          用户风格档案 ({{ stats.profiledUsers || 0 }}/{{ stats.totalUsers || 0 }})
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'group-memories'"
          :class="{ 'is-active': activeTab === 'group-memories' }"
          @click="activeTab = 'group-memories'"
        >
          群聊记忆库 ({{ stats.memorizedGroups || 0 }}/{{ stats.totalGroups || 0 }})
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'switches'"
          :class="{ 'is-active': activeTab === 'switches' }"
          @click="activeTab = 'switches'"
        >
          全量功能开关
        </button>
      </div>
      <div class="wb-tabs-meta">
        <span>AI 管理员与超级管理员可管理全部群</span>
        <span v-if="config.updateTime">· 最近更新：{{ config.updateTime }}</span>
      </div>
    </nav>

    <!-- 分区内容（KeepAlive 保留未保存编辑与筛选状态） -->
    <KeepAlive>
      <BotTriggerTab
        v-if="activeTab === 'trigger'"
        :policy-form="policyForm"
        :stats="stats"
        :keyword-groups="keywordGroups"
        :group-overrides="groupOverrides"
        :bot-name="personaForm.botName"
        :saving-policy="savingConfig"
        :can-edit="canEdit"
        :config-loaded="configLoaded"
        @save-policy="handleSavePolicy"
        @save-keyword-group="handleSaveKeywordGroup"
        @toggle-keyword-group="handleToggleKeywordGroup"
        @delete-keyword-group="handleDeleteKeywordGroup"
        @save-group-override="handleSaveGroupOverride"
        @delete-group-override="handleDeleteGroupOverride"
        @open-logs="openLogsDrawer"
      />

      <BotPersonaTab
        v-else-if="activeTab === 'persona'"
        :form="personaForm"
        :bot-user-name="config.botUserName"
        :features="featureForm"
        :allow-ai-opinion="policyForm.allowAiOpinion"
        :auto-summary-enabled="policyForm.autoSummaryEnabled"
        :reply-style-mode="policyForm.replyStyleMode"
        :saving="savingConfig"
        :can-edit="canEdit"
        @save="handleSavePersona"
      />

      <BotProfilesTab
        v-else-if="activeTab === 'profiles'"
        ref="profilesTabRef"
        :stats="stats"
        :can-edit-profile="canEditProfile"
        :memory-auto-learn="personaForm.memoryAutoLearn"
        @stats-changed="loadConfig"
      />

      <BotGroupMemoriesTab
        v-else-if="activeTab === 'group-memories'"
        ref="groupMemoriesTabRef"
        :stats="stats"
        :can-edit-profile="canEditProfile"
        :memory-auto-learn="personaForm.memoryAutoLearn"
        @stats-changed="loadConfig"
      />

      <BotSwitchesTab
        v-else
        :feature-form="featureForm"
        :capabilities="capabilities"
        :saving="savingFeatures"
        :can-edit="canEdit"
        @save="handleSaveFeatures"
        @toggle-master="handleToggleMaster"
        @go-model-config="goModelConfig"
      />
    </KeepAlive>

    <!-- 实际回复与配置变更日志抽屉 -->
    <el-drawer v-model="logsOpen" title="实际回复与配置变更日志" size="560px" destroy-on-close>
      <div class="logs-drawer">
        <div class="logs-notice">
          仅保存机器人实际发出的回复记录与管理员配置变更；未触发的静默消息不落库。
        </div>

        <div class="logs-filter">
          <div class="wb-tab-pills">
            <button type="button" :class="{ 'is-active': logFilter === '' }" @click="switchLogFilter('')">全部</button>
            <button type="button" :class="{ 'is-active': logFilter === 'reply' }" @click="switchLogFilter('reply')">实际回复</button>
            <button type="button" :class="{ 'is-active': logFilter === 'config' }" @click="switchLogFilter('config')">配置变更</button>
          </div>
          <el-button size="small" :loading="logsLoading" @click="loadLogs">刷新</el-button>
        </div>

        <div v-loading="logsLoading" class="logs-list">
          <article v-for="log in logList" :key="log.id" class="log-item">
            <div class="log-item__top">
              <div class="log-item__tags">
                <span class="log-badge" :data-type="log.triggerType">
                  {{ triggerTypeLabel(log.triggerType) }}
                </span>
                <strong>{{ log.groupName || '全站全局策略' }}</strong>
              </div>
              <small>{{ log.createTime }}</small>
            </div>

            <div v-if="log.matchedKeywords" class="log-meta">
              命中：{{ log.matchedKeywords }}
            </div>

            <p class="log-excerpt">
              <strong>{{ log.logType === 'config' ? `${log.operatorName}：` : `${log.operatorName || '成员'}：` }}</strong>
              {{ log.triggerExcerpt }}
            </p>

            <div v-if="log.replyExcerpt" class="log-reply">
              <span>机器人回复：</span>{{ log.replyExcerpt }}
            </div>

            <div v-if="log.logType === 'reply' && canEdit" class="log-feedback">
              <button
                type="button"
                :class="{ 'is-active': log.feedback === 'helpful' }"
                @click="markFeedback(log, log.feedback === 'helpful' ? '' : 'helpful')"
              >
                有帮助
              </button>
              <button
                type="button"
                :class="{ 'is-warn': log.feedback === 'unwanted' }"
                @click="markFeedback(log, log.feedback === 'unwanted' ? '' : 'unwanted')"
              >
                不应回复
              </button>
            </div>
          </article>

          <el-empty v-if="!logsLoading && !logList.length" description="暂无日志记录" :image-size="64" />
        </div>

        <div v-if="logTotal > logPageSize" class="logs-pager">
          <el-pagination
            v-model:current-page="logPageNum"
            :page-size="logPageSize"
            :total="logTotal"
            layout="total, prev, pager, next"
            @current-change="loadLogs"
          />
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="AiGlobalBot">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Refresh } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import useUserStore from '@/store/modules/user'
import {
  createGlobalBotKeywordGroup,
  deleteGlobalBotGroupOverride,
  deleteGlobalBotKeywordGroup,
  getGlobalBotConfig,
  listGlobalBotGroupOverrides,
  listGlobalBotKeywordGroups,
  listGlobalBotLogs,
  markGlobalBotLogFeedback,
  saveGlobalBotGroupOverride,
  updateGlobalBotConfig,
  updateGlobalBotFeatures,
  updateGlobalBotKeywordGroup
} from '@/api/ai/bot'
import { getIntegrationCapabilities } from '@/api/system/integration'
import BotTriggerTab from './components/BotTriggerTab.vue'
import BotPersonaTab from './components/BotPersonaTab.vue'
import BotProfilesTab from './components/BotProfilesTab.vue'
import BotGroupMemoriesTab from './components/BotGroupMemoriesTab.vue'
import BotSwitchesTab from './components/BotSwitchesTab.vue'

const router = useRouter()
const userStore = useUserStore()

const activeTab = ref('trigger')
const loading = ref(false)
const configLoaded = ref(false)
const savingConfig = ref(false)
const savingFeatures = ref(false)
const profilesTabRef = ref(null)
const groupMemoriesTabRef = ref(null)

const config = ref({})
const capabilities = ref({ searchProviders: [], weatherReady: false, mediaActive: {} })
const keywordGroups = ref([])
const groupOverrides = ref([])

const stats = reactive({
  totalUsers: 0,
  profiledUsers: 0,
  lockedUsers: 0,
  totalSamples: 0,
  memorizedGroups: 0,
  lockedGroupMemories: 0,
  totalGroups: 0,
  whitelistedGroups: 0,
  disabledGroups: 0,
  throttledGroups: 0,
  todayReplies: 0,
  todayProactiveReplies: 0,
  todayFollowupReplies: 0,
  helpfulRate: 100
})

const personaForm = reactive({
  botName: '云小助',
  botAvatar: '',
  signature: '',
  personaPrompt: '',
  personality: '',
  speakingStyleDefault: '',
  mirrorIntensity: 'high',
  mirrorInstruction: '',
  welcomeMessage: '',
  memoryAutoLearn: true,
  memoryLearnInterval: 3,
  groupMemoryLearnInterval: 10,
  styleLearnExclusions: ['short_reply'],
  styleLearnCustomExclusions: ''
})

const policyForm = reactive({
  triggerMode: 'ai_proactive',
  coverAllGroups: true,
  allowAiOpinion: true,
  replyToBotEnabled: true,
  autoSummaryEnabled: false,
  replyStyleMode: 'adaptive',
  groupCooldownSeconds: 30,
  groupWindowMaxReplies: 5,
  quietHoursEnabled: true,
  quietHoursStart: '23:00',
  quietHoursEnd: '07:00',
  followupListenMessages: 3,
  followupListenTtlSeconds: 180
})

const featureForm = reactive({})

const canEdit = computed(() => {
  const perms = userStore.permissions || []
  return perms.includes('*:*:*') || perms.includes('ai:bot:edit')
})

const canEditProfile = computed(() => {
  const perms = userStore.permissions || []
  return perms.includes('*:*:*') || perms.includes('ai:bot:profile:edit')
})

const botEnabled = computed(() => featureForm['feature.global_bot.enabled'] !== false)
const groupChatEnabled = computed(() => featureForm['feature.global_bot.group_chat.enabled'] !== false)

const headerStatusText = computed(() => {
  if (!botEnabled.value) return '已暂停全部响应'
  if (!groupChatEnabled.value) return '运行中 · 仅私聊（群聊已关）'
  if (!policyForm.coverAllGroups) {
    return `运行中 · 仅白名单群 (${stats.whitelistedGroups || 0})`
  }
  if ((stats.disabledGroups || 0) > 0) {
    const active = Math.max(0, (stats.totalGroups || 0) - (stats.disabledGroups || 0))
    return `运行中 · 覆盖 ${active}/${stats.totalGroups || 0} 群`
  }
  return '运行中 · 覆盖全部群'
})

const headerDescText = computed(() => {
  const followupText = policyForm.followupListenMessages > 0
    ? `回复后自动监听后续 ${policyForm.followupListenMessages} 句对话；`
    : '回复后不自动持续监听；'
  return `支持群聊长期记忆与全局排除学习行为；${followupText}默认不主动总结群聊，日志仅保留实际回复与配置变更。`
})

function applyConfigData(data) {
  config.value = data || {}
  personaForm.botName = data.botName || '云小助'
  personaForm.botAvatar = data.botAvatar || ''
  personaForm.signature = data.signature || ''
  personaForm.personaPrompt = data.personaPrompt || ''
  personaForm.personality = data.personality || ''
  personaForm.speakingStyleDefault = data.speakingStyleDefault || ''
  personaForm.mirrorIntensity = data.mirrorIntensity || 'high'
  personaForm.mirrorInstruction = data.mirrorInstruction || ''
  personaForm.welcomeMessage = data.welcomeMessage || ''
  personaForm.memoryAutoLearn = data.memoryAutoLearn !== false
  personaForm.memoryLearnInterval = Number(data.memoryLearnInterval || 3)
  personaForm.groupMemoryLearnInterval = Number(data.groupMemoryLearnInterval || 10)
  personaForm.styleLearnExclusions = Array.isArray(data.styleLearnExclusions)
    ? [...data.styleLearnExclusions]
    : ['short_reply']
  personaForm.styleLearnCustomExclusions = data.styleLearnCustomExclusions || ''

  policyForm.triggerMode = data.triggerMode || 'ai_proactive'
  policyForm.coverAllGroups = data.coverAllGroups !== false
  policyForm.allowAiOpinion = data.allowAiOpinion !== false
  policyForm.replyToBotEnabled = data.replyToBotEnabled !== false
  policyForm.autoSummaryEnabled = Boolean(data.autoSummaryEnabled)
  policyForm.replyStyleMode = data.replyStyleMode || 'adaptive'
  policyForm.groupCooldownSeconds = Number(data.groupCooldownSeconds ?? 30)
  policyForm.groupWindowMaxReplies = Number(data.groupWindowMaxReplies ?? 5)
  policyForm.quietHoursEnabled = data.quietHoursEnabled !== false
  policyForm.quietHoursStart = data.quietHoursStart || '23:00'
  policyForm.quietHoursEnd = data.quietHoursEnd || '07:00'
  policyForm.followupListenMessages = Number(data.followupListenMessages ?? 3)
  policyForm.followupListenTtlSeconds = Number(data.followupListenTtlSeconds ?? 180)

  Object.assign(stats, data.stats || {})

  const featuresFromBot = data.features || {}
  for (const [k, v] of Object.entries(featuresFromBot)) {
    featureForm[k] = Boolean(v)
  }
  configLoaded.value = true
}

async function loadConfig() {
  const [botRes, capRes] = await Promise.all([
    getGlobalBotConfig(),
    getIntegrationCapabilities().catch(() => ({ data: {} }))
  ])
  applyConfigData(botRes?.data || {})
  capabilities.value = capRes?.data || {}
}

async function loadTriggerMeta() {
  const [kwRes, ovRes] = await Promise.all([
    listGlobalBotKeywordGroups().catch(() => ({ data: [] })),
    listGlobalBotGroupOverrides().catch(() => ({ data: [] }))
  ])
  keywordGroups.value = kwRes?.data || []
  groupOverrides.value = ovRes?.data || []
}

async function loadAll() {
  loading.value = true
  try {
    await Promise.all([loadConfig(), loadTriggerMeta()])
    profilesTabRef.value?.reload?.()
    groupMemoriesTabRef.value?.reload?.()
  } finally {
    loading.value = false
  }
}

async function handleSavePolicy() {
  if (policyForm.quietHoursEnabled && policyForm.quietHoursStart === policyForm.quietHoursEnd) {
    ElMessage.warning('免打扰开始时间与结束时间不能相同')
    return
  }
  savingConfig.value = true
  try {
    const res = await updateGlobalBotConfig({ ...policyForm })
    applyConfigData(res?.data || {})
    ElMessage.success('群聊触发、回复监听与频控策略已保存并同步全群')
  } finally {
    savingConfig.value = false
  }
}

async function handleSavePersona() {
  if (!personaForm.botName.trim()) {
    ElMessage.warning('请填写机器人昵称')
    return
  }
  savingConfig.value = true
  try {
    const res = await updateGlobalBotConfig({
      botName: personaForm.botName.trim(),
      botAvatar: personaForm.botAvatar,
      signature: personaForm.signature,
      personaPrompt: personaForm.personaPrompt,
      personality: personaForm.personality,
      speakingStyleDefault: personaForm.speakingStyleDefault,
      mirrorIntensity: personaForm.mirrorIntensity,
      mirrorInstruction: personaForm.mirrorInstruction,
      welcomeMessage: personaForm.welcomeMessage,
      memoryAutoLearn: personaForm.memoryAutoLearn,
      memoryLearnInterval: personaForm.memoryLearnInterval,
      groupMemoryLearnInterval: personaForm.groupMemoryLearnInterval,
      styleLearnExclusions: [...(personaForm.styleLearnExclusions || [])],
      styleLearnCustomExclusions: personaForm.styleLearnCustomExclusions || ''
    })
    applyConfigData(res?.data || {})
    ElMessage.success('全局机器人身份、性格与学习规则已保存并全站生效')
  } finally {
    savingConfig.value = false
  }
}

async function handleSaveFeatures() {
  savingFeatures.value = true
  try {
    const payload = {}
    for (const [k, v] of Object.entries(featureForm)) {
      payload[k] = Boolean(v)
    }
    const res = await updateGlobalBotFeatures(payload)
    applyConfigData(res?.data || {})
    ElMessage.success('全量功能开关已保存并热生效')
  } finally {
    savingFeatures.value = false
  }
}

async function handleToggleMaster(next = !botEnabled.value) {
  try {
    await ElMessageBox.confirm(
      next
        ? '确认立即恢复全局机器人在全站群聊与私聊中的响应？'
        : '确认立即紧急暂停全局机器人在全站群聊与私聊中的全部响应？',
      next ? '恢复全局运行' : '暂停全部响应',
      { type: next ? 'info' : 'warning' }
    )
  } catch {
    return
  }
  const prev = featureForm['feature.global_bot.enabled']
  featureForm['feature.global_bot.enabled'] = next
  savingFeatures.value = true
  try {
    const res = await updateGlobalBotFeatures({ 'feature.global_bot.enabled': next })
    applyConfigData(res?.data || {})
    ElMessage.success(next ? '已恢复全局机器人运行' : '已紧急暂停全部响应')
  } catch (err) {
    featureForm['feature.global_bot.enabled'] = prev
    throw err
  } finally {
    savingFeatures.value = false
  }
}

async function quickToggleMaster() {
  await handleToggleMaster(!botEnabled.value)
}

async function handleSaveKeywordGroup(payload, resolve, reject) {
  try {
    if (payload.id) {
      await updateGlobalBotKeywordGroup(payload.id, payload)
      ElMessage.success('关键词分组已更新')
    } else {
      await createGlobalBotKeywordGroup(payload)
      ElMessage.success('已新建关键词分组')
    }
    await loadTriggerMeta()
    resolve?.()
  } catch (err) {
    reject?.(err)
  }
}

async function handleToggleKeywordGroup(grp, enabled) {
  await updateGlobalBotKeywordGroup(grp.id, { enabled })
  grp.enabled = enabled
  ElMessage.success(enabled ? `已启用「${grp.groupName}」` : `已停用「${grp.groupName}」`)
}

async function handleDeleteKeywordGroup(grp) {
  try {
    await ElMessageBox.confirm(`确认删除关键词分组「${grp.groupName}」？`, '删除词组', { type: 'warning' })
  } catch {
    return
  }
  await deleteGlobalBotKeywordGroup(grp.id)
  ElMessage.success('已删除关键词分组')
  await loadTriggerMeta()
}

async function handleSaveGroupOverride(payload, resolve, reject) {
  try {
    await saveGlobalBotGroupOverride(payload)
    ElMessage.success('群级例外配置已保存')
    await Promise.all([loadTriggerMeta(), loadConfig()])
    resolve?.()
  } catch (err) {
    reject?.(err)
  }
}

async function handleDeleteGroupOverride(item) {
  try {
    await ElMessageBox.confirm(`确认移除「${item.groupName}」的例外设置，恢复跟随全局策略？`, '移除例外', { type: 'warning' })
  } catch {
    return
  }
  await deleteGlobalBotGroupOverride(item.groupId)
  ElMessage.success('已移除群级例外')
  await Promise.all([loadTriggerMeta(), loadConfig()])
}

function goModelConfig() {
  const matched = router.getRoutes().find((r) => r.path?.endsWith('/ai/model') || r.name === 'AiModel')
  router.push(matched ? matched.path : '/admin/forum/ai/model')
}

// 实际回复与配置变更日志抽屉
const logsOpen = ref(false)
const logsLoading = ref(false)
const logFilter = ref('')
const logList = ref([])
const logTotal = ref(0)
const logPageNum = ref(1)
const logPageSize = 15

function openLogsDrawer() {
  logsOpen.value = true
  logPageNum.value = 1
  loadLogs()
}

function switchLogFilter(next) {
  logFilter.value = next
  logPageNum.value = 1
  loadLogs()
}

async function loadLogs() {
  logsLoading.value = true
  try {
    const res = await listGlobalBotLogs({
      logType: logFilter.value || undefined,
      pageNum: logPageNum.value,
      pageSize: logPageSize
    })
    const page = res?.data || {}
    logList.value = page.records || []
    logTotal.value = Number(page.total || 0)
  } finally {
    logsLoading.value = false
  }
}

async function markFeedback(item, feedback) {
  await markGlobalBotLogFeedback(item.id, feedback)
  item.feedback = feedback
  ElMessage.success('已更新回复反馈')
  loadConfig().catch(() => {})
}

function triggerTypeLabel(type) {
  return {
    mention: '直接 @提及',
    reply_to_bot: '回复机器人',
    followup: '回复后监听跟进',
    ai_proactive: 'AI 话题主动接话',
    risk_alert: '风险高优提醒',
    config_update: '配置变更'
  }[type] || '实际回复'
}

onMounted(loadAll)
</script>

<style scoped>
.global-bot-workbench {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.wb-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.wb-head__left {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.wb-title-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.wb-title-row h1 {
  margin: 0;
  font-size: 24px;
  font-weight: 700;
  letter-spacing: -0.03em;
  color: var(--admin-text, var(--el-text-color-primary));
}

.wb-handle {
  font-family: var(--admin-mono, monospace);
  font-size: 12px;
  padding: 3px 10px;
  border-radius: 999px;
  color: var(--admin-text, var(--el-text-color-regular));
  background: var(--admin-header, var(--el-fill-color-light));
}

.wb-status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  padding: 3px 10px;
  border-radius: 999px;
}

.wb-status i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}

.wb-status.is-on {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 12%, transparent);
}

.wb-status.is-on i {
  background: #18a957;
}

.wb-status.is-off {
  color: #b91c1c;
  background: color-mix(in srgb, #dc2626 12%, transparent);
}

.wb-status.is-off i {
  background: #dc2626;
}

.wb-desc {
  margin: 0;
  font-size: 13px;
  line-height: 1.55;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.wb-head__actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.wb-tabs-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--admin-divider, var(--el-border-color-lighter));
}

.wb-tab-pills {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px;
  border-radius: 999px;
  background: var(--admin-header, var(--el-fill-color-light));
  flex-wrap: wrap;
}

.wb-tab-pills button {
  border: 0;
  border-radius: 999px;
  padding: 7px 16px;
  font-size: 13px;
  font-weight: 500;
  background: transparent;
  color: var(--admin-muted, var(--el-text-color-secondary));
  cursor: pointer;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.wb-tab-pills button:hover {
  color: var(--admin-text, var(--el-text-color-primary));
}

.wb-tab-pills button.is-active {
  font-weight: 600;
  background: var(--admin-surface, var(--el-bg-color));
  color: var(--admin-text, var(--el-text-color-primary));
  box-shadow: 0 1px 2px rgba(22, 21, 29, 0.08);
}

.wb-tabs-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.logs-drawer {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.logs-notice {
  background: var(--admin-striped, var(--el-fill-color-lighter));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 10px;
  padding: 10px 12px;
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.logs-filter {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.logs-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-height: 160px;
}

.log-item {
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 12px;
  padding: 12px 14px;
  background: var(--admin-surface, var(--el-bg-color));
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.log-item__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
}

.log-item__tags {
  display: flex;
  align-items: center;
  gap: 8px;
}

.log-item__top small {
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.log-badge {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  color: var(--admin-link, #5a3fd9);
  background: var(--admin-selected, #eeeaff);
}

.log-badge[data-type='risk_alert'] {
  color: #9a520a;
  background: color-mix(in srgb, #d97706 14%, transparent);
}

.log-badge[data-type='followup'] {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 14%, transparent);
}

.log-badge[data-type='config_update'] {
  color: var(--admin-text, var(--el-text-color-regular));
  background: var(--admin-header, var(--el-fill-color-light));
}

.log-meta {
  font-size: 11px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.log-excerpt {
  margin: 0;
  font-size: 13px;
  line-height: 1.5;
  color: var(--admin-text, var(--el-text-color-primary));
}

.log-reply {
  background: var(--admin-striped, var(--el-fill-color-lighter));
  border-radius: 8px;
  padding: 8px 10px;
  font-size: 12px;
  line-height: 1.55;
  color: var(--admin-text, var(--el-text-color-regular));
}

.log-reply span {
  font-weight: 600;
  color: var(--admin-link, #5a3fd9);
}

.log-feedback {
  display: flex;
  gap: 6px;
  margin-top: 2px;
}

.log-feedback button {
  border: 1px solid var(--admin-divider, var(--el-border-color));
  border-radius: 999px;
  padding: 3px 10px;
  font-size: 11px;
  background: transparent;
  color: var(--admin-muted, var(--el-text-color-secondary));
  cursor: pointer;
}

.log-feedback button.is-active {
  border-color: #18a957;
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 12%, transparent);
}

.log-feedback button.is-warn {
  border-color: #d97706;
  color: #9a520a;
  background: color-mix(in srgb, #d97706 12%, transparent);
}

.logs-pager {
  display: flex;
  justify-content: flex-end;
}
</style>
