<template>
  <!-- 选择对手弹窗：全平台用户搜索单选（数据源复用 /api/im/users，与 IM 拉群选人同源） -->
  <Teleport to="body">
    <div v-if="visible" class="screen-scope opponent-picker__mask" @keydown.esc.stop="close" @mousedown.self="close">
      <div class="opponent-picker" role="dialog" v-game-dialog aria-modal="true" tabindex="-1" aria-label="选择对战对手">
        <header class="opponent-picker__header">
          <strong>邀请对战 · {{ gameName }}<i v-if="multiple" class="opponent-picker__multi-count">已选 {{ selectedUsers.length }}<template v-if="maxCount">/{{ maxCount }}</template></i></strong>
          <button type="button" aria-label="关闭" @click="close">
            <AppIcon name="close" :size="15" />
          </button>
        </header>

        <label class="opponent-picker__search" data-search-field>
          <AppIcon name="search" :size="15" />
          <input v-model="keyword" type="search" maxlength="30" placeholder="搜索昵称或账号" />
        </label>

        <div class="opponent-picker__list"
             v-sliding-highlight="{ items: '.opponent-picker__user', selected: multiple ? undefined : '.opponent-picker__user[aria-pressed=true]' }">
          <div v-if="loading && !users.length" class="opponent-picker__hint tech-loading tech-loading--inline">用户同步中…</div>
          <button v-for="user in users" :key="user.userId" type="button" class="opponent-picker__user"
                  :class="{ 'is-checked': isChecked(user) }" :aria-pressed="isChecked(user)" @click="pick(user)">
            <AppAvatar class="is-clickable" :name="user.remark || user.nickName || user.userName"
                       :src="user.avatar" :size="36"
                       title="查看资料卡" @click.stop="openProfileCard(user.userId, $event)" />
            <span class="opponent-picker__user-copy">
              <strong>{{ user.remark || user.nickName || user.userName }}</strong>
              <small>@{{ user.userName }}</small>
            </span>
            <i class="opponent-picker__check"><AppIcon v-if="isChecked(user)" name="check" :size="13" /></i>
          </button>
          <p v-if="!loading && !users.length" class="opponent-picker__hint">
            {{ keyword ? '没有找到匹配用户' : '暂无可邀请的用户' }}
          </p>
          <button v-if="hasMore" type="button" class="opponent-picker__more" :disabled="loading" @click="loadMore">
            {{ loading ? '用户同步中…' : '加载更多用户' }}
          </button>
        </div>

        <footer class="opponent-picker__footer">
          <button type="button" class="opponent-picker__cancel" @click="close">取消</button>
          <button type="button" class="opponent-picker__submit" :disabled="!canSubmit || submitting" @click="submit">
            {{ submitting ? '发送中…' : submitText }}
          </button>
        </footer>
      </div>
    </div>
  </Teleport>
</template>

<script setup>
import { vGameDialog } from '@/screen/features/game/gameDialog'
import './lobby.css'
import feedback from '@/utils/feedback'
import { computed, ref, watch } from 'vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { fetchImUsers } from '@/screen/entities/im/api'
import { openProfileCard } from '@/screen/features/im/profileCard'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const props = defineProps({
  visible: { type: Boolean, default: false },
  gameName: { type: String, default: '五子棋' },
  /** 确认按钮文案（gomoku=创建房间并邀请；ddz 房间页=发送邀请） */
  submitText: { type: String, default: '创建房间并邀请' },
  /** 多选模式（斗地主多人邀请）：可勾选多个用户，picked 事件回数组 */
  multiple: { type: Boolean, default: false },
  /** 多选上限（0=不限；斗地主=剩余空位数） */
  maxCount: { type: Number, default: 0 }
})
const emit = defineEmits(['close', 'picked'])

const keyword = ref('')
const users = ref([])
const selected = ref(null)
/** 多选模式已勾选用户（picked 回数组） */
const selectedList = ref([])
const loading = ref(false)
const submitting = ref(false)
const hasMore = ref(false)
const pageNum = ref(1)
let searchTimer

async function search(page = 1) {
  loading.value = true
  try {
    const result = await fetchImUsers({ keyword: keyword.value.trim() || undefined, pageNum: page, pageSize: 30 })
    pageNum.value = Number(result?.pageNum || page)
    hasMore.value = Boolean(result?.hasMore)
    users.value = page === 1 ? (result?.records || []) : [...users.value, ...(result?.records || [])]
  } catch (error) {
    feedback.error(error)
  } finally {
    loading.value = false
  }
}

function loadMore() {
  search(pageNum.value + 1)
}

watch(keyword, () => {
  window.clearTimeout(searchTimer)
  searchTimer = window.setTimeout(() => search(1), 260)
})

watch(() => props.visible, (value) => {
  if (!value) return
  keyword.value = ''
  selected.value = null
  selectedList.value = []
  users.value = []
  search(1)
})

function close() {
  if (submitting.value) return
  emit('close')
}

const selectedUsers = computed(() => selectedList.value)
const canSubmit = computed(() => (props.multiple ? selectedList.value.length > 0 : !!selected.value))

function isChecked(user) {
  if (props.multiple) return selectedList.value.some((item) => item.userId === user.userId)
  return selected.value?.userId === user.userId
}

