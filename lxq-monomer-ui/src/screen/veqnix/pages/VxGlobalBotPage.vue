<template>
  <div class="vx-page vx-gbot-page">
    <VxTopBar
      mode="detail"
      :title="topTitle"
      :subtitle="topSubtitle"
      :back-label="section === 'home' ? '返回系统设置' : '返回全局机器人'"
      :edge-fade="edgeFade"
      @back="handleBack"
    >
      <template #right>
        <VxGlass
          v-if="canManage && section === 'home'"
          tag="button"
          type="button"
          class="vx-top-circle vx-tap"
          :radius="23"
          aria-label="打开消息测试与回复日志"
          @click="goSection('testlog')"
        >
          <svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z" />
            <polyline points="14 2 14 8 20 8" />
            <line x1="16" y1="13" x2="8" y2="13" />
            <line x1="16" y1="17" x2="8" y2="17" />
          </svg>
        </VxGlass>
        <VxGlass
          v-else-if="canManage && canEdit && section === 'rules'"
          tag="button"
          type="button"
          class="vx-top-circle vx-tap"
          :radius="23"
          aria-label="新增关键词分组"
          @click="openKwSheet()"
        >
          <VxIcon name="plus" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 无权限保护态 -->
    <VxStateView
      v-if="!canManage"
      icon="home"
      :icon-size="112"
      title="仅管理员可访问"
      desc="全局机器人控制页仅对 AI 管理员与超级管理员开放"
      primary-label="返回系统设置"
      @primary="router.replace({ path: '/me', query: { tab: 'settings' } })"
    />

    <!-- 视图 1：主控台 -->
    <template v-else-if="section === 'home'">
      <section class="vx-card-hero vx-gb-hero">
        <div class="vx-gb-hero__top">
          <div class="vx-gb-avatar" aria-hidden="true">
            <img v-if="resolvedAvatar" :src="resolvedAvatar" alt="" />
            <svg v-else width="26" height="26" viewBox="0 0 36 36" fill="none">
              <rect x="6" y="8" width="24" height="20" rx="8" stroke="currentColor" stroke-width="2.2" />
              <circle cx="14" cy="18" r="2.3" fill="currentColor" />
              <circle cx="22" cy="18" r="2.3" fill="currentColor" />
              <path d="M18 4v4" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" />
            </svg>
          </div>
          <div class="vx-gb-hero__meta">
            <div class="vx-gb-hero__name">
              <strong>{{ config.botName || '云小助' }}</strong>
              <span class="vx-gb-pill" :class="masterEnabled ? 'is-on' : 'is-off'">
                {{ masterEnabled ? '运行中' : '已暂停' }}
              </span>
            </div>
            <code>@{{ config.botUserName || 'lxq_global_bot' }}</code>
          </div>
          <VxSwitch
            label="全局机器人总开关"
            :disabled="!canEdit || saving"
            :model-value="masterEnabled"
            @update:model-value="toggleMaster"
          />
        </div>

        <div class="vx-gb-stats">
          <div class="vx-gb-stat">
            <strong>{{ coveredGroups }}</strong>
            <span>覆盖群聊</span>
          </div>
          <div class="vx-gb-stat">
            <strong>{{ stats.todayReplies || 0 }}</strong>
            <span>今日接话</span>
          </div>
          <div class="vx-gb-stat">
            <strong>{{ policy.groupCooldownSeconds === 0 ? '无限制' : `${policy.groupCooldownSeconds}s` }}</strong>
            <span>单群冷却</span>
          </div>
        </div>
      </section>

      <!-- 接话意愿模式 -->
      <section class="vx-card vx-gb-card">
        <div class="vx-gb-card__head">
          <h2>接话意愿模式</h2>
          <span>回复详略自适应</span>
        </div>
        <div class="vx-gb-modes">
          <button
            v-for="mode in MODES"
            :key="mode.id"
            type="button"
            class="vx-gb-mode vx-tap"
            :class="{ 'is-active': policy.triggerMode === mode.id }"
            :disabled="!canEdit"
            @click="policy.triggerMode = mode.id"
          >
            <div class="vx-gb-mode__copy">
              <strong>{{ mode.title }}</strong>
              <span>{{ mode.desc }}</span>
            </div>
            <span class="vx-check-dot" :class="{ 'is-checked': policy.triggerMode === mode.id }">
              <VxIcon v-if="policy.triggerMode === mode.id" name="check" :size="14" />
            </span>
          </button>
        </div>
      </section>

      <!-- 核心策略开关 -->
      <section class="vx-card vx-gb-list-card">
        <div class="vx-gb-row">
          <div class="vx-gb-row__copy">
            <strong>默认覆盖全部群</strong>
            <span>新群自动接入，敏感群可单独禁用或降频</span>
          </div>
          <VxSwitch label="默认覆盖全部群" :disabled="!canEdit" v-model="policy.coverAllGroups" />
        </div>
        <div class="vx-gb-row">
          <div class="vx-gb-row__copy">
            <strong>AI 话题允许主动发表观点</strong>
            <span>未提问但提及 AI 时也可按语境补充观点</span>
          </div>
          <VxSwitch label="AI 话题允许主动发表观点" :disabled="!canEdit" v-model="policy.allowAiOpinion" />
        </div>
        <div class="vx-gb-row">
          <div class="vx-gb-row__copy">
            <strong>主动总结群聊</strong>
            <span>默认关闭，仅在被明确请求时总结</span>
          </div>
          <VxSwitch label="主动总结群聊" :disabled="!canEdit" v-model="policy.autoSummaryEnabled" />
        </div>
        <div class="vx-gb-row">
          <div class="vx-gb-row__copy">
            <strong>风格记忆与模仿</strong>
            <span>按每位成员的说话习惯自然交流</span>
          </div>
          <VxSwitch label="风格记忆与模仿" :disabled="!canEdit" v-model="styleMirrorEnabled" />
        </div>
      </section>

      <!-- 二级页面入口 -->
      <section class="vx-card vx-gb-list-card">
        <button type="button" class="vx-gb-nav-row vx-tap" @click="goSection('rules')">
          <div class="vx-gb-row__copy">
            <strong>关键词库与群级例外</strong>
            <span>{{ keywordGroups.length }} 组词 · {{ stats.disabledGroups || 0 }} 禁用群 · {{ stats.throttledGroups || 0 }} 降频群</span>
          </div>
          <VxIcon name="chevron-right" :size="18" />
        </button>
        <button type="button" class="vx-gb-nav-row vx-tap" @click="goSection('rules')">
          <div class="vx-gb-row__copy">
            <strong>频控与免打扰时段</strong>
            <span>{{ rateSummaryText }}</span>
          </div>
          <VxIcon name="chevron-right" :size="18" />
        </button>
        <button type="button" class="vx-gb-nav-row vx-tap" @click="goSection('testlog')">
          <div class="vx-gb-row__copy">
            <strong>消息测试与回复日志</strong>
            <span>模拟触发判定 · 仅保存实际回复与变更</span>
          </div>
          <VxIcon name="chevron-right" :size="18" />
        </button>
      </section>

      <div v-if="canEdit" class="vx-gb-save-bar">
        <button type="button" class="vx-btn-solid vx-gb-save-btn" :disabled="saving" @click="saveHomePolicy">
          {{ saving ? '正在同步全群…' : '保存并同步全群' }}
        </button>
      </div>
    </template>

    <!-- 视图 2：关键词、频控（含无限制）与群级例外 -->
    <template v-else-if="section === 'rules'">
      <section class="vx-card vx-gb-card">
        <div class="vx-gb-rate-block">
          <div class="vx-gb-card__head">
            <h2>单群冷却时间</h2>
            <span>{{ policy.groupCooldownSeconds === 0 ? '已关闭冷却限制' : '防刷屏保护' }}</span>
          </div>
          <div class="vx-gb-pill-grid is-5">
            <button
              v-for="opt in COOLDOWN_OPTS"
              :key="opt.value"
              type="button"
              class="vx-gb-opt vx-tap"
              :class="{ 'is-active': policy.groupCooldownSeconds === opt.value }"
              :disabled="!canEdit"
              @click="policy.groupCooldownSeconds = opt.value"
            >
              {{ opt.label }}
            </button>
          </div>
        </div>

        <div class="vx-gb-rate-block">
          <div class="vx-gb-card__head">
            <h2>单群 10 分钟最大回复</h2>
            <span>{{ policy.groupWindowMaxReplies === 0 ? '不限回复次数' : '直 @ 也受上限保护' }}</span>
          </div>
          <div class="vx-gb-pill-grid is-4">
            <button
              v-for="opt in CAP_OPTS"
              :key="opt.value"
              type="button"
              class="vx-gb-opt vx-tap"
              :class="{ 'is-active': policy.groupWindowMaxReplies === opt.value }"
              :disabled="!canEdit"
              @click="policy.groupWindowMaxReplies = opt.value"
            >
              {{ opt.label }}
            </button>
          </div>
        </div>

        <div class="vx-gb-row vx-gb-row--top">
          <div class="vx-gb-row__copy">
            <strong>免打扰时段 {{ policy.quietHoursStart }} – {{ policy.quietHoursEnd }}</strong>
            <span>暂停主动接话，直接 @机器人 仍响应</span>
          </div>
          <VxSwitch label="免打扰时段" :disabled="!canEdit" v-model="policy.quietHoursEnabled" />
        </div>

        <button v-if="canEdit" type="button" class="vx-btn-solid vx-gb-inline-btn" :disabled="saving" @click="saveRulesPolicy">
          {{ saving ? '保存中…' : '保存频控与免打扰' }}
        </button>
      </section>

      <!-- 关键词分组 -->
      <section class="vx-card vx-gb-card">
        <div class="vx-gb-card__head">
          <h2>关键词分组库</h2>
          <span>中英同义词自动匹配</span>
        </div>
        <div class="vx-gb-kw-list">
          <div v-for="grp in keywordGroups" :key="grp.id" class="vx-gb-kw-box">
            <div class="vx-gb-kw-head">
              <div class="vx-gb-kw-meta" @click="canEdit && openKwSheet(grp)">
                <strong>{{ grp.groupName }}</strong>
                <span>{{ policyLabel(grp.responsePolicy) }}</span>
              </div>
              <VxSwitch
                :label="grp.groupName"
                :disabled="!canEdit"
                :model-value="grp.enabled"
                @update:model-value="(val) => toggleKeywordGroup(grp, val)"
              />
            </div>
            <div class="vx-gb-chips">
              <span v-for="w in grp.keywords" :key="w" class="vx-gb-kw-chip">{{ w }}</span>
            </div>
          </div>
        </div>
      </section>

      <!-- 群级例外 -->
      <section class="vx-card vx-gb-card">
        <div class="vx-gb-card__head">
          <h2>群级例外与禁用名单</h2>
          <span class="is-ok">覆盖 {{ coveredGroups }} / {{ stats.totalGroups || 0 }} 群</span>
        </div>
        <div v-if="groupOverrides.length" class="vx-gb-ov-list">
          <div v-for="item in groupOverrides" :key="item.groupId" class="vx-gb-ov-row">
            <div class="vx-gb-row__copy">
              <strong>{{ item.groupName }}</strong>
              <span>{{ item.overrideMode === 'disabled' ? '已禁用机器人' : '单独降频：仅响应直接 @提及' }}</span>
            </div>
            <button v-if="canEdit" type="button" class="vx-btn-text vx-gb-rm" @click="removeOverride(item)">移除</button>
          </div>
        </div>
        <p v-else class="vx-caption" style="margin: 0;">当前无例外群，全站活跃群均跟随全局策略。</p>

        <button v-if="canEdit" type="button" class="vx-btn-soft lg vx-tap" style="width: 100%;" @click="openOverrideSheet">
          + 添加禁用或降频群
        </button>
      </section>
    </template>

    <!-- 视图 3：消息模拟测试与日志 -->
    <template v-else>
      <div class="vx-gb-seg" role="tablist" aria-label="测试与日志切换">
        <button type="button" role="tab" :class="{ 'is-active': logTab === 'test' }" @click="logTab = 'test'">消息测试</button>
        <button type="button" role="tab" :class="{ 'is-active': logTab === 'reply' }" @click="switchLogTab('reply')">实际回复</button>
        <button type="button" role="tab" :class="{ 'is-active': logTab === 'config' }" @click="switchLogTab('config')">变更日志</button>
      </div>

      <!-- 消息模拟测试 -->
      <template v-if="logTab === 'test'">
        <section class="vx-card vx-gb-card">
          <div class="vx-gb-card__head">
            <h2>输入测试群聊消息</h2>
            <span>不发真实群 · 不写日志</span>
          </div>
          <div class="vx-gb-preset-row">
            <button
              v-for="s in SIM_SAMPLES"
              :key="s.label"
              type="button"
              class="vx-gb-preset vx-tap"
              :class="{ 'is-active': simMessage === s.msg }"
              @click="pickSim(s)"
            >
              {{ s.label }}
            </button>
          </div>
          <textarea
            v-model="simMessage"
            rows="3"
            class="vx-field vx-gb-textarea"
            placeholder="输入群聊消息测试是否触发回复…"
          />
          <button type="button" class="vx-btn-solid vx-gb-inline-btn" :disabled="simLoading" @click="runSimulate">
            {{ simLoading ? '判定中…' : '测试判断' }}
          </button>
        </section>

        <section v-if="simResult" class="vx-card vx-gb-card">
          <div class="vx-gb-card__head">
            <span class="vx-gb-pill" :class="simResult.shouldReply ? 'is-on' : 'is-neutral'">
              {{ simResult.verdictLabel }}
            </span>
            <span>置信度 {{ simResult.confidence }}%</span>
          </div>
          <div class="vx-gb-sim-grid">
            <div class="vx-gb-sim-cell">
              <small>命中条件</small>
              <strong>{{ (simResult.matchedKeywords || []).join(' · ') || '无命中词' }}</strong>
            </div>
            <div class="vx-gb-sim-cell">
              <small>限流检查</small>
              <strong>{{ simResult.rateLimitNote }}</strong>
            </div>
          </div>
          <p class="vx-callout" style="margin: 0; color: var(--sub);">{{ simResult.reason }}</p>
          <div v-if="simResult.shouldReply && simResult.predictedReply" class="vx-gb-reply-preview">
            <small>{{ config.botName || '小爱同学' }} · 预计回复预览</small>
            <p>{{ simResult.predictedReply }}</p>
          </div>
        </section>
      </template>

      <!-- 实际回复 / 配置变更列表 -->
      <template v-else>
        <div class="vx-gb-info-banner">
          {{ logTab === 'reply' ? '仅保存机器人实际发出的回复记录，未触发的静默消息不落库。' : '记录 AI 管理员与超级管理员对全局机器人的配置变更。' }}
        </div>
        <div v-if="logs.length" class="vx-gb-log-list">
          <article v-for="item in logs" :key="item.id" class="vx-card vx-gb-log-card">
            <div class="vx-gb-log-top">
              <strong>{{ item.groupName || '全站全局策略' }}</strong>
              <span>{{ item.createTime }}</span>
            </div>
            <div class="vx-gb-log-tags">
              <span class="vx-gb-tag">{{ triggerLabel(item.triggerType) }}</span>
              <span v-if="item.matchedKeywords" class="vx-gb-tag is-soft">{{ item.matchedKeywords }}</span>
            </div>
            <p class="vx-gb-log-text">{{ item.triggerExcerpt }}</p>
            <div v-if="item.replyExcerpt" class="vx-gb-log-reply">{{ item.replyExcerpt }}</div>
            <div v-if="item.logType === 'reply' && canEdit" class="vx-gb-fb-row">
              <button
                type="button"
                class="vx-gb-fb-btn"
                :class="{ 'is-ok': item.feedback === 'helpful' }"
                @click="toggleFeedback(item, 'helpful')"
              >
                有帮助
              </button>
              <button
                type="button"
                class="vx-gb-fb-btn"
                :class="{ 'is-warn': item.feedback === 'unwanted' }"
                @click="toggleFeedback(item, 'unwanted')"
              >
                不应回复
              </button>
            </div>
          </article>
        </div>
        <VxStateView
          v-else
          icon="chat"
          :icon-size="96"
          title="暂无记录"
          :desc="logTab === 'reply' ? '机器人发出实际回复后会在这里展示' : '管理员保存配置后会自动记录变更'"
        />
      </template>
    </template>

    <!-- 底部抽屉：新增 / 编辑关键词分组 -->
    <VxSheet :open="kwSheetOpen" :title="kwForm.id ? '编辑关键词分组' : '新建关键词分组'" @close="kwSheetOpen = false">
      <div class="vx-gb-sheet-form">
        <input v-model="kwForm.groupName" class="vx-field vx-gb-input" placeholder="词组名称，例如：内部项目词" maxlength="60" />
        <select v-model="kwForm.responsePolicy" class="vx-field vx-gb-input">
          <option value="opinion">策略：允许主动发表观点</option>
          <option value="question_or_discuss">策略：提问或讨论时接话</option>
          <option value="high_priority">策略：高优先级提醒</option>
          <option value="direct_judge">策略：直接进入主动判断</option>
        </select>
        <textarea
          v-model="kwForm.keywordsText"
          rows="3"
          class="vx-field vx-gb-textarea"
          placeholder="关键词与中英同义词，用逗号分隔"
        />
        <button type="button" class="vx-btn-solid vx-gb-inline-btn" :disabled="sheetBusy" @click="submitKwSheet">
          {{ sheetBusy ? '保存中…' : '保存词组' }}
        </button>
      </div>
    </VxSheet>

    <!-- 底部抽屉：添加禁用或降频群 -->
    <VxSheet :open="ovSheetOpen" title="添加禁用或降频群" @close="ovSheetOpen = false">
      <div class="vx-gb-sheet-form">
        <input
          v-model="groupSearchKey"
          class="vx-field vx-gb-input"
          placeholder="输入群名称搜索"
          @input="loadCandidateGroups"
        />
        <div class="vx-gb-pill-grid is-2">
          <button
            type="button"
            class="vx-gb-opt"
            :class="{ 'is-active': ovMode === 'explicit_only' }"
            @click="ovMode = 'explicit_only'"
          >
            降频（仅直@）
          </button>
          <button
            type="button"
            class="vx-gb-opt"
            :class="{ 'is-active': ovMode === 'disabled' }"
            @click="ovMode = 'disabled'"
          >
            加入禁用名单
          </button>
        </div>
        <div class="vx-gb-cand-list">
          <button
            v-for="g in candidateGroups"
            :key="g.groupId"
            type="button"
            class="vx-gb-cand-row vx-tap"
            @click="addOverride(g)"
          >
            <strong>{{ g.groupName }}</strong>
            <span>{{ g.memberCount }} 人</span>
          </button>
        </div>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'
