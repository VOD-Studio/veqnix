<template>
  <div class="mention-picker" role="dialog" aria-label="选择要提醒的成员" data-side="top">
    <!-- 群聊输入框键入 @ 触发；群主与管理员可见置顶的“所有人”。 -->
    <div class="mention-picker__search" data-search-field>
      <AppIcon name="search" :size="13" />
      <input ref="searchEl" v-model="keyword" type="text" placeholder="搜索成员" aria-label="搜索成员"
             role="combobox" aria-expanded="true" aria-autocomplete="list" :aria-controls="listId"
             :aria-activedescendant="optionCount ? optionId(activeIndex) : undefined" @keydown="onSearchKey" />
    </div>
    <div :id="listId" ref="list" class="mention-picker__list" role="listbox" aria-label="成员"
         v-sliding-highlight="{ items: '.mention-picker__row', active: '.mention-picker__row.is-active', prioritizeActive: true }">
      <button v-if="canMentionAll && matchesKeyword('所有人')" type="button"
              :id="optionId(0)" role="option" :aria-selected="activeIndex === 0" class="mention-picker__row mention-picker__row--all"
              :class="{ 'is-active': activeIndex === 0 }" @click="emit('pick', { userId: -1, nickName: '所有人' })">
        <span class="mention-picker__all-icon" aria-hidden="true">
          <AppIcon name="users" :size="15" />
        </span>
        <span class="mention-picker__copy">
          <strong>所有人</strong>
          <small>提醒全部群成员</small>
        </span>
      </button>
      <button v-for="(member, index) in filteredMembers" :key="member.userId" type="button"
              :id="optionId(allOffset + index)" role="option" :aria-selected="activeIndex === allOffset + index"
              class="mention-picker__row" :class="{ 'is-active': activeIndex === allOffset + index, 'is-bot': isBotMember(member) }"
              @click="emit('pick', member)">
        <AvatarPendant :name="displayNameOf(member)" :src="member.avatar"
                       :size="30" :frame="imAppearance.appearanceFor(member.userId)?.avatarFrameId" />
        <span class="mention-picker__copy">
          <strong>
            {{ displayNameOf(member) }}
            <em v-if="isBotMember(member)" class="mention-picker__bot-tag">AI</em>
          </strong>
          <small>{{ memberDescription(member) }}</small>
        </span>
      </button>
      <p v-if="!filteredMembers.length && !(canMentionAll && matchesKeyword('所有人'))"
         class="mention-picker__empty">没有匹配的成员</p>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, ref, useId, watch } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AvatarPendant from '@/screen/features/im/AvatarPendant.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { useRemarkStore } from '@/screen/app/store/remark'
import { groupMemberName, isBotMember, publicMentionName } from '@/screen/entities/im/mentions'
import './chat-picker.css'

const props = defineProps({
  /** 在群成员列表（调用方已过滤本人与退出者），含 userId/nickName/avatar/role/online */
  members: { type: Array, default: () => [] },
  /** 群主/管理员可见"所有人"（服务端同权限兜底） */
  canMentionAll: { type: Boolean, default: false },
  /** 触发词：@ 后已键入的过滤串 */
  query: { type: String, default: '' },
  /** 打开时自动聚焦搜索框 */
  autofocus: { type: Boolean, default: true }
})

const emit = defineEmits(['pick', 'close'])
const imAppearance = useImAppearanceStore()
const remarkStore = useRemarkStore()

const keyword = ref('')
const searchEl = ref(null)
const list = ref(null)
const listId = `chat-mentions-${useId()}`
const activeIndex = ref(0)
const optionId = (index) => `${listId}-option-${index}`

// 外部触发词变化（继续在输入框打字）同步为搜索词，并在浮层内输入时双向生效
watch(() => props.query, (value) => { keyword.value = value || '' }, { immediate: true })
watch(keyword, () => { activeIndex.value = 0 })

const filteredMembers = computed(() =>
  props.members.filter((member) => matchesKeyword(member.groupNickname) || matchesKeyword(displayNameOf(member))
    || matchesKeyword(member.nickName) || matchesKeyword(member.userName) || matchesKeyword(member.federationId)
    || (isBotMember(member) && (matchesKeyword('机器人') || matchesKeyword('bot') || matchesKeyword('ai')))))

const allOffset = computed(() =>
  props.canMentionAll && matchesKeyword('所有人') ? 1 : 0)
const optionCount = computed(() => allOffset.value + filteredMembers.value.length)

function matchesKeyword(text) {
  const key = String(keyword.value || '').trim().toLowerCase()
  if (!key) return true
  return String(text || '').toLowerCase().includes(key)
}

function roleTextOf(role) {
  return ({ 1: '群主', 2: '管理员', 3: '成员' })[Number(role)] || '成员'
}

function displayNameOf(member) {
  return groupMemberName(member, remarkStore)
}

