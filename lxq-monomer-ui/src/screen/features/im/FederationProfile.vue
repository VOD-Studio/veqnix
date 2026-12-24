<template>
  <section v-if="me?.available === true" class="federation-profile" aria-label="跨站通信" :class="{ 'is-settings': settings }">
    <h2 v-if="settings"><slot name="heading">跨站通信</slot></h2>
    <div class="federation-profile__title">
      <label :for="addressId">我的跨站地址</label>
      <router-link v-if="!settings" to="/me?tab=profile">隐私设置</router-link>
    </div>
    <div class="federation-profile__address">
      <input :id="addressId" :value="me.myAddress" readonly @focus="$event.target.select()" />
      <button type="button" aria-label="复制我的跨站地址" @click="copyAddress">
        <AppIcon name="copy" :size="16" />复制
      </button>
    </div>
    <template v-if="settings">
      <p>其他站点的好友可用此地址邀请你入群或发起私聊。</p>
      <h3>跨站隐私设置</h3>
      <button v-for="item in items" :key="item.key" type="button" role="switch" :aria-checked="!!me[item.key]"
              :disabled="saving" @click="toggle(item.key, $event)">
        {{ item.label }}<span aria-hidden="true"></span>
      </button>
    </template>
  </section>
  <div v-else-if="loadError" class="federation-profile federation-profile__title" :class="{ 'is-settings': settings }">
    <span role="alert">无法读取跨站通信设置。</span>
    <button type="button" :disabled="loading" @click="load">{{ loading ? '加载中…' : '重新加载' }}</button>
  </div>
</template>

<script setup>
import { onMounted, ref, useId } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { fetchImFederationMe, updateImFederationPreferences } from '@/screen/entities/im/api'
import { copyText } from '@/utils/clipboard'
import { feedbackFor } from '@/utils/feedback'

defineProps({ settings: Boolean })
const addressId = useId()
const me = ref(null)
const saving = ref(false)
const items = [
  { key: 'allowFederatedDm', label: '允许跨站私聊' },
  { key: 'shareReadReceipts', label: '同步跨站已读状态' },
  { key: 'sharePresence', label: '跨站共享在线状态' }
]

const loadError = ref(false)
const loading = ref(false)
async function load() {
  if (loading.value) return
  loading.value = true
  try {
    // 服务未开放时隐藏此项，仅在请求失败时提供重试。
    me.value = await fetchImFederationMe()
    loadError.value = false
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
  }
}
onMounted(load)

async function copyAddress(event) {
  const feedback = feedbackFor(event.currentTarget.ownerDocument)
  if (await copyText(me.value.myAddress)) feedback.success('已复制跨站地址。')
  else feedback.error('复制失败，请选中地址并手动复制。')
}

async function toggle(key, event) {
  if (saving.value) return
  const previous = me.value[key]
  me.value[key] = !previous
  saving.value = true
  const feedback = feedbackFor(event.currentTarget.ownerDocument)
  try {
    Object.assign(me.value, await updateImFederationPreferences({ [key]: !previous }))
    feedback.success('跨站隐私设置已保存')
  } catch (error) {
    me.value[key] = previous
    feedback.error(error?.message || '保存跨站隐私设置失败，请重试。')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.federation-profile { min-width:0; font-size:13px; color:var(--screen-text-primary); }
.is-settings { scroll-margin-bottom:calc(88px + env(safe-area-inset-bottom, 0px)); margin-top:16px; padding:16px; background:var(--screen-bg-card); border:1px solid var(--screen-border-hairline); border-radius:16px; font-size:14px; }
h2 { margin:0 0 16px; font-size:18px; }
h3 { margin:14px 0 0; padding-top:14px; border-top:1px solid var(--screen-border-hairline); font-size:15px; }
p { margin-top:8px; color:var(--screen-text-secondary); font-size:13px; line-height:1.6; }
.federation-profile__title,.federation-profile__address,button { display:flex; align-items:center; justify-content:space-between; gap:6px; }
.federation-profile__title a { color:inherit; text-decoration:underline; text-underline-offset:3px; line-height:32px; }
.federation-profile__address { margin-top:6px; border-radius:12px; padding-left:12px; background:var(--screen-bg-soft); }
input { min-width:0; flex:1; padding:0; background:transparent; color:inherit; border:0; font:inherit; font-variant-numeric:tabular-nums; }
button { min-height:44px; padding:0 12px; border:0; border-radius:12px; color:inherit; background:transparent; font:inherit; cursor:pointer; }
button:hover { background:var(--screen-bg-hover); }
button:disabled { cursor:progress; opacity:.65; }
button[role='switch'] { scroll-margin-bottom:calc(88px + env(safe-area-inset-bottom, 0px)); padding:0; width:100%; }
button span { display:flex; width:36px; height:22px; border-radius:99px; padding:3px; background:var(--screen-text-secondary); }
button span::before { content:''; width:16px; height:16px; border-radius:50%; background:var(--screen-bg-card); }
button[aria-checked='true'] span { justify-content:flex-end; background:var(--screen-color-primary); }
button[aria-checked='true'] span::before { background:var(--screen-text-on-primary); }
</style>