import {
  createAppKeywordGroup,
  deleteAppGroupOverride,
  fetchAppBotLogs,
  fetchAppGlobalBotConfig,
  fetchAppGroupOverrides,
  fetchAppKeywordGroups,
  markAppBotLogFeedback,
  saveAppGlobalBotConfig,
  saveAppGlobalBotFeatures,
  saveAppGroupOverride,
  searchAppCandidateGroups,
  simulateAppBotTrigger,
  updateAppKeywordGroup
} from '@/screen/entities/im/globalBotApi'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSwitch from '../components/VxSwitch.vue'
import VxSheet from '../components/VxSheet.vue'
import VxStateView from '../components/VxStateView.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const canManage = computed(() => auth.isLoggedIn && auth.canManageGlobalBot)
const canEdit = computed(() => auth.isLoggedIn && auth.canEditGlobalBot)

const section = computed(() => {
  const s = String(route.query.section || 'home')
  return ['home', 'rules', 'testlog'].includes(s) ? s : 'home'
})

const topTitle = computed(() => ({
  home: '全局机器人',
  rules: '触发词与频控',
  testlog: '测试与日志'
}[section.value] || '全局机器人'))

const topSubtitle = computed(() => {
  if (section.value !== 'home') return ''
  return `${auth.isSuperAdmin ? '超级管理员' : 'AI 管理员'} · 全部群`
})

