<template>
  <section v-if="loading || state?.available || state?.role || loadError" class="group-federation" :aria-labelledby="headingId">
    <header class="group-federation__header">
      <h3 :id="headingId" ref="heading" tabindex="-1">跨站群聊</h3>
      <button v-if="state?.canManage && !loading && !loadError" ref="toggle" class="group-federation__switch"
              type="button" role="switch" :aria-checked="enabled" :aria-labelledby="headingId"
              :aria-describedby="statusId" :disabled="working || !!confirming"
              @click="requestToggle">
        <span aria-hidden="true"></span>
      </button>
    </header>

    <p v-if="loading" class="group-federation__note" role="status">正在读取跨站设置…</p>
    <template v-else-if="loadError">
      <p class="group-federation__error" role="alert">{{ loadError }}</p>
      <button class="group-federation__button" type="button" @click="load">重新加载</button>
    </template>
    <template v-else-if="state">
      <p :id="statusId" class="group-federation__note group-federation__status" :data-active="enabled">{{ status }}</p>
      <p v-if="isArchivedFederationMirror(state)" class="group-federation__note">本群仅可查看历史消息。</p>
      <p v-else-if="isClosedFederationOwner(state)" class="group-federation__note">历史消息已保留，本群可继续在本站使用。</p>
      <p v-if="state.role === 'mirror' && state.ownerDomain" class="group-federation__note">归属站 {{ state.ownerDomain }}</p>
      <div v-if="state.canManage && confirming" class="group-federation__confirmation" role="group"
           :aria-label="confirming === 'disable' ? '关闭跨站群聊' : '开启跨站群聊'">
        <p class="group-federation__note">
          {{ confirming === 'disable'
            ? '关闭后，本群恢复为站内群聊，远端成员只能查看已同步的历史。本群暂不支持重新开启跨站。'
            : '入群后可跨站共享新消息、文件、任务、公告和置顶。开启前的历史留在本站。' }}
        </p>
        <div class="group-federation__actions">
          <button class="group-federation__button" type="button" :disabled="working" @click="cancelToggle">取消</button>
          <button ref="confirmButton" class="group-federation__button" type="button" :disabled="working"
                  :class="confirming === 'disable' ? 'is-danger' : 'is-primary'" @click="applyToggle">
            {{ confirming === 'disable' ? (working ? '关闭中…' : '确认关闭') : (working ? '开启中…' : '确认开启') }}
          </button>
        </div>
      </div>
      <form v-if="state.available && enabled && state.canManage"
            class="group-federation__field" @submit.prevent="invite">
        <label :for="targetId">邀请远端成员</label>
        <span class="group-federation__field-row">
          <input :id="targetId" v-model="target" type="text" placeholder="用户ID@站点域名" maxlength="318"
                 autocapitalize="none" autocomplete="off" spellcheck="false" :disabled="working || !!confirming" required />
          <button class="group-federation__button is-primary" type="submit" aria-label="发送邀请" title="发送邀请"
                  :disabled="working || !!confirming || !target.trim()">
            <AppIcon name="plus" :size="17" />
          </button>
        </span>
      </form>
      <p v-if="actionError" class="group-federation__error" role="alert">{{ actionError }}</p>
      <button v-if="lastInvitation && enabled && state.canManage" class="group-federation__button" type="button"
              :disabled="working || !!confirming" @click="revokeInvitation">撤销最近一次邀请</button>
      <router-link v-if="state.available" class="group-federation__note" to="/me?tab=profile">
        跨站地址与隐私设置已移至「个人中心 → 个人资料」
      </router-link>
    </template>
    <AppConfirm :state="confirmState" @settle="settle" />
  </section>
</template>

