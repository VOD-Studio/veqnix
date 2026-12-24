<template>
  <section class="agent-card" :class="`is-${statusKey}`">
    <div class="agent-card__head">
      <span class="agent-card__icon"><el-icon><component :is="statusIcon" /></el-icon></span>
      <div class="agent-card__meta">
        <span class="agent-card__eyebrow">{{ statusLabel }}</span>
        <span class="agent-card__title">{{ action.title || 'AI 修改操作' }}</span>
      </div>
      <span v-if="interactive && isPending && countdown >= 0" class="agent-card__countdown">{{ countdown }}s</span>
    </div>
    <div class="agent-card__changes">
      <div v-for="change in action.changes || []" :key="change.field" class="agent-card__change">
        <div class="agent-card__field">{{ change.label || change.field }}</div>
        <div class="agent-card__diff">
          <span :class="createOnly ? 'is-new-only' : 'is-old'">
            <small v-if="!createOnly">原值</small>{{ createOnly ? '新内容' : display(change.oldValue) }}
          </span>
          <span v-if="!createOnly" class="is-arrow">→</span>
          <span v-if="!createOnly" class="is-new"><small>新值</small>{{ display(change.newValue) }}</span>
        </div>
      </div>
    </div>
    <div v-if="hint" class="agent-card__hint" :class="{ 'is-error': statusKey === 'failed' }">{{ hint }}</div>
    <!-- 交互确认区：仅 PENDING 且 interactive（本人会话）时展示；倒计时归零自动视为超时 -->
    <div v-if="interactive && isPending" class="agent-card__ops">
      <el-button size="small" :loading="busy" @click="onCancel">取 消</el-button>
      <el-button size="small" type="primary" :loading="busy" @click="onConfirm">确认执行</el-button>
    </div>
  </section>
</template>

<script setup>
import feedback from '@/utils/feedback'
/**
 * AI Agent 两阶段操作卡片。
 * 默认只读（后台总览回放他人会话）；interactive=true 时（本人会话）展示确认/取消按钮：
 * 确认调统一端点 /ai/assistant/v1/actions/{token}/confirm（跨用户操作弹管理员二次密码），
 * 结果经 update 事件回传父组件就地更新卡片状态。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import { CircleCheck, Clock, Loading, WarningFilled, EditPen } from '@element-plus/icons-vue'
import { confirmAgentAction, cancelAgentAction, fetchAgentAction } from '@/api/ai/chat'

const props = defineProps({
  action: { type: Object, required: true },
  interactive: { type: Boolean, default: false }
})
const emit = defineEmits(['update'])

const busy = ref(false)
const countdown = ref(-1)
let countdownTimer = null

const STATUS = {
  PENDING: { label: '等待用户确认', icon: EditPen },
  EXECUTING: { label: '正在执行', icon: Loading },
  EXECUTED: { label: '执行成功', icon: CircleCheck },
  CANCELLED: { label: '已取消', icon: CircleCheck },
  EXPIRED: { label: '已超时', icon: Clock },
  FAILED: { label: '执行失败', icon: WarningFilled }
}

const statusKey = computed(() => String(props.action.status || 'PENDING').toLowerCase())
const statusMeta = computed(() => STATUS[String(props.action.status || 'PENDING').toUpperCase()] || { label: props.action.status, icon: EditPen })
const statusLabel = computed(() => statusMeta.value.label)
const statusIcon = computed(() => statusMeta.value.icon)
const isPending = computed(() => String(props.action.status || '').toUpperCase() === 'PENDING')

/** 创建型操作（发帖/发消息等）没有原值，diff 退化为单栏“新内容”展示 */
const createOnly = computed(() => (props.action.changes || []).every(
  c => c.oldValue === null || c.oldValue === undefined || c.oldValue === ''
) && (props.action.changes || []).length > 0)

const hint = computed(() => {
  switch (String(props.action.status || '').toUpperCase()) {
    case 'PENDING': return '该操作尚未确认；2 分钟内未确认将自动取消，不会写入业务数据。'
    case 'EXECUTING': return '操作正在执行中…'
    case 'EXECUTED': {
      const time = props.action.executedAt ? new Date(props.action.executedAt) : null
      const stamp = time && !Number.isNaN(time.getTime())
        ? `（${new Intl.DateTimeFormat('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' }).format(time)}）` : ''
      return `已按上述变更执行并写入审计日志${stamp}。`
    }
    case 'CANCELLED': return '该操作已取消，业务数据没有发生变化。'
    case 'EXPIRED': return '2 分钟内未确认，该操作已自动取消。'
    case 'FAILED': return props.action.errorMessage || '执行失败，未写入业务数据。'
    default: return ''
  }
})

onMounted(() => {
  if (props.interactive && isPending.value && props.action.expiresAt) {
    const expires = new Date(props.action.expiresAt).getTime()
    if (Number.isNaN(expires)) return
    const tick = () => {
      const left = Math.ceil((expires - Date.now()) / 1000)
      countdown.value = Math.max(0, left)
      if (left <= 0) {
        clearInterval(countdownTimer)
        countdownTimer = null
        // 前端先本地置为超时；服务端清扫/下次读取也会兜底置 EXPIRED
        emit('update', { ...props.action, status: 'EXPIRED' })
      }
    }
    tick()
    countdownTimer = setInterval(tick, 1000)
  }
})

onBeforeUnmount(() => {
  if (countdownTimer) clearInterval(countdownTimer)
})

