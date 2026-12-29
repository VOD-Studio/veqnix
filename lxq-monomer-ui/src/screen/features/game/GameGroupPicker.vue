<template>
  <Teleport to="body">
    <div v-if="visible" class="game-group-picker__mask" :class="{ 'is-app': inApp }" @keydown.esc.stop="close" @mousedown.self="close">
      <VxWashBg v-if="inApp" />
      <section class="game-group-picker" role="dialog" aria-modal="true" aria-label="选择群聊">
        <header>
          <strong>发到群聊</strong>
          <button type="button" aria-label="关闭" @click="close">×</button>
        </header>
        <p class="game-group-picker__hint">选择一个或多个群聊，房间卡片会以消息形式发出。</p>
        <p v-if="inApp" class="group-selected">我的群聊 <span>已选 {{ selected.length }} 个群</span></p>
        <div class="game-group-picker__list">
          <p v-if="loading" class="game-group-picker__empty">群聊同步中…</p>
          <button v-for="group in groups" :key="group.groupId" type="button"
                  class="game-group-picker__row" :class="{ 'is-selected': isSelected(group) }"
                  @click="toggle(group)">
            <span class="game-group-picker__avatar">{{ initials(group.groupName || group.name) }}</span>
            <span class="game-group-picker__name">{{ group.groupName || group.name || '群聊' }}</span>
            <span class="game-group-picker__check">{{ isSelected(group) ? '✓' : '' }}</span>
          </button>
          <p v-if="!loading && !groups.length" class="game-group-picker__empty">还没有加入群聊</p>
        </div>
        <footer>
          <button type="button" class="game-group-picker__cancel" @click="close">取消</button>
          <button type="button" class="game-group-picker__submit" :disabled="!selected.length || submitting" @click="submit">
            {{ submitting ? '发送中…' : `发送到 ${selected.length} 个群聊` }}
          </button>
        </footer>
      </section>
    </div>
  </Teleport>
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import VxWashBg from '@/screen/veqnix/components/VxWashBg.vue'
import { useBackLayer } from '@/screen/veqnix/composables/useBackLayer'
import { ref, watch } from 'vue'
import { useImStore } from '@/screen/app/store/im'
import feedback from '@/utils/feedback'

const props = defineProps({ visible: { type: Boolean, default: false } })
const emit = defineEmits(['close', 'picked'])
const im = useImStore()
if (inApp) useBackLayer(() => props.visible, close)
const groups = ref([])
const selected = ref([])
const loading = ref(false)
const submitting = ref(false)

// 通过显式 watch 参数避免首次打开时依赖聊天页是否已经加载群列表。
watch(() => props.visible, async (open) => {
  if (!open) return
  selected.value = []
  loading.value = true
  try { groups.value = await im.loadGroupContacts() || [] } catch (error) { feedback.error(error?.message || '群聊加载失败') }
  finally { loading.value = false }
}, { immediate: true })

function close() {
  if (!submitting.value) emit('close')
}
function isSelected(group) {
  return selected.value.some((item) => String(item.groupId) === String(group.groupId))
}
function toggle(group) {
  const index = selected.value.findIndex((item) => String(item.groupId) === String(group.groupId))
  if (index >= 0) selected.value.splice(index, 1)
  else selected.value.push(group)
}
function submit() {
  if (!selected.value.length || submitting.value) return
  submitting.value = true
  emit('picked', [...selected.value])
  submitting.value = false
}
function initials(value) {
  return String(value || '群').trim().slice(0, 1) || '群'
}
</script>