const MODES = [
  { id: 'explicit', title: '仅明确调用', desc: '仅处理直接 @提及 与回复机器人消息' },
  { id: 'ai_proactive', title: '调用 + AI 话题主动判断', desc: '提到 AI 话题时按语境判断是否接话' },
  { id: 'active', title: '高活跃参与讨论', desc: '更积极参与群内相关技术与业务讨论' }
]

const COOLDOWN_OPTS = [
  { value: 0, label: '无限制' },
  { value: 15, label: '15秒' },
  { value: 30, label: '30秒' },
  { value: 60, label: '60秒' },
  { value: 120, label: '120秒' }
]

const CAP_OPTS = [
  { value: 0, label: '无限制' },
  { value: 3, label: '最多 3 次' },
  { value: 5, label: '最多 5 次' },
  { value: 8, label: '最多 8 次' }
]

const SIM_SAMPLES = [
  { label: '聊 RAG', msg: '最近大家都在聊 AI，但我还没想好项目先从 RAG 还是 Agent 开始。', mentioned: false },
  { label: '看 AI 新闻', msg: '今天刷了一圈 AI 新闻，多模态最近升级太快了。', mentioned: false },
  { label: '闲聊外卖', msg: '中午大家准备点哪家外卖？', mentioned: false },
  { label: '@小爱总结', msg: '@小爱同学 帮我总结下刚才讨论的三条结论。', mentioned: true }
]

