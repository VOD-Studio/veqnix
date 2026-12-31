<template>
  <section
    class="agent-card"
    :class="`is-${status.toLowerCase()}`"
    aria-label="AI 操作预览"
    :aria-busy="busy"
  >
    <header class="agent-card__header">
      <span class="agent-card__icon"><AppIcon v-if="appPhone" :name="statusGlyph" /><i v-else :class="statusIcon" aria-hidden="true"></i></span>
      <div>
        <span class="agent-card__eyebrow" role="status">{{ statusLabel }}</span>
        <h3>{{ action.title || '待确认的数据修改' }}</h3>
      </div>
      <span v-if="status === 'PENDING' && expiresAt" class="agent-card__countdown">{{ countdownText }}</span>
    </header>

    <dl v-if="domain" class="agent-card__scope">
      <div><dt>对象</dt><dd>{{ target }}</dd></div>
      <div><dt>影响</dt><dd>{{ domain.impact }}</dd></div>
    </dl>

    <div v-if="action.changes?.length" class="agent-card__changes">
      <article v-for="change in action.changes || []" :key="change.field" class="agent-card__change">
        <strong>{{ change.label || change.field }}</strong>
        <div class="agent-card__diff">
          <span class="is-old"><small>原值</small>{{ display(change.oldValue) }}</span>
          <AppIcon v-if="appPhone" name="arrow-right" /><i v-else class="fa-solid fa-arrow-right" aria-hidden="true"></i>
          <span class="is-new"><small>新值</small>{{ display(change.newValue, change.field) }}</span>
        </div>
      </article>
    </div>

    <label v-if="canAct && action.adminVerificationRequired" class="agent-card__password">
      <span>管理员二次密码</span>
      <input v-model="adminPassword" type="password" autocomplete="current-password" placeholder="修改他人数据前必须验证" />
    </label>

    <p v-if="error || status === 'FAILED'" class="agent-card__error" role="alert">
      {{ error || action.errorMessage || '服务端报告执行失败。' }}
    </p>
    <p v-else-if="status === 'UNKNOWN' || (status === 'PENDING' && locallyExpired)" class="agent-card__hint">
      请先查询服务端状态。
    </p>
    <p v-else-if="status === 'PENDING'" class="agent-card__hint">
      请核对预览后确认执行。
    </p>
    <p v-else-if="status === 'EXECUTED'" class="agent-card__hint">
      已执行上述操作{{ executedAtText }}。
    </p>
    <p v-else-if="status === 'CANCELLED'" class="agent-card__hint">
      操作已取消。
    </p>
    <p v-else-if="status === 'EXPIRED'" class="agent-card__hint">
      服务端已将此预览标记为过期。需要继续时，请生成新的预览。
    </p>

    <footer v-if="canAct || canRefresh" class="agent-card__actions">
      <template v-if="canAct">
        <AppButton type="plain" :disabled="busy" @click="cancel">取消</AppButton>
        <AppButton :disabled="busy || (action.adminVerificationRequired && !adminPassword)" @click="confirm">
          {{ busy ? '处理中…' : '确认执行' }}
        </AppButton>
      </template>
      <AppButton v-else type="plain" :loading="busy" @click="emit('refresh')">查询状态</AppButton>
    </footer>
  </section>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'

const appPhone = useAppPhone()
const props = defineProps({
  action: { type: Object, required: true },
  busy: { type: Boolean, default: false },
  error: { type: String, default: '' },
  uncertain: { type: Boolean, default: false },
  currentUserId: { type: [Number, String], default: null }
})
const emit = defineEmits(['confirm', 'cancel', 'refresh'])

const adminPassword = ref('')
const now = ref(Date.now())
let timer

