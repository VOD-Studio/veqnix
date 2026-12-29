<template>
  <VxSheet fullscreen :open="open" title="站内通知" @close="emit('close')">
    <div class="vx-notify-head">
      <span class="vx-caption">{{ notify.unreadCount ? `${notify.unreadCount} 条未读` : '全部已读' }}</span>
      <button
        type="button"
        class="vx-btn-text vx-notify-readall"
        :disabled="!notify.unreadCount || updatingReadAll"
        @click="markAllRead"
      >
        {{ updatingReadAll ? '更新中…' : '全部已读' }}
      </button>
    </div>

    <div class="vx-notify-list" :aria-busy="notify.loading">
      <div v-if="notify.loading && !notify.loaded" class="vx-notify-skel" role="status">
        <div v-for="i in 3" :key="i" class="vx-skel" style="height: 68px; border-radius: 18px;"></div>
      </div>

      <div v-for="item in notify.items" :key="item.id">
      <button
        type="button"
        class="vx-notify-item vx-tap"
        :class="{ 'is-unread': !item.read, 'is-expanded': expandedId === item.id }"
        :aria-expanded="expandedId === item.id"
        @click="onItemClick(item, false)"
      >
        <div class="vx-ni-top">
          <strong class="vx-row-title vx-ni-title">{{ item.title }}</strong>
          <span v-if="!item.read" class="vx-ni-dot" aria-label="未读">未读</span>
        </div>
        <p v-if="item.content" class="vx-callout vx-ni-content">{{ item.content }}</p>
        <div class="vx-ni-meta">
          <time class="vx-caption">{{ formatTime(item.createTime) }}</time>
          <span class="vx-ni-hint">{{ expandedId === item.id ? '收起明细' : '查看明细' }}</span>
        </div>

        <div v-if="expandedId === item.id" class="vx-ni-changes">
          <div v-for="chg in item.changes || []" :key="chg.label" class="vx-ni-change">
            <span class="vx-caption">{{ chg.label }}</span>
            <span class="vx-ni-vals">
              <span class="vx-ni-old">{{ chg.oldValue }}</span>
              <span aria-hidden="true">→</span>
              <span class="vx-ni-new">{{ chg.newValue }}</span>
            </span>
          </div>
          <p v-if="!destinationOf(item) && !item.changes?.length && !item.content" class="vx-caption" style="margin: 0;">该操作无字段级明细</p>
        </div>
      </button>
      <button v-if="expandedId === item.id && destinationOf(item)" type="button" class="vx-btn-solid" style="width:100%;margin-block:8px" @click="onItemClick(item, true)">{{ destinationOf(item).label }}</button>
      </div>

      <div v-if="notify.listError" class="vx-notify-empty" role="status">
        <p class="vx-callout" style="margin: 0 0 10px; color: var(--sub);">{{ notify.listError }}</p>
        <button type="button" class="vx-btn-soft sm" :disabled="notify.loading" @click="load(!notify.loaded)">重新加载</button>
      </div>
      <p v-else-if="notify.loaded && !notify.items.length && !notify.loading" class="vx-notify-empty vx-caption">
        暂无站内通知
      </p>
    </div>

    <button
      v-if="notify.hasMore && !notify.listError"
      type="button"
      class="vx-btn-soft lg vx-notify-more"
      :disabled="notify.loading"
      @click="load(false)"
    >
      {{ notify.loading ? '通知同步中…' : '加载更多' }}
    </button>
  </VxSheet>
</template>

<script setup>
import { ref, watch } from 'vue'
import { isNavigationFailure, NavigationFailureType, useRouter } from 'vue-router'
import { useNotifyStore } from '@/screen/app/store/notify'
import feedback from '@/utils/feedback'
import VxSheet from './VxSheet.vue'

const props = defineProps({
  open: { type: Boolean, default: false }
})
const emit = defineEmits(['close'])

const router = useRouter()
const notify = useNotifyStore()
const expandedId = ref(null)
const updatingReadAll = ref(false)
let opening = false