<style scoped>
.game-group-picker__mask { position:fixed;inset:0;z-index:9100;display:grid;place-items:center;padding:18px;background:rgba(18,20,28,.45); }
.game-group-picker { display:flex;width:min(420px,100%);max-height:min(580px,100%);flex-direction:column;overflow:hidden;background:var(--screen-bg-card,#fff);border:1px solid var(--screen-border-hairline,#e6e1d7);border-radius:14px;box-shadow:0 20px 60px rgba(0,0,0,.22); }
.game-group-picker header,.game-group-picker footer { display:flex;align-items:center;gap:10px;padding:14px 16px;border-bottom:1px solid var(--screen-border-hairline,#e6e1d7); }
.game-group-picker header strong { flex:1;color:var(--screen-text-primary,#222);font-size:15px; }
.game-group-picker header button { color:var(--screen-text-secondary,#666);background:transparent;border:0;font-size:22px;cursor:pointer; }
.game-group-picker__hint { margin:0;padding:10px 16px;color:var(--screen-text-secondary,#777);font-size:12px; }
.game-group-picker__list { min-height:120px;flex:1;padding:4px 10px 10px;overflow:auto; }
.game-group-picker__row { display:flex;width:100%;min-height:52px;padding:8px;align-items:center;gap:10px;background:transparent;border:0;border-radius:9px;text-align:left;cursor:pointer; }
.game-group-picker__row:hover,.game-group-picker__row.is-selected { background:var(--screen-bg-hover,rgba(80,70,140,.08)); }
.game-group-picker__avatar { display:grid;width:34px;height:34px;place-items:center;color:#fff;background:#7367b8;border-radius:50%;font-weight:700; }
.game-group-picker__name { min-width:0;flex:1;overflow:hidden;color:var(--screen-text-primary,#222);text-overflow:ellipsis;white-space:nowrap; }
.game-group-picker__check { display:grid;width:21px;height:21px;place-items:center;color:#fff;border:1px solid var(--screen-text-placeholder,#aaa);border-radius:50%; }
.is-selected .game-group-picker__check { background:var(--screen-color-cinnabar,#b3342a);border-color:var(--screen-color-cinnabar,#b3342a); }
.game-group-picker__empty { padding:24px 12px;color:var(--screen-text-secondary,#777);text-align:center; }
.game-group-picker footer { justify-content:flex-end;border-top:1px solid var(--screen-border-hairline,#e6e1d7);border-bottom:0; }
.game-group-picker__cancel,.game-group-picker__submit { min-height:36px;padding:0 14px;border-radius:8px;cursor:pointer; }
.game-group-picker__cancel { color:var(--screen-text-secondary,#666);background:transparent;border:1px solid var(--screen-border-hairline,#ddd); }
.game-group-picker__submit { color:#fff;background:var(--screen-color-cinnabar,#b3342a);border:0;font-weight:700; }
.game-group-picker__submit:disabled { cursor:not-allowed;opacity:.5; }

.is-app { background:var(--bg); padding:0; isolation:isolate }
.is-app .game-group-picker {
  position:relative; width:min(640px,100%); height:100dvh; max-height:100%;
  padding:calc(12px + var(--vx-safe-top)) 16px calc(16px + var(--vx-safe-bottom));
  background:transparent; border:0; box-shadow:none; color:var(--ink);
}
.is-app header,.is-app footer {padding:0; border:0}
.is-app header {position:relative;justify-content:center; min-height:44px}
.is-app header button {position:absolute;left:0;width:44px;height:44px;background:var(--lg-surface);border-radius:50%;box-shadow:var(--lg-depth)}
.is-app footer {margin-top:auto;padding-top:16px}
.is-app footer button {flex:1; min-height:46px; border-radius:24px; color:var(--on);background:var(--lg-surface)}
.is-app .game-group-picker__submit,.is-app .is-selected .game-group-picker__check {background:var(--lg-action);color:white;border:0}
.is-app .game-group-picker__hint {color:var(--sub);padding:18px 4px}
.group-selected {display:flex;justify-content:space-between;margin:0 4px 12px;font-weight:600}
.group-selected span {color:var(--on)}
.is-app .game-group-picker__list {border-radius:24px;box-shadow:var(--lg-depth);background:var(--lg-surface);backdrop-filter:var(--lg-blur)}
.is-app .game-group-picker__row {min-height:62px;background:none;color:var(--ink);border:0}
.is-app .game-group-picker__avatar {background:var(--fill);color:var(--on)}
</style>