const domains = {
  PROFILE: { name: '个人资料', impact: '更新预览中的资料字段。', personal: true },
  MAIL: { name: '邮件配置', impact: '更新预览中的邮件配置。', personal: true },
  RESUME: { name: '个人简历', impact: '更新预览中的简历字段。', personal: true },
  FORUM_POST_CREATE: { name: '门户论坛 · 新帖子', impact: '将预览中的内容发布为帖子。' },
  FORUM_POST_UPDATE: { name: '门户论坛 · 帖子', impact: '应用预览中的内容变更。' },
  FORUM_POST_DELETE: { name: '门户论坛 · 帖子', impact: '删除帖子。' },
  FORUM_COMMENT_CREATE: { name: '门户论坛 · 帖子', impact: '将预览中的评论发布到目标帖子。', fields: ['postId'] },
  FORUM_COMMENT_DELETE: { name: '门户论坛 · 评论', impact: '删除评论。', fields: ['commentId'] },
  IM_SEND: { name: '即时协作 · 收件人', impact: '向预览中的收件人发送所列内容。', fields: ['receiverName', 'receiverId'] },
  IM_REVOKE: { name: '即时协作 · 消息', impact: '从原会话中撤回消息。' },
  GROUP_VOTE_CREATE: { name: '群投票', impact: '确认后在目标群发布投票，所有群成员可见。', fields: ['groupName'] },
  GROUP_TASK_CREATE: { name: '群任务', impact: '确认后在目标群发布任务，所有群成员可见。', fields: ['groupName'] },
}
const domain = computed(() => domains[props.action.domain])
const target = computed(() => {
  const source = domain.value
  if (source?.personal && props.action.targetUserId != null) {
    const owner = String(props.action.targetUserId) === String(props.currentUserId) ? '本人' : `用户 ${props.action.targetUserId}`
    return `${owner}的${source.name}`
  }
  const detail = source?.fields
    ?.map((key) => props.action.changes?.find((change) => change.field === key)?.newValue)
    .filter((value) => value != null && value !== '')
    .join(' / ')
  return detail ? `${source.name} ${detail}` : source?.name
})
const knownStatuses = ['PENDING', 'EXECUTING', 'EXECUTED', 'CANCELLED', 'EXPIRED', 'FAILED']
const status = computed(() => (
  !props.uncertain && knownStatuses.includes(props.action.status) ? props.action.status : 'UNKNOWN'
))
const expiresAt = computed(() => props.action.expiresAt ? new Date(props.action.expiresAt).getTime() : null)
const secondsLeft = computed(() => expiresAt.value ? Math.max(0, Math.ceil((expiresAt.value - now.value) / 1000)) : 0)
const locallyExpired = computed(() => !!expiresAt.value && secondsLeft.value === 0)
const canAct = computed(() => status.value === 'PENDING' && !locallyExpired.value)
const canRefresh = computed(() => status.value === 'UNKNOWN' || status.value === 'EXECUTING' || (status.value === 'PENDING' && locallyExpired.value))
const countdownText = computed(() => `${Math.floor(secondsLeft.value / 60)}:${String(secondsLeft.value % 60).padStart(2, '0')}`)
/** 历史回放时展示执行时刻（有值才显示） */
const executedAtText = computed(() => {
  if (!props.action.executedAt) return ''
  const time = new Date(props.action.executedAt)
  return Number.isNaN(time.getTime()) ? '' : `（${new Intl.DateTimeFormat('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' }).format(time)}）`
})
const statusLabel = computed(() => ({
  PENDING: '需要你的确认', EXECUTING: '正在执行', EXECUTED: '操作已执行',
  CANCELLED: '已取消', EXPIRED: '已超时', FAILED: '执行失败', UNKNOWN: '结果待确认',
}[status.value]))
const statusGlyph = computed(() => ({
  PENDING: 'shield', EXECUTING: 'clock', EXECUTED: 'check-circle', CANCELLED: 'close',
  EXPIRED: 'clock', FAILED: 'warning'
}[status.value] || 'info'))
const statusIcon = computed(() => ({
  PENDING: 'fa-solid fa-shield-halved', EXECUTING: 'fa-solid fa-spinner fa-spin',
  EXECUTED: 'fa-solid fa-circle-check', CANCELLED: 'fa-solid fa-ban',
  EXPIRED: 'fa-solid fa-clock', FAILED: 'fa-solid fa-circle-exclamation'
}[status.value] || 'fa-solid fa-circle-info'))

function display(value, field) {
  if (value === null || value === undefined || value === '') return '未设置'
  if (props.action.domain === 'GROUP_VOTE_CREATE') {
    if (field === 'mode' && [1, 2].includes(value)) return value === 2 ? '多选' : '单选'
    if (field === 'options' && Array.isArray(value)) return value.map((option, i) => `${i + 1}. ${option}`).join('\n')
  }
  if (typeof value === 'boolean') return value ? '是' : '否'
  if (typeof value === 'object') return JSON.stringify(value)
  return String(value)
}

function confirm() {
  if (!canAct.value || props.busy) return
  if (props.action.adminVerificationRequired && !adminPassword.value) return
  emit('confirm', adminPassword.value)
  adminPassword.value = ''
}