const config = ref({})
const stats = reactive({ totalGroups: 0, disabledGroups: 0, throttledGroups: 0, todayReplies: 0 })
const masterEnabled = ref(true)
const styleMirrorEnabled = ref(true)
const saving = ref(false)
const keywordGroups = ref([])
const groupOverrides = ref([])

const policy = reactive({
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
  quietHoursEnd: '07:00'
})

const resolvedAvatar = computed(() => resolveAvatarUrl(config.value?.botAvatar || ''))
const coveredGroups = computed(() => {
  const total = Number(stats.totalGroups || 0)
  const disabled = Number(stats.disabledGroups || 0)
  return policy.coverAllGroups ? Math.max(0, total - disabled) : 0
})

const rateSummaryText = computed(() => {
  const cd = policy.groupCooldownSeconds === 0 ? '冷却无限制' : `${policy.groupCooldownSeconds}s 冷却`
  const cap = policy.groupWindowMaxReplies === 0 ? '次数无限制' : `10 分钟 ≤ ${policy.groupWindowMaxReplies} 次`
  const q = policy.quietHoursEnabled ? `${policy.quietHoursStart}–${policy.quietHoursEnd}` : '免打扰关'
  return `${cd} · ${cap} · ${q}`
})

function policyLabel(p) {
  return {
    opinion: '策略：允许主动发表观点',
    question_or_discuss: '策略：提问或讨论时接话',
    high_priority: '策略：高优先级提醒',
    direct_judge: '策略：直接进入主动判断'
  }[p] || '策略：提问或讨论时接话'
}