async function onConfirm() {
  let adminPassword = ''
  if (props.action.adminVerificationRequired) {
    try {
      const res = await ElMessageBox.prompt('该操作涉及他人数据，请输入管理员密码完成二次身份校验', '二次身份校验', {
        inputType: 'password',
        inputPlaceholder: '管理员登录密码',
        confirmButtonText: '校 验',
        cancelButtonText: '取 消'
      })
      adminPassword = res.value
    } catch (e) {
      return // 用户取消
    }
  }
  busy.value = true
  try {
    const res = await confirmAgentAction(props.action.actionToken, adminPassword)
    emit('update', res.data)
    feedback.success('已执行，结果已写入审计日志')
  } catch (e) {
    feedback.error(e?.message || '确认执行失败')
    // 状态可能已被服务端推进（超时/重复确认），拉最新视图回填卡片
    try {
      const fresh = await fetchAgentAction(props.action.actionToken)
      emit('update', fresh.data)
    } catch (e2) { /* 保持原状 */ }
  } finally {
    busy.value = false
  }
}

async function onCancel() {
  busy.value = true
  try {
    const res = await cancelAgentAction(props.action.actionToken)
    emit('update', res.data)
  } catch (e) {
    feedback.error(e?.message || '取消失败')
  } finally {
    busy.value = false
  }
}

function display(value) {
  if (value === null || value === undefined || value === '') return '未设置'
  if (typeof value === 'boolean') return value ? '是' : '否'
  if (typeof value === 'object') return JSON.stringify(value)
  return String(value)
}
</script>

<style scoped>
.agent-card {
  margin: 10px 0;
  overflow: hidden;
  background: var(--el-bg-color, #fff);
  border: 1px solid rgba(106, 92, 255, .3);
  border-radius: 10px;
}
.agent-card__head {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  background: var(--admin-hover);
}
.agent-card__icon {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  flex-shrink: 0;
  color: var(--admin-accent);
  background: var(--el-bg-color, #fff);
  border-radius: 50%;
}
.agent-card__meta { min-width: 0; flex: 1; }
.agent-card__eyebrow { display: block; font-size: 11px; font-weight: 700; color: var(--admin-accent); }
.agent-card__title { display: block; margin-top: 1px; font-size: 13.5px; font-weight: 600; color: var(--el-text-color-primary, #2b3350); }
.agent-card__countdown {
  flex-shrink: 0;
  padding: 2px 10px;
  font-size: 12px;
  font-weight: 700;
  color: var(--el-color-warning, #e6a23c);
  background: var(--el-color-warning-light-9);
  border-radius: 999px;
}
.agent-card__changes { display: grid; gap: 1px; background: var(--el-border-color-lighter, rgba(120, 130, 160, .15)); }
.agent-card__change { padding: 9px 14px; background: var(--el-bg-color, #fff); }
.agent-card__field { margin-bottom: 5px; font-size: 12px; font-weight: 600; color: var(--el-text-color-regular, #55608a); }
.agent-card__diff {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 18px minmax(0, 1fr);
  align-items: center;
  gap: 6px;
}
.agent-card__diff > span { min-width: 0; padding: 7px 9px; border-radius: 6px; overflow-wrap: anywhere; font-size: 12.5px; }
.agent-card__diff small { display: block; margin-bottom: 2px; font-size: 10px; color: var(--el-text-color-secondary, #98a2bd); }
.agent-card__diff .is-arrow { padding: 0; text-align: center; color: var(--el-text-color-placeholder, #b3bbcf); }
.agent-card__diff .is-old { background: var(--admin-hover); color: var(--el-text-color-secondary, #55608a); }
.agent-card__diff .is-new { background: var(--el-color-success-light-9); color: var(--el-text-color-primary, #2b3350); font-weight: 600; }
/* 创建型操作（发帖/发消息，无原值）：单栏铺满 */
.agent-card__diff .is-new-only {
  grid-column: 1 / -1;
  background: var(--el-color-success-light-9);
  color: var(--el-text-color-primary, #2b3350);
  font-weight: 600;
}
.agent-card__hint { padding: 8px 14px; font-size: 11.5px; color: var(--el-text-color-secondary, #98a2bd); }
.agent-card__hint.is-error { color: var(--el-color-danger, #f56c6c); }
.agent-card__ops {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  padding: 8px 14px 10px;
  background: var(--admin-hover);
  border-top: 1px dashed var(--el-border-color-lighter, rgba(120, 130, 160, .2));
}
.agent-card.is-executed, .agent-card.is-cancelled { border-color: var(--el-color-success-light-5); }
.agent-card.is-executed .agent-card__head, .agent-card.is-cancelled .agent-card__head { background: var(--el-color-success-light-9); }
.agent-card.is-executed .agent-card__icon, .agent-card.is-cancelled .agent-card__icon { color: var(--el-color-success); }
.agent-card.is-expired, .agent-card.is-failed { opacity: .85; }
.agent-card.is-failed { border-color: var(--el-color-danger-light-5); }
.agent-card.is-failed .agent-card__head { background: var(--el-color-danger-light-9); }
.agent-card.is-failed .agent-card__icon, .agent-card.is-failed .agent-card__eyebrow { color: var(--el-color-danger, #f56c6c); }

@media screen and (max-width: 991px) {
  .agent-card__diff { grid-template-columns: 1fr; }
  .agent-card__diff .is-arrow { transform: rotate(90deg); }
}
</style>