function cancel() {
  if (!canAct.value || props.busy) return
  emit('cancel')
}

watch([status, expiresAt], ([value, expires]) => {
  window.clearInterval(timer)
  if (value !== 'PENDING' || !expires) return
  now.value = Date.now()
  if (now.value < expires) timer = window.setInterval(() => { now.value = Date.now() }, 1000)
}, { immediate: true })

watch(locallyExpired, (expired) => {
  if (expired && status.value === 'PENDING') {
    window.clearInterval(timer)
    emit('refresh')
  }
}, { immediate: true })
onBeforeUnmount(() => window.clearInterval(timer))
</script>

<style scoped>
.agent-card {
  margin-top: 14px;
  overflow: hidden;
  background-color: var(--screen-bg-card);
  background-image: var(--screen-paper-noise);
  border: 1px solid var(--screen-border-color);
  border-radius: var(--screen-radius-md);
  box-shadow: var(--screen-shadow-card);
}

.agent-card__header {
  display: grid;
  grid-template-columns: 38px 1fr auto;
  align-items: center;
  gap: 10px;
  padding: 14px;
  background: var(--screen-bg-soft);
  border-bottom: 1px solid var(--screen-border-hairline);
}

.agent-card__icon {
  display: grid;
  width: 38px;
  height: 38px;
  place-items: center;
  color: var(--screen-color-primary);
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-hairline);
  border-radius: 50%;
}

.agent-card__eyebrow { color: var(--screen-color-primary); font-size: 11px; font-weight: 700; }
.agent-card h3 { margin-top: 2px; font-size: 15px; }
.agent-card__countdown { font-variant-numeric: tabular-nums; color: var(--screen-color-warning); font-weight: 700; }
.agent-card__scope { display: grid; gap: 4px; padding: 10px 14px; margin: 0; font-size: var(--screen-font-xs); }
.agent-card__scope > div { display: grid; grid-template-columns: 3em minmax(0, 1fr); gap: 6px; }
.agent-card__scope dt { color: var(--screen-text-secondary); }
.agent-card__scope dd { margin: 0; overflow-wrap: anywhere; }
.agent-card__changes { display: grid; gap: 1px; background: var(--screen-border-color-light); }
.agent-card__change { padding: 12px 14px; background: var(--screen-bg-card); }
.agent-card__change > strong { display: block; margin-bottom: 7px; font-size: 12px; }
.agent-card__diff { display: grid; grid-template-columns: minmax(0, 1fr) 20px minmax(0, 1fr); align-items: center; gap: 6px; }
.agent-card__diff > span { min-width: 0; padding: 9px; border-radius: 6px; overflow-wrap: anywhere; }
.agent-card__diff small { display: block; margin-bottom: 2px; color: var(--screen-text-secondary); font-size: 10px; }
.agent-card__diff i { color: var(--screen-text-placeholder); text-align: center; }
.agent-card__diff .is-old { background: var(--screen-bg-soft); color: var(--screen-text-secondary); }
.agent-card__diff .is-new { background: var(--screen-color-success-soft); color: var(--screen-text-primary); white-space: pre-wrap; }
.agent-card__password { display: grid; gap: 6px; padding: 14px; font-size: 12px; }
.agent-card__password input { min-height: 44px; padding: 0 12px; border: 1px solid var(--screen-border-color); border-radius: 8px; }
.agent-card__hint, .agent-card__error { padding: 10px 14px; font-size: 11px; }
.agent-card__hint { color: var(--screen-text-secondary); }
.agent-card__error { color: var(--screen-color-danger); background: var(--screen-color-danger-soft); }
.agent-card__actions { display: flex; justify-content: flex-end; gap: 8px; padding: 12px 14px; border-top: 1px solid var(--screen-border-color-light); }
.agent-card__actions .app-button { min-height: 44px; }
.agent-card.is-pending { border-top: 2px solid var(--screen-color-cinnabar); }
.agent-card.is-executed { border-color: var(--screen-color-success); }
.agent-card.is-executed .agent-card__header { background: var(--screen-color-success-soft); }
.agent-card.is-cancelled, .agent-card.is-expired, .agent-card.is-failed { opacity: .8; }

@media (max-width: 480px) {
  .agent-card__diff { grid-template-columns: 1fr; }
  .agent-card__diff i { transform: rotate(90deg); }
  .agent-card__actions { display: grid; grid-template-columns: 1fr 1fr; }
}
</style>