function triggerLabel(t) {
  return {
    mention: '直接 @提及',
    reply_to_bot: '回复机器人',
    ai_proactive: 'AI 话题主动接话',
    risk_alert: '风险提醒',
    config_update: '配置变更'
  }[t] || '实际回复'
}

function goSection(next) {
  router.push({ path: '/me', query: { tab: 'global-bot', section: next } })
  if (next === 'testlog') {
    if (!simResult.value) runSimulate()
    switchLogTab(logTab.value)
  }
}

function handleBack() {
  if (section.value !== 'home') {
    router.replace({ path: '/me', query: { tab: 'global-bot' } })
  } else {
    router.replace({ path: '/me', query: { tab: 'settings' } })
  }
}

function applyConfig(data) {
  if (!data) return
  config.value = data
  Object.assign(stats, data.stats || {})
  masterEnabled.value = data.features?.['feature.global_bot.enabled'] !== false
  styleMirrorEnabled.value = data.features?.['feature.global_bot.style_mirror.enabled'] !== false
  policy.triggerMode = data.triggerMode || 'ai_proactive'
  policy.coverAllGroups = data.coverAllGroups !== false
  policy.allowAiOpinion = data.allowAiOpinion !== false
  policy.replyToBotEnabled = data.replyToBotEnabled !== false
  policy.autoSummaryEnabled = Boolean(data.autoSummaryEnabled)
  policy.replyStyleMode = data.replyStyleMode || 'adaptive'
  policy.groupCooldownSeconds = Number(data.groupCooldownSeconds ?? 30)
  policy.groupWindowMaxReplies = Number(data.groupWindowMaxReplies ?? 5)
  policy.quietHoursEnabled = data.quietHoursEnabled !== false
  policy.quietHoursStart = data.quietHoursStart || '23:00'
  policy.quietHoursEnd = data.quietHoursEnd || '07:00'
}

