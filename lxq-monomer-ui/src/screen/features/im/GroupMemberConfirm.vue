<template>
  <AppModal :model-value="!!request" :title="title" width="390px" placement="center"
            @update:model-value="settle(false)">
    <div v-if="request" class="member-decision">
      <strong>{{ request.name }} · {{ request.group }}</strong>
      <template v-if="request.key === 'mute'">
        <fieldset>
          <legend>禁言时长</legend>
          <button v-for="[value, label] in durations" :key="value" type="button"
                  :aria-pressed="minutes === value" @click="minutes = value">{{ label }}</button>
        </fieldset>
        <label>禁言原因
          <textarea v-model.trim="reason" rows="2" maxlength="200" placeholder="选填，最多 200 字" />
        </label>
        <small>禁言期间仍可阅读群消息，原因对群成员可见。</small>
      </template>
      <p v-else>{{ notices[request.key] }}</p>
    </div>
    <template #footer>
      <AppButton type="plain" @click="settle(false)">取消</AppButton>
      <AppButton :type="request?.danger ? 'danger' : 'primary'" @click="settle(true)">确认{{ request?.label }}</AppButton>
    </template>
  </AppModal>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import { useRemarkStore } from '@/screen/app/store/remark'
import { groupMemberName } from '@/screen/entities/im/mentions'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'

const remarks = useRemarkStore()
const durations = [[10, '10 分钟'], [60, '1 小时'], [1440, '1 天'], [0, '永久']]
const notices = {
  'grant-admin': '此成员将可以管理群资料，并对普通成员进行禁言操作。',
  'revoke-admin': '取消后，此成员将恢复为普通群成员。',
  remove: '移出后，此成员将无法继续接收本群的新消息。',
  unmute: '解除后，此成员可以继续在本群发言。'
}
const request = ref(null)
const minutes = ref(10)
const reason = ref('')
const title = computed(() => request.value?.label || '成员管理')
let resolve
function settle(ok) {
  const answer = resolve
  resolve = undefined
  request.value = null
  answer?.(ok ? { minutes: minutes.value, reason: reason.value } : null)
}
function ask(action, member, conversation) {
  settle(false)
  minutes.value = 10
  reason.value = ''
  request.value = { ...action, name: groupMemberName(member, remarks),
    group: conversation.groupName || '本群' }
  return new Promise(done => { resolve = done })
}
onBeforeUnmount(() => settle(false))
defineExpose({ ask, cancel: () => settle(false) })
</script>

<style scoped>
.member-decision { display:grid;gap:18px;color:var(--screen-text-strong);font-size:14px;overflow-wrap:anywhere }
fieldset { margin:0;padding:0;border:0;display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px }
legend { margin-bottom:10px }
button,textarea { color:inherit;font:inherit;border:1px solid var(--screen-border-hairline);border-radius:16px;background:var(--screen-bg-wash);min-height:44px }
button[aria-pressed="true"] { background:var(--screen-color-primary-soft);border-color:var(--screen-color-primary);color:var(--screen-color-primary) }
textarea { display:block;box-sizing:border-box;width:100%;padding:12px;margin-top:8px;resize:vertical }
p,small { margin:0;color:var(--screen-text-muted);line-height:1.65 }
</style>