/** 单选=点谁选谁；多选=勾选/取消（超上限提示并拦截） */
function pick(user) {
  if (!props.multiple) {
    selected.value = user
    return
  }
  const index = selectedList.value.findIndex((item) => item.userId === user.userId)
  if (index >= 0) {
    selectedList.value.splice(index, 1)
    return
  }
  if (props.maxCount > 0 && selectedList.value.length >= props.maxCount) {
    feedback.warning(`最多选择 ${props.maxCount} 位玩家`)
    return
  }
  selectedList.value.push(user)
}

function submit() {
  if (!canSubmit.value || submitting.value) return
  submitting.value = true
  emit('picked', props.multiple ? [...selectedList.value] : selected.value)
  submitting.value = false
}
</script>

<style scoped>
.opponent-picker__mask { position:fixed;inset:0;z-index:9000;display:grid;place-items:center;padding:18px;background:rgba(26,26,26,.42); }
.opponent-picker { display:flex;width:min(410px,100%);max-height:min(560px,100%);flex-direction:column;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:14px;box-shadow:var(--screen-shadow-elevated,0 18px 48px rgba(26,26,26,.25));overflow:hidden; }
.opponent-picker__header { display:flex;padding:15px 18px 11px;align-items:center;justify-content:space-between;border-bottom:1px solid var(--screen-border-hairline); }
.opponent-picker__header strong { font-size:15px;font-weight:700;color:var(--screen-text-primary); }
.opponent-picker__multi-count { margin-left:8px;padding:2px 8px;color:var(--screen-color-cinnabar);background:var(--screen-color-cinnabar-soft);border-radius:999px;font-size:11px;font-style:normal;font-weight:700; }
.opponent-picker__header button { display:grid;width:26px;height:26px;place-items:center;color:var(--screen-text-muted);background:transparent;border:0;border-radius:6px;cursor:pointer; }
.opponent-picker__header button:hover { color:var(--screen-text-primary);background:var(--screen-bg-hover,rgba(26,26,26,.06)); }
.opponent-picker__search { display:flex;min-height:36px;margin:12px 18px 6px;padding:0 10px;align-items:center;gap:7px;color:var(--screen-text-secondary);background:var(--screen-bg-wash);border:1px solid var(--screen-border-hairline);border-radius:8px; }
.opponent-picker .opponent-picker__search:focus-within { border-color:var(--screen-border-focus); }
.opponent-picker__search input { min-width:0;flex:1;color:var(--screen-text-primary);background:transparent;border:0;outline:0;font-size:12px; }
.opponent-picker__list { --sliding-highlight-background:var(--screen-bg-hover);--sliding-highlight-radius:8px;--sliding-selected-background:var(--screen-color-cinnabar-soft);--sliding-selected-radius:var(--sliding-highlight-radius);min-height:0;flex:1;padding:2px 10px 10px;overflow-y:auto; }
.opponent-picker__user { display:flex;width:100%;min-height:52px;padding:7px 8px;align-items:center;gap:10px;background:transparent;border:0;border-radius:8px;cursor:pointer;text-align:left; }
.opponent-picker__user .app-avatar.is-clickable { cursor:pointer; }
.opponent-picker__user-copy { display:flex;min-width:0;flex:1;flex-direction:column; }
.opponent-picker__user-copy strong { overflow:hidden;color:var(--screen-text-primary);font-size:12px;text-overflow:ellipsis;white-space:nowrap; }
.opponent-picker__user-copy small { color:var(--screen-text-placeholder);font-size:10px; }
.opponent-picker__check { transition:none;display:grid;width:20px;height:20px;flex:0 0 auto;place-items:center;color:var(--game-on-accent);border:1.5px solid var(--screen-text-placeholder);border-radius:50%; }
.opponent-picker__user.is-checked .opponent-picker__check { background:var(--screen-color-cinnabar);border-color:var(--screen-color-cinnabar); }
.opponent-picker__hint { padding:22px 12px;color:var(--screen-text-secondary);font-size:12px;text-align:center; }
.opponent-picker__more { width:100%;min-height:36px;color:var(--game-accent);background:transparent;border:0;font-size:12px;cursor:pointer; }
.opponent-picker__footer { display:flex;padding:12px 18px;justify-content:flex-end;gap:9px;border-top:1px solid var(--screen-border-hairline); }
.opponent-picker__cancel { min-height:36px;padding:0 16px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline);border-radius:8px;font-size:12px;cursor:pointer; }
.opponent-picker__submit { min-height:36px;padding:0 18px;color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border:0;border-radius:8px;font-size:12px;font-weight:700;cursor:pointer; }
.opponent-picker__submit:disabled { cursor:not-allowed;opacity:.5; }
.opponent-picker__submit:not(:disabled):hover { background:var(--screen-color-cinnabar-hover); }

/* 管理端暗黑模式（html.dark）下浮层适配 */
html.dark .opponent-picker { color:var(--screen-text-primary);background:var(--screen-bg-card);border-color:var(--screen-border-color); }
html.dark .opponent-picker__header strong,
html.dark .opponent-picker__user-copy strong { color:var(--screen-text-primary); }
html.dark .opponent-picker__search { color:var(--screen-text-regular);background:var(--screen-bg-page);border-color:var(--screen-border-color); }
html.dark .opponent-picker__cancel { color:var(--screen-text-regular);border-color:var(--screen-border-color); }
</style>