const DESTINATIONS = {
  'im-group': { label: '进入群聊', path: '/chat', queryKey: 'groupId' },
  'game-invite': { label: '处理五子棋邀请', path: '/game/gomoku', queryKey: 'invite' },
  game: { label: '查看五子棋对局', path: '/game/gomoku/room/' },
  'ddz-invite': { label: '处理斗地主邀请', path: '/game/ddz', queryKey: 'invite' },
  ddz: { label: '进入斗地主房间', path: '/game/ddz/room/' },
  'nms-invite': { label: '处理牛马杀邀请', path: '/game/nms', queryKey: 'invite' },
  nms: { label: '进入牛马杀房间', path: '/game/nms/room/' },
  'mahjong-invite': { label: '处理麻将邀请', path: '/game/mahjong', queryKey: 'invite' },
  mahjong: { label: '进入麻将房间', path: '/game/mahjong/room/' },
  'werewolf-invite': { label: '处理狼人杀邀请', path: '/game/werewolf', queryKey: 'invite' },
  werewolf: { label: '进入狼人杀房间', path: '/game/werewolf/room/' }
}

function destinationOf(item) {
  return item?.relatedId && Object.hasOwn(DESTINATIONS, item.domain)
    ? DESTINATIONS[item.domain]
    : null
}

function formatTime(val) {
  if (!val) return ''
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return ''
  const mins = Math.floor((Date.now() - d.getTime()) / 60000)
  if (mins < 1) return '刚刚'
  if (mins < 60) return `${mins} 分钟前`
  const hrs = Math.floor(mins / 60)
  if (hrs < 24) return `${hrs} 小时前`
  const days = Math.floor(hrs / 24)
  if (days < 7) return `${days} 天前`
  const sameYear = d.getFullYear() === new Date().getFullYear()
  return `${sameYear ? '' : d.getFullYear() + '/'}${d.getMonth() + 1}/${d.getDate()}`
}

function load(reset = true) {
  return notify.loadList(reset).catch(() => {})
}

async function markAllRead() {
  if (updatingReadAll.value || !notify.unreadCount) return
  updatingReadAll.value = true
  try {
    await notify.markAllRead()
    feedback.success('通知已全部标为已读')
  } catch {
    feedback.error('未能将通知全部标为已读，可重试。')
  } finally {
    updatingReadAll.value = false
  }
}

async function onItemClick(item, navigate) {
  if (opening || updatingReadAll.value) return
  const dest = destinationOf(item)
  if (navigate && dest) {
    opening = true
    const to = dest.queryKey
      ? { path: dest.path, query: { [dest.queryKey]: item.relatedId } }
      : dest.path + encodeURIComponent(item.relatedId)
    try {
      const failure = await router.push(to)
      if (failure && !isNavigationFailure(failure, NavigationFailureType.duplicated)) throw failure
      emit('close')
    } catch {
      feedback.error('暂时无法打开通知目的地，可重试。')
      return
    } finally {
      opening = false
    }
  } else {
    expandedId.value = expandedId.value === item.id ? null : item.id
  }
  if (!item.read) {
    notify.markRead(item.id).catch(() => {
      feedback.error('未能更新已读状态，可再次选择该通知。')
    })
  }
}

watch(() => props.open, (v) => {
  if (v) {
    expandedId.value = null
    if (!notify.loaded || notify.listError) load(true)
  }
})
</script>

<style scoped>
.vx-notify-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.vx-notify-readall {
  min-height: 44px;
  padding: 0 8px;
}

.vx-notify-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-notify-skel {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-notify-item {
  width: 100%;
  text-align: left;
  padding: 14px 16px;
  border-radius: 20px;
  background: var(--fill);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-notify-item.is-unread {
  background: var(--own);
}

.vx-ni-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vx-ni-title {
  flex: 1;
  min-width: 0;
}

.vx-ni-dot {
  flex: none;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--solid);
  color: var(--solidT);
  font-size: 11px;
  font-weight: 700;
}

.vx-ni-content {
  margin: 0;
  color: var(--sub);
}

.vx-ni-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vx-ni-hint {
  font-size: 12px;
  font-weight: 600;
  color: var(--on);
}

.vx-ni-changes {
  margin-top: 6px;
  padding-top: 8px;
  border-top: 1px solid color-mix(in srgb, var(--ink) 10%, transparent);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-ni-change {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.vx-ni-vals {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}

.vx-ni-old {
  color: var(--sub);
  text-decoration: line-through;
}

.vx-ni-new {
  color: var(--ink);
  font-weight: 600;
}

.vx-notify-empty {
  text-align: center;
  padding: 28px 12px;
}

.vx-notify-more {
  width: 100%;
  margin-top: 12px;
}
</style>