async function loadAll() {
  if (!canManage.value) return
  try {
    const [cfg, kws, ovs] = await Promise.all([
      fetchAppGlobalBotConfig(),
      fetchAppKeywordGroups().catch(() => []),
      fetchAppGroupOverrides().catch(() => [])
    ])
    applyConfig(cfg)
    keywordGroups.value = kws || []
    groupOverrides.value = ovs || []
  } catch (err) {
    feedback.error(err?.message || '读取全局机器人设置失败')
  }
}

async function toggleMaster(next) {
  masterEnabled.value = next
  saving.value = true
  try {
    const updated = await saveAppGlobalBotFeatures({ 'feature.global_bot.enabled': next })
    applyConfig(updated)
    feedback.success(next ? '全局机器人已开启' : '全局机器人已暂停')
  } catch (err) {
    masterEnabled.value = !next
    feedback.error(err?.message || '切换状态失败')
  } finally {
    saving.value = false
  }
}

async function saveHomePolicy() {
  saving.value = true
  try {
    const [updated] = await Promise.all([
      saveAppGlobalBotConfig({ ...policy }),
      saveAppGlobalBotFeatures({
        'feature.global_bot.enabled': masterEnabled.value,
        'feature.global_bot.style_mirror.enabled': styleMirrorEnabled.value
      })
    ])
    applyConfig(updated)
    feedback.success('已保存并同步至全部群聊')
  } catch (err) {
    feedback.error(err?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function saveRulesPolicy() {
  saving.value = true
  try {
    const updated = await saveAppGlobalBotConfig({
      groupCooldownSeconds: policy.groupCooldownSeconds,
      groupWindowMaxReplies: policy.groupWindowMaxReplies,
      quietHoursEnabled: policy.quietHoursEnabled,
      quietHoursStart: policy.quietHoursStart,
      quietHoursEnd: policy.quietHoursEnd
    })
    applyConfig(updated)
    feedback.success('频控与免打扰设置已生效')
  } catch (err) {
    feedback.error(err?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function toggleKeywordGroup(grp, enabled) {
  try {
    await updateAppKeywordGroup(grp.id, { enabled })
    grp.enabled = enabled
    feedback.success(enabled ? `已启用「${grp.groupName}」` : `已停用「${grp.groupName}」`)
  } catch (err) {
    feedback.error(err?.message || '更新失败')
  }
}

// 关键词抽屉
const kwSheetOpen = ref(false)
const sheetBusy = ref(false)
const kwForm = reactive({ id: null, groupName: '', responsePolicy: 'question_or_discuss', keywordsText: '' })

function openKwSheet(grp) {
  kwForm.id = grp?.id || null
  kwForm.groupName = grp?.groupName || ''
  kwForm.responsePolicy = grp?.responsePolicy || 'question_or_discuss'
  kwForm.keywordsText = grp?.keywords ? grp.keywords.join(', ') : ''
  kwSheetOpen.value = true
}

async function submitKwSheet() {
  const words = kwForm.keywordsText.split(/[,，、\n]/).map((s) => s.trim()).filter(Boolean)
  if (!kwForm.groupName.trim() || !words.length) {
    feedback.warning('请填写词组名称和至少一个关键词')
    return
  }
  sheetBusy.value = true
  try {
    if (kwForm.id) {
      await updateAppKeywordGroup(kwForm.id, {
        groupName: kwForm.groupName.trim(),
        responsePolicy: kwForm.responsePolicy,
        keywords: words
      })
    } else {
      await createAppKeywordGroup({
        groupName: kwForm.groupName.trim(),
        responsePolicy: kwForm.responsePolicy,
        keywords: words,
        enabled: true
      })
    }
    kwSheetOpen.value = false
    keywordGroups.value = (await fetchAppKeywordGroups()) || []
    feedback.success('关键词组已保存')
  } catch (err) {
    feedback.error(err?.message || '保存词组失败')
  } finally {
    sheetBusy.value = false
  }
}

// 群级例外抽屉
const ovSheetOpen = ref(false)
const groupSearchKey = ref('')
const ovMode = ref('explicit_only')
const candidateGroups = ref([])

async function loadCandidateGroups() {
  try {
    candidateGroups.value = (await searchAppCandidateGroups(groupSearchKey.value)) || []
  } catch {
    candidateGroups.value = []
  }
}

function openOverrideSheet() {
  groupSearchKey.value = ''
  ovMode.value = 'explicit_only'
  ovSheetOpen.value = true
  loadCandidateGroups()
}

async function addOverride(group) {
  try {
    await saveAppGroupOverride({ groupId: group.groupId, overrideMode: ovMode.value, remark: '' })
    ovSheetOpen.value = false
    await loadAll()
    feedback.success(`已设置「${group.groupName}」`)
  } catch (err) {
    feedback.error(err?.message || '设置群例外失败')
  }
}

async function removeOverride(item) {
  try {
    await deleteAppGroupOverride(item.groupId)
    await loadAll()
    feedback.success(`已移除「${item.groupName}」例外`)
  } catch (err) {
    feedback.error(err?.message || '移除失败')
  }
}

// 测试与日志
const logTab = ref('test')
const simMessage = ref(SIM_SAMPLES[0].msg)
const simMentioned = ref(false)
const simLoading = ref(false)
const simResult = ref(null)
const logs = ref([])

function pickSim(s) {
  simMessage.value = s.msg
  simMentioned.value = s.mentioned
  runSimulate()
}

async function runSimulate() {
  if (!simMessage.value.trim()) return
  simLoading.value = true
  try {
    simResult.value = await simulateAppBotTrigger({
      message: simMessage.value.trim(),
      mentioned: simMentioned.value,
      triggerMode: policy.triggerMode,
      allowAiOpinion: policy.allowAiOpinion,
      autoSummaryEnabled: policy.autoSummaryEnabled,
      groupCooldownSeconds: policy.groupCooldownSeconds,
      groupWindowMaxReplies: policy.groupWindowMaxReplies
    })
  } catch (err) {
    feedback.error(err?.message || '模拟判定失败')
  } finally {
    simLoading.value = false
  }
}

async function switchLogTab(tab) {
  logTab.value = tab
  try {
    const page = await fetchAppBotLogs({ logType: tab, pageNum: 1, pageSize: 20 })
    logs.value = page?.records || []
  } catch {
    logs.value = []
  }
}

async function toggleFeedback(item, next) {
  const val = item.feedback === next ? '' : next
  try {
    await markAppBotLogFeedback(item.id, val)
    item.feedback = val
    feedback.success('反馈已记录')
  } catch (err) {
    feedback.error(err?.message || '更新反馈失败')
  }
}

onMounted(async () => {
  if (auth.isLoggedIn && !auth.userInfo) {
    await auth.fetchUser().catch(() => {})
  }
  await loadAll()
  if (canManage.value && section.value === 'testlog') {
    runSimulate()
    switchLogTab(logTab.value)
  }
})
</script>

<style scoped>
.vx-gbot-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding-bottom: 104px;
}

.vx-gb-hero {
  padding: 18px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-gb-hero__top {
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-gb-avatar {
  width: 50px;
  height: 50px;
  border-radius: 18px;
  overflow: hidden;
  background: linear-gradient(145deg, var(--a1, #5cabfd), var(--solid, #1e6fe8));
  color: var(--solidT, #ffffff);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-gb-avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.vx-gb-hero__meta {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.vx-gb-hero__name {
  display: flex;
  align-items: center;
  gap: 7px;
}

.vx-gb-hero__name strong {
  font-size: 17px;
  font-weight: 700;
  color: var(--ink);
}

.vx-gb-hero__meta code {
  font-family: var(--vx-mono);
  font-size: 12px;
  color: var(--sub);
}

.vx-gb-pill {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 9px;
  border-radius: 999px;
}

.vx-gb-pill.is-on {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 14%, var(--card));
}

.vx-gb-pill.is-off {
  color: var(--err);
  background: color-mix(in srgb, var(--err) 12%, var(--card));
}

.vx-gb-pill.is-neutral {
  color: var(--sub);
  background: var(--fill);
}

.vx-gb-stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.vx-gb-stat {
  background: var(--fill);
  border-radius: 16px;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-gb-stat strong {
  font-size: 18px;
  font-weight: 700;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.vx-gb-stat span {
  font-size: 11px;
  color: var(--sub);
}

.vx-gb-card {
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-gb-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vx-gb-card__head h2 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--ink);
}

.vx-gb-card__head span {
  font-size: 12px;
  color: var(--sub);
}

.vx-gb-card__head span.is-ok {
  color: var(--ok, #18a957);
  font-weight: 600;
}

.vx-gb-modes {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-gb-mode {
  width: 100%;
  min-height: 54px;
  padding: 10px 12px;
  border-radius: 18px;
  background: var(--fill);
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-gb-mode.is-active {
  background: var(--btn);
}

.vx-gb-mode__copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-gb-mode__copy strong {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
}

.vx-gb-mode.is-active .vx-gb-mode__copy strong {
  color: var(--btnT);
}

.vx-gb-mode__copy span {
  font-size: 12px;
  color: var(--sub);
}

.vx-gb-list-card {
  padding: 6px 16px;
  display: flex;
  flex-direction: column;
}

.vx-gb-row,
.vx-gb-nav-row {
  width: 100%;
  min-height: 60px;
  padding: 8px 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  text-align: left;
}

.vx-gb-row + .vx-gb-row,
.vx-gb-nav-row + .vx-gb-nav-row,
.vx-gb-row--top {
  border-top: 1px solid color-mix(in srgb, var(--ink) 7%, transparent);
}

.vx-gb-row__copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-gb-row__copy strong {
  font-size: 15px;
  font-weight: 500;
  color: var(--ink);
}

.vx-gb-row__copy span {
  font-size: 12px;
  color: var(--sub);
}

.vx-gb-save-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 25;
  padding: 12px 16px calc(16px + var(--vx-safe-bottom));
  background: linear-gradient(rgba(var(--bg0), 0), rgba(var(--bg0), 0.94) 35%);
}

.vx-gb-save-btn,
.vx-gb-inline-btn {
  width: 100%;
}

.vx-gb-rate-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-gb-pill-grid {
  display: grid;
  gap: 6px;
}

.vx-gb-pill-grid.is-5 { grid-template-columns: repeat(5, minmax(0, 1fr)); }
.vx-gb-pill-grid.is-4 { grid-template-columns: repeat(4, minmax(0, 1fr)); }
.vx-gb-pill-grid.is-2 { grid-template-columns: repeat(2, minmax(0, 1fr)); }

.vx-gb-opt {
  min-height: 44px;
  padding: 0 2px;
  border-radius: 16px;
  background: var(--fill);
  color: var(--ink);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.vx-gb-opt.is-active {
  background: var(--solid);
  color: var(--solidT);
}

.vx-gb-kw-list,
.vx-gb-ov-list,
.vx-gb-log-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-gb-kw-box {
  background: var(--fill);
  border-radius: 18px;
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-gb-kw-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vx-gb-kw-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
  cursor: pointer;
}

.vx-gb-kw-meta strong {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
}

.vx-gb-kw-meta span {
  font-size: 11px;
  font-weight: 600;
  color: var(--btnT);
}

.vx-gb-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.vx-gb-kw-chip {
  font-size: 12px;
  color: var(--ink);
  background: var(--card);
  padding: 4px 10px;
  border-radius: 10px;
}

.vx-gb-ov-row {
  background: var(--fill);
  border-radius: 16px;
  padding: 12px 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.vx-gb-rm {
  color: var(--err);
  font-size: 13px;
}

.vx-gb-seg {
  background: var(--fill);
  border-radius: 22px;
  padding: 4px;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 4px;
}

.vx-gb-seg button {
  min-height: 40px;
  border-radius: 18px;
  font-size: 13px;
  font-weight: 600;
  color: var(--sub);
}

.vx-gb-seg button.is-active {
  background: var(--card);
  color: var(--btnT);
  box-shadow: var(--vx-sh-card);
}

.vx-gb-preset-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.vx-gb-preset {
  min-height: 36px;
  padding: 0 12px;
  border-radius: 18px;
  background: var(--fill);
  color: var(--ink);
  font-size: 12px;
  font-weight: 600;
}

.vx-gb-preset.is-active {
  background: var(--solid);
  color: var(--solidT);
}

.vx-gb-textarea {
  padding: 12px 14px;
  background: var(--fill);
  box-shadow: none;
  border-radius: 18px;
  min-height: 82px;
  resize: vertical;
}

.vx-gb-input {
  padding: 0 14px;
  min-height: 48px;
  background: var(--fill);
  box-shadow: none;
  border-radius: 16px;
}

.vx-gb-sim-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.vx-gb-sim-cell {
  background: var(--fill);
  border-radius: 14px;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.vx-gb-sim-cell small {
  font-size: 11px;
  color: var(--sub);
}

.vx-gb-sim-cell strong {
  font-size: 13px;
  color: var(--ink);
}

.vx-gb-reply-preview {
  background: var(--btn);
  border-radius: 18px;
  padding: 12px 14px;
}

.vx-gb-reply-preview small {
  font-size: 11px;
  font-weight: 600;
  color: var(--btnT);
}

.vx-gb-reply-preview p {
  margin: 4px 0 0;
  font-size: 13px;
  line-height: 1.55;
  color: var(--ink);
}

.vx-gb-info-banner {
  background: var(--fill);
  border-radius: 16px;
  padding: 10px 14px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--sub);
}

.vx-gb-log-card {
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-gb-log-top {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--sub);
}

.vx-gb-log-top strong {
  color: var(--ink);
}

.vx-gb-log-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.vx-gb-tag {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 9px;
  border-radius: 999px;
  background: var(--btn);
  color: var(--btnT);
}

.vx-gb-tag.is-soft {
  background: var(--fill);
  color: var(--sub);
}

.vx-gb-log-text {
  margin: 0;
  font-size: 13px;
  line-height: 1.5;
  color: var(--ink);
}

.vx-gb-log-reply {
  background: var(--fill);
  border-radius: 12px;
  padding: 9px 12px;
  font-size: 12px;
  line-height: 1.55;
  color: var(--ink);
}

.vx-gb-fb-row {
  display: flex;
  gap: 8px;
}

.vx-gb-fb-btn {
  min-height: 32px;
  padding: 0 12px;
  border-radius: 999px;
  background: var(--fill);
  color: var(--sub);
  font-size: 12px;
  font-weight: 600;
}

.vx-gb-fb-btn.is-ok {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 16%, var(--card));
}

.vx-gb-fb-btn.is-warn {
  color: #9a520a;
  background: color-mix(in srgb, #d97706 16%, var(--card));
}

.vx-gb-sheet-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-gb-cand-list {
  max-height: 220px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-gb-cand-row {
  min-height: 46px;
  padding: 8px 12px;
  border-radius: 14px;
  background: var(--fill);
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 14px;
  color: var(--ink);
}

.vx-gb-cand-row span {
  font-size: 12px;
  color: var(--sub);
}
</style>
