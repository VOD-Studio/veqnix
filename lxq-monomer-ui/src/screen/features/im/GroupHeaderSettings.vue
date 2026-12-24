<template>
  <section class="group-header-settings" :class="{ 'is-inline': inline }" aria-label="聊天顶部显示">
    <h3 v-if="!inline">聊天顶部显示 <small>仅对我生效</small></h3>
    <div class="group-header-settings__options">
      <button v-for="option in options" :key="option.key" type="button" role="switch"
              :aria-checked="!conversation[option.key]" :aria-disabled="saving[option.key]" @click="toggle(option.key, $event.currentTarget.ownerDocument)">
        <i v-if="inline" class="drawer-icon" :class="option.key === 'pinsHidden' ? 'rose' : 'amber'">
          <AppIcon :name="option.key === 'pinsHidden' ? 'pin' : 'megaphone'" :size="17" />
        </i>
        {{ inline ? '聊天顶部' : '' }}{{ option.label }}<span :class="{ 'drawer-switch':inline }" aria-hidden="true"></span>
      </button>
    </div>
  </section>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { reactive } from 'vue'
import { feedbackFor } from '@/utils/feedback'
import { useImStore } from '@/screen/app/store/im'

const props = defineProps({ inline: Boolean, conversation: { type: Object, required: true } })
const im = useImStore()
const options = [
  { key: 'announcementHidden', label: '显示群公告' },
  { key: 'pinsHidden', label: '显示群置顶' }
]
const saving = reactive({})

async function toggle(key, ownerDocument) {
  if (saving[key]) return
  saving[key] = true
  try {
    await im.updateGroupHeader(props.conversation.groupId, { [key]: !props.conversation[key] })
  } catch (reason) {
    feedbackFor(ownerDocument).error(reason?.message || '显示设置保存失败，请重试')
  } finally {
    saving[key] = false
  }
}
</script>

<style scoped>
.group-header-settings h3 { display:flex;align-items:center;justify-content:space-between;margin:0 0 var(--screen-space-xs);font-size:var(--screen-font-sm);color:var(--screen-text-primary); }
.group-header-settings small { color:var(--screen-text-muted);font-size:var(--screen-font-xs);font-weight:400; }
.group-header-settings__options { display:grid;grid-template-columns:repeat(auto-fit,minmax(124px,1fr));gap:var(--screen-space-xs); }
.group-header-settings button {
  display:flex;align-items:center;justify-content:space-between;gap:var(--screen-space-xs);min-height:44px;padding:var(--screen-space-xs) var(--screen-space-sm);
  font-size:var(--screen-font-xs);color:var(--screen-text-primary);border:0;border-radius:var(--screen-radius-sm);background:var(--screen-bg-soft);cursor:pointer;
}
.group-header-settings button:hover { background:var(--screen-bg-hover); }
.group-header-settings button:focus-visible { outline:2px solid var(--screen-border-focus);outline-offset:2px; }
.group-header-settings button[aria-disabled="true"] { opacity:.65;cursor:progress; }
.group-header-settings:not(.is-inline) span { display:flex;align-items:center;width:34px;height:20px;padding:3px;border-radius:var(--screen-radius-pill);background:var(--screen-text-muted); }
.group-header-settings:not(.is-inline) span::after { content:'';width:14px;height:14px;border-radius:50%;background:var(--screen-text-on-primary); }
.group-header-settings:not(.is-inline) [aria-checked="true"] span { justify-content:flex-end;background:var(--screen-color-primary); }
.is-inline .group-header-settings__options { grid-template-columns:1fr; gap:0; }
.is-inline button { font-size:14px; min-height:44px; padding:0; border-radius:0; border-top:1px solid var(--screen-border-hairline); background:transparent; }
.is-inline button { justify-content:flex-start; gap:10px; }
.is-inline button:hover { color:var(--portal-ember); }
.is-inline .drawer-switch { margin-left:auto; }
</style>