function memberDescription(member) {
  if (isBotMember(member)) {
    const domain = member.federationId?.split('@')[1]
    return domain ? `跨站机器人 · ${domain}` : '群智能机器人 · 仅@时唤醒'
  }
  const name = publicMentionName(member)
  const label = member.federationId && name !== displayNameOf(member) ? name : roleTextOf(member.role)
  return [label, member.federationId && '跨站', member.online && '在线'].filter(Boolean).join(' · ')
}

function moveActive(delta) {
  const total = optionCount.value
  if (!total) return false
  activeIndex.value = (activeIndex.value + delta + total) % total
  nextTick(() => {
    const panel = list.value
    const option = panel?.querySelector('[aria-selected="true"]')
    if (!option) return
    const visible = panel.getBoundingClientRect()
    const bounds = option.getBoundingClientRect()
    if (bounds.bottom > visible.bottom) panel.scrollTop += bounds.bottom - visible.bottom
    else if (bounds.top < visible.top) panel.scrollTop -= visible.top - bounds.top
  })
  return true
}

/** 键盘回车选中当前项（所有人占第一槽位） */
function pickActive() {
  if (activeIndex.value === 0 && allOffset.value === 1) {
    emit('pick', { userId: -1, nickName: '所有人' })
    return true
  }
  const member = filteredMembers.value[activeIndex.value - allOffset.value]
  if (!member) return false
  emit('pick', member)
  return true
}

function onSearchKey(event) {
  if (event.isComposing || event.keyCode === 229) return
  if (event.key === 'Escape') {
    event.stopPropagation()
    event.preventDefault()
    emit('close')
  } else if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    event.preventDefault()
    moveActive(event.key === 'ArrowDown' ? 1 : -1)
  } else if (event.key === 'Enter') {
    event.preventDefault()
    pickActive()
  }
}

watch(() => props.members, () => { activeIndex.value = 0 })

if (props.autofocus) {
  nextTick(() => searchEl.value?.focus())
}

defineExpose({ moveActive, pickActive })
</script>

<style scoped>
.mention-picker { display:flex;width:min(268px,calc(100vw - 48px));flex-direction:column;background:var(--screen-bg-card);border:1px solid var(--screen-border-color);border-radius:12px;box-shadow:var(--screen-shadow-elevated);overflow:hidden; }
.mention-picker__search { display:flex;gap:6px;align-items:center;padding:8px 10px;color:var(--screen-text-placeholder);border-bottom:1px solid var(--screen-border-color-light); }
.mention-picker__search:focus-within { border-bottom-color:var(--screen-border-focus); }
.mention-picker__search input { flex:1;min-width:0;color:var(--screen-text-primary);background:transparent;border:0;outline:none;font-size:12px; }
.mention-picker__search input::placeholder { color:var(--screen-text-placeholder); }
.mention-picker__list { --sliding-highlight-background:var(--screen-bg-soft);--sliding-highlight-radius:8px;max-height:224px;padding:6px;overflow-y:auto;overscroll-behavior:contain; }
.mention-picker__row { display:flex;gap:9px;align-items:center;width:100%;padding:6px 8px;background:transparent;border:0;border-radius:8px;cursor:pointer;text-align:left; }
.mention-picker__row.is-active { box-shadow:inset 2px 0 var(--screen-color-accent); }
.mention-picker__copy { display:flex;min-width:0;flex:1;flex-direction:column;gap:1px; }
.mention-picker__copy strong { display:inline-flex;align-items:center;gap:5px;overflow:hidden;color:var(--screen-text-primary);font-size:12px;font-weight:600;text-overflow:ellipsis;white-space:nowrap; }
.mention-picker__bot-tag { flex:0 0 auto;padding:1px 5px;border-radius:4px;font-size:9px;font-style:normal;font-weight:700;letter-spacing:.04em;color:var(--screen-color-primary);background:var(--screen-color-primary-soft);border:1px solid color-mix(in srgb, var(--screen-color-primary) 35%, transparent); }
.mention-picker__row.is-bot { background:color-mix(in srgb, var(--screen-color-primary) 4%, transparent); }
.mention-picker__copy small { overflow:hidden;color:var(--screen-text-placeholder);font-size:10px;text-overflow:ellipsis;white-space:nowrap; }
/* "所有人"置顶行的图标位（与成员头像同尺寸的圆形底） */
.mention-picker__all-icon { display:grid;width:30px;height:30px;flex:0 0 auto;place-items:center;color:var(--screen-color-primary);background:var(--screen-color-primary-soft);border-radius:50%; }
.mention-picker__row--all .mention-picker__copy strong { color:var(--screen-color-primary); }
.mention-picker__empty { padding:22px 10px;color:var(--screen-text-placeholder);font-size:11px;text-align:center; }
@media (any-pointer: coarse) {
  .mention-picker__row { min-height:48px; }
  .mention-picker__copy strong { font-size:14px; }
  .mention-picker__copy small { font-size:12px; }
}
</style>