<script setup>
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import feedback from '@/utils/feedback'
import { computed, nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import {
  disableImGroupFederation,
  enableImGroupFederation,
  fetchImGroupFederation,
  inviteImFederationMember,
  revokeImFederationInvitation
} from '@/screen/entities/im/api'
import { federationRequestError, isArchivedFederationMirror, isClosedFederationOwner } from '@/screen/entities/im/federation'

const props = defineProps({
  groupId: { type: [String, Number], required: true },
  federation: { type: Object, default: null }
})
const emit = defineEmits(['change'])
const id = useId()
const headingId = `im-federation-heading-${id}`
const targetId = `im-federation-target-${id}`
const statusId = `im-federation-status-${id}`
const loaded = ref(null)
const state = computed(() => props.federation ?? loaded.value)
const loading = ref(false)
const working = ref(false)
const confirming = ref('')
const heading = ref(null)
const toggle = ref(null)
const confirmButton = ref(null)
const target = ref('')
const loadError = ref('')
const actionError = ref('')
const lastInvitation = ref(null)
let generation = 0
let pendingInvite

const enabled = computed(() => !!state.value?.role && !state.value.archived)
const status = computed(() => {
  if (!state.value) return ''
  if (isArchivedFederationMirror(state.value)) return '远端群聊已归档'
  if (isClosedFederationOwner(state.value)) return '跨站已关闭'
  if (!state.value.available) return '跨站服务暂不可用'
  return enabled.value ? '跨站已开启' : '跨站未开启'
})

function updateState(value) {
  if (state.value?.archived && !value?.archived) return
  loaded.value = value
  emit('change', { groupId: props.groupId, federation: value })
}

async function load() {
  const current = ++generation
  loading.value = true
  loadError.value = ''
  try {
    const result = await fetchImGroupFederation(props.groupId)
    if (current === generation) updateState(result)
  } catch {
    if (current === generation) loadError.value = '无法读取跨站设置，请重试。'
  } finally {
    if (current === generation) loading.value = false
  }
}

watch(() => props.groupId, () => {
  loaded.value = null
  target.value = ''
  pendingInvite = undefined
  working.value = false
  lastInvitation.value = null
  confirming.value = ''
  actionError.value = ''
  load()
}, { immediate: true })
watch(() => state.value?.canManage, (canManage) => {
  if (!canManage && !working.value) confirming.value = ''
})
onBeforeUnmount(() => { ++generation })

async function requestToggle() {
  confirming.value = enabled.value ? 'disable' : 'enable'
  actionError.value = ''
  await nextTick()
  confirmButton.value?.focus()
}

async function cancelToggle() {
  confirming.value = ''
  actionError.value = ''
  await nextTick()
  toggle.value?.focus()
}

async function perform(action, formatError) {
  const current = generation
  if (working.value) return
  working.value = true
  actionError.value = ''
  try {
    await action(() => current === generation)
  } catch (error) {
    if (current === generation) feedback.error(formatError(error))
  } finally {
    if (current === generation) working.value = false
  }
}

function applyToggle() {
  const disabling = confirming.value === 'disable'
  const action = disabling ? disableImGroupFederation : enableImGroupFederation
  return perform(async (active) => {
    const result = await action(props.groupId)
    if (!active()) return
    updateState(result)
    confirming.value = ''
    feedback.success(disabling ? '已关闭跨站群聊。' : '已开启跨站群聊。')
    await nextTick()
    if (active()) heading.value?.focus()
  }, (error) => error?.message || (disabling ? '关闭失败，请稍后重试。' : '开启失败，请稍后重试。'))
}

function invite() {
  const input = target.value.trim()
  if (!/^[A-Za-z0-9._-]{1,64}@[A-Za-z0-9][A-Za-z0-9.-]{0,252}$/.test(input)) {
    actionError.value = '请输入有效的跨站地址，例如 alice@example.com。'
    return
  }
  const [userId, domain] = input.split('@')
  const address = `${userId}@${domain.toLowerCase()}`
  if (pendingInvite?.address !== address) {
    pendingInvite = { address, id: globalThis.crypto?.randomUUID?.() || `web-${Date.now()}-${Math.random().toString(36).slice(2, 10)}` }
  }
  return perform(async (active) => {
    const result = await inviteImFederationMember(props.groupId, address, pendingInvite.id)
    if (!active()) return
    pendingInvite = undefined
    target.value = ''
    lastInvitation.value = result?.invitation_id ? { id: result.invitation_id, address } : null
    feedback.success(`已提交对 ${address} 的邀请，等待对端同步。`)
  }, (error) => federationRequestError(error, address, '邀请失败，请稍后重试。'))
}

const { confirmState, confirm, settle } = useConfirm()
watch(() => props.groupId, () => settle(false))
async function revokeInvitation() {
  const invitation = lastInvitation.value
  if (!invitation || working.value) return
  const ok = await confirm({ title: '撤销跨站邀请？', message: '撤销后，' + invitation.address + ' 无法再使用这条邀请加入本群。',
    danger: true, confirmText: '撤销邀请' })
  if (!ok || lastInvitation.value !== invitation || !state.value?.canManage || !enabled.value || working.value) return
  return perform(async (active) => {
    await revokeImFederationInvitation(props.groupId, invitation.id)
    if (!active()) return
    lastInvitation.value = null
    feedback.success(`已提交撤销对 ${invitation.address} 的邀请。`)
  }, (error) => error?.message || '撤销邀请失败，请稍后重试。')
}
</script>

<style scoped>
.group-federation { display:grid;gap:9px;padding-block:12px;border-block:1px solid var(--screen-border-hairline); }
.group-federation__header { display:flex;align-items:center;justify-content:space-between;gap:8px; }
.group-federation__header h3 { margin:0;color:var(--screen-text-primary);font-size:13px;font-weight:700; }
.group-federation__status[data-active='true'] { color:var(--screen-text-primary); }
.group-federation__note,.group-federation__error { margin:0;font-size:12px;line-height:1.55;overflow-wrap:anywhere; }
.group-federation__note { color:var(--screen-text-secondary); }
.group-federation__error { color:var(--screen-color-danger); }
.group-federation__field,.group-federation__confirmation { display:grid;min-width:0;gap:6px;color:var(--screen-text-secondary);font-size:12px; }
.group-federation__confirmation { padding-top:9px;border-top:1px solid var(--screen-border-hairline); }
.group-federation__field-row,.group-federation__actions { display:flex;align-items:stretch;gap:6px; }
.group-federation__actions { flex-wrap:wrap;justify-content:flex-end; }
.group-federation__field-row input { width:100%;min-width:0;padding:0 9px;border:1px solid var(--screen-border-hairline);border-radius:6px;background:var(--screen-bg-wash);color:var(--screen-text-primary);font:inherit; }
.group-federation__button { justify-self:start;display:inline-flex;align-items:center;justify-content:center;min-width:36px;min-height:36px;padding:0 9px;border:1px solid var(--screen-border-hairline);border-radius:6px;background:transparent;color:var(--screen-text-primary);font:inherit;font-size:12px;font-weight:650;white-space:nowrap;cursor:pointer; }
.group-federation__button:not(:disabled):hover { background:var(--screen-bg-hover); }
.group-federation__button.is-primary { border-color:transparent;background:var(--screen-color-primary);color:var(--screen-text-on-primary); }
.group-federation__button.is-primary:not(:disabled):hover { background:var(--screen-color-primary);filter:brightness(1.13); }
.group-federation__button.is-danger { border-color:var(--screen-color-danger);color:var(--screen-color-danger); }
.group-federation__button.is-danger:not(:disabled):hover { background:var(--screen-color-danger-soft); }
.group-federation__button:not(:disabled):active { transform:translateY(1px); }
.group-federation__switch {
  display:inline-grid;flex:none;min-width:44px;min-height:32px;place-items:center;
  padding:0;border:0;border-radius:6px;background:transparent;cursor:pointer;
}
.group-federation__switch:not(:disabled):hover { background:var(--screen-bg-hover); }
.group-federation__switch span {
  display:flex;align-items:center;width:34px;height:20px;padding:2px;
  border:1px solid var(--screen-border-hairline);border-radius:100px;background:var(--screen-bg-wash);
}
.group-federation__switch span::after {
  width:14px;height:14px;border-radius:50%;background:var(--screen-text-secondary);content:'';
}
.group-federation__switch[aria-checked='true'] span {
  justify-content:flex-end;border-color:var(--screen-color-primary);background:var(--screen-color-primary);
}
.group-federation__switch[aria-checked='true'] span::after { background:var(--screen-text-on-primary); }
.group-federation__button:disabled,.group-federation__switch:disabled { opacity:.5;cursor:not-allowed; }
.group-federation__button:focus-visible,.group-federation__switch:focus-visible,
.group-federation input:focus-visible,.group-federation h3:focus-visible { outline:2px solid var(--screen-border-focus);outline-offset:2px; }
@media (pointer:coarse) { .group-federation__button,.group-federation__switch { min-width:44px;min-height:44px; } }
</style>
