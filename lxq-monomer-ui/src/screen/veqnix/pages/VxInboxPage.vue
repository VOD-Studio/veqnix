<template>
  <div class="vx-page vx-inbox-page">
    <VxTopBar mode="tab" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="搜索" @click="openSearch">
          <VxIcon name="search" :size="20" />
        </VxGlass>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="发起群聊" @click="router.push({ path: '/chat', query: { panel: 'new-chat' } })">
          <VxIcon name="plus" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <h1 class="vx-title vx-tab-title">消息</h1>

    <!-- 未登录 -->
    <VxStateView
      v-if="!auth.isLoggedIn"
      icon="chat"
      :icon-size="180"
      title="登录后看消息"
      desc="私聊、群聊和跨站消息都会汇总在这里"
      primary-label="去登录"
      @primary="router.push({ name: 'UserLogin', query: { redirect: '/chat' } })"
    />

    <!-- 加载骨架 -->
    <div v-else-if="loading" class="vx-inbox-skel">
      <div class="vx-skel-strip">
        <div v-for="i in 5" :key="i" class="vx-skel" style="width: 54px; height: 54px; border-radius: 50%; flex: none;"></div>
      </div>
      <div class="vx-skel" style="height: 152px; border-radius: 28px; margin: 18px 0;"></div>
      <div v-for="i in 5" :key="i" class="vx-skel" style="height: 60px; border-radius: 18px; margin-bottom: 12px;"></div>
    </div>

    <!-- 空状态：AppEmpty 1:1 复刻 -->
    <VxStateView
      v-else-if="!allConversations.length"
      icon="chat"
      :icon-size="196"
      title="还没有人找你"
      desc="先去论坛露个脸，或者拉个群"
    >
      <template #actions>
        <div class="vx-empty-pair">
          <button type="button" class="vx-btn-soft lg" @click="router.push('/forum')">逛论坛</button>
          <button type="button" class="vx-btn-solid" @click="router.push({ path: '/chat', query: { panel: 'new-chat' } })">拉个群</button>
        </div>
      </template>
    </VxStateView>

    <!-- 正常会话列表 -->
    <template v-else>
      <!-- 在线好友横滑条 -->
      <div v-if="onlineFriends.length" class="vx-online-strip">
        <button
          v-for="u in onlineFriends"
          :key="u.userId"
          type="button"
          class="vx-online-item vx-tap"
          @click="u.raw.peerBot ? botProfile.show(u.raw) : openDirectByUser(u.userId)"
        >
          <VxAvatar :src="u.avatar" :name="u.displayName" :size="54" :online="u.online" />
          <span class="vx-caption vx-online-name">{{ u.displayName }}</span>
        </button>
      </div>

      <!-- 最热闹的群大卡片（1:1 复刻 AppInbox 主角卡） -->
      <div
        v-if="featuredGroup"
        class="vx-card-hero vx-featured-group vx-tap"
        @click="openConv(featuredGroup)"
      >
        <div class="vx-fg-copy">
          <h2 class="vx-headline vx-fg-title">{{ featuredGroup.title }}</h2>
          <p class="vx-callout vx-fg-msg">{{ featuredGroup.preview }}</p>
          <p v-if="featuredGroup.typingText" class="vx-caption vx-fg-typing">{{ featuredGroup.typingText }}</p>
          <div class="vx-fg-foot">
            <div v-if="featuredGroup.memberAvatars.length" class="vx-fg-avatars">
              <VxAvatar
                v-for="(m, i) in featuredGroup.memberAvatars.slice(0, 4)"
                :key="i"
                :src="m.avatar"
                :name="m.name"
                :size="28"
                class="vx-fg-av"
              />
            </div>
            <span v-if="featuredGroup.unread > 0" class="vx-fg-pill">{{ featuredGroup.unread }} 条</span>
          </div>
        </div>
        <div class="vx-fg-media">
          <img v-if="featuredGroup.avatarUrl" :src="featuredGroup.avatarUrl" alt="" />
          <div v-else class="vx-fg-art">
            <VxGlassIcon name="chat" :size="56" />
          </div>
        </div>
      </div>

      <!-- 4 个筛选胶囊：全部 / 未读 / 群聊 / 跨站 -->
      <div class="vx-chips vx-inbox-filters" role="tablist" aria-label="会话筛选">
        <button
          v-for="f in filters"
          :key="f.key"
          type="button"
          class="vx-chip"
          :class="{ 'is-active': filter === f.key }"
          @click="filter = f.key"
        >
          {{ f.label }}
        </button>
      </div>

      <!-- 会话列表（不描边、无分割线） -->
      <div v-if="listConversations.length" class="vx-conv-list">
        <button
          v-for="c in listConversations"
          :key="c.key"
          type="button"
          class="vx-conv-row vx-tap"
          @click="openConv(c)"
          @contextmenu.prevent="openConvActions(c)"
        >
          <div v-if="c.isGroup && !c.avatarUrl && c.memberAvatars.length >= 2" class="vx-group-pair">
            <VxAvatar :src="c.memberAvatars[0].avatar" :name="c.memberAvatars[0].name" :size="34" class="vx-gp-a" />
            <VxAvatar :src="c.memberAvatars[1].avatar" :name="c.memberAvatars[1].name" :size="34" class="vx-gp-b" />
          </div>
          <VxAvatar v-else-if="c.peerBot" :src="c.rawAvatar" :name="c.title" :size="52" :online="c.online" @click.stop="botProfile.show(c.raw)" />
          <VxAvatar v-else :src="c.rawAvatar" :name="c.title" :size="52" :online="!c.isGroup && c.online" />

          <div class="vx-conv-copy">
            <div class="vx-conv-top">
              <div class="vx-conv-name-wrap">
                <span class="vx-row-title vx-conv-name">{{ c.title }}</span>
                <span v-if="c.peerBot" class="vx-station-tag">AI</span>
                <span v-if="c.stationTag" class="vx-station-tag">{{ c.stationTag }}</span>
                <VxIcon v-if="c.pinned" name="pin" :size="14" class="vx-pin-ic" />
              </div>
              <span class="vx-caption vx-conv-time">{{ c.timeLabel }}</span>
            </div>
            <div class="vx-conv-bottom">
              <span class="vx-callout vx-conv-preview">{{ c.preview }}</span>
              <span v-if="c.muted && c.unread > 0" class="vx-mute-dot" aria-label="免打扰未读"></span>
              <VxBadge v-else-if="c.unread > 0" :count="c.unread" />
            </div>
          </div>
        </button>
      </div>

      <p v-else class="vx-callout vx-filter-empty">这个分类下暂时没有会话</p>
    </template>

    <!-- 会话长按/操作底部面板（置顶/免打扰/移除） -->
    <VxSheet :open="Boolean(actionTarget)" :title="actionTarget?.title || ''" @close="actionTarget = null">
      <div v-if="actionTarget" class="vx-action-sheet-list">
        <button type="button" class="vx-sheet-action vx-tap" @click="togglePin(actionTarget)">
          <VxIcon name="pin" :size="20" />
          <span>{{ actionTarget.pinned ? '取消置顶' : '置顶会话' }}</span>
        </button>
        <button type="button" class="vx-sheet-action vx-tap" @click="toggleMute(actionTarget)">
          <VxIcon name="settings" :size="20" />
          <span>{{ actionTarget.muted ? '恢复新消息提醒' : '消息免打扰' }}</span>
        </button>
        <button type="button" class="vx-sheet-action is-danger vx-tap" @click="removeConv(actionTarget)">
          <VxIcon name="x" :size="20" />
          <span>从列表移除</span>
        </button>
      </div>
    </VxSheet>
    <BotProfile ref="botProfile" />
  </div>
</template>

<script setup>
import { groupMemberName, groupPreviewText } from '@/screen/entities/im/mentions'
import { mediaPreviewText } from '@/screen/entities/im/media'
import BotProfile from '@/screen/features/im/BotProfile.vue'
import { computed, inject, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import {
  deleteImConversation,
  deleteImGroupConversation,
  muteImConversation,
  muteImGroupConversation,
  pinImConversation,
  pinImGroupConversation
} from '@/screen/entities/im/api'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxBadge from '../components/VxBadge.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const botProfile = ref(null)
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const openSearch = inject('vx-open-search', () => {})

const loading = ref(true)
const filter = ref('all')
const actionTarget = ref(null)

const filters = [
  { key: 'all', label: '全部' },
  { key: 'unread', label: '未读' },
  { key: 'group', label: '群聊' },
  { key: 'federated', label: '跨站' }
]

function formatConvTime(val) {
  if (!val) return ''
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return ''
  const now = new Date()
  if (d.toDateString() === now.toDateString()) {
    return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  }
  const diff = Math.floor((now - d) / 86400000)
  if (diff === 1) return '昨天'
  if (diff < 7) return ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][d.getDay()]
  return `${d.getMonth() + 1}/${d.getDate()}`
}

function summarizePreview(c) {
  const type = c.lastMessageType || c.lastMsgType || 1
  const body = c.lastMessageContent || c.lastMsgContent || c.lastMsgPreview || '打个招呼吧'
  const resolve = (id, fallback, address) => im.groupDisplayName(c.groupId, id, fallback, address)
  const preview = mediaPreviewText(type, body, resolve)
  if (!c.groupId) return preview
  const sender = resolve(c.lastSenderId, c.lastSenderNickName)
  const text = groupPreviewText(preview, type, c.lastMessageMentionList, im.groupMembers[c.groupId], remarks)
  return sender && ![4, 8, 12].includes(Number(type)) ? sender + '：' + text : text
}

const allConversations = computed(() => {
  const list = im.orderedConversations || []
  return list.map((c) => {
    const isGroup = c.chatType === 'group' || c.type === 'group' || Boolean(c.groupId)
    const id = isGroup ? c.groupId : c.conversationId
    const convKey = c.conversationId ?? (isGroup ? `g${id}` : id)
    const title = isGroup
      ? remarks.displayNameOf(c.directPeerUserId, c.groupName || c.name || '群聊')
      : remarks.peerNameOf(c, '好友')
    const rawAvatar = isGroup ? (c.groupAvatar || c.avatar || '') : (c.peerAvatar || c.avatar || '')
    const stationTag = c.federated || c.federatedDirect ? (c.remoteDomain || c.peerDomain || '跨站') : ''
    const memberAvatars = (c.memberPreviews || c.members || []).map((m) => ({
      name: groupMemberName(m, remarks),
      avatar: m.avatar || ''
    }))
    const typingBucket = im.typingByConversation?.[String(convKey)] || {}
    const typingIds = Object.keys(typingBucket).filter((k) => typingBucket[k])
    const typingText = typingIds.length ? (isGroup ? `${typingIds.length} 人正在输入` : '正在输入') : ''
    const online = Boolean(im.presenceKnown && !isGroup && !c.peerBot && c.online)
    return {
      raw: c,
      key: String(convKey ?? (isGroup ? `g:${id}` : `d:${id}`)),
      convKey,
      isGroup,
      id,
      peerUserId: c.peerUserId,
      peerBot: Boolean(c.peerBot),
      title,
      rawAvatar,
      avatarUrl: resolveAvatarUrl(rawAvatar),
      stationTag,
      federated: Boolean(c.federated || c.federatedDirect || stationTag),
      pinned: Boolean(c.pinnedAt || c.pinned),
      muted: Boolean(c.muted || c.notifyMuted),
      unread: Number(c.unreadCount || 0),
      online,
      preview: summarizePreview(c),
      timeLabel: formatConvTime(c.lastMsgTime || c.updateTime),
      memberAvatars,
      typingText
    }
  })
})

const onlineFriends = computed(() => {
  const directs = allConversations.value.filter((c) => !c.isGroup && c.peerUserId && c.online)
  const sorted = [...directs].sort((a, b) => Number(b.online) - Number(a.online))
  return sorted.slice(0, 10).map((c) => ({
    raw: c.raw,
    userId: c.peerUserId,
    displayName: c.title,
    avatar: c.rawAvatar,
    online: c.online
  }))
})

const featuredGroup = computed(() => {
  if (filter.value !== 'all' && filter.value !== 'group') return null
  const groups = allConversations.value.filter((c) => c.isGroup)
  if (!groups.length) return null
  return [...groups].sort((a, b) => (b.unread - a.unread) || (Number(b.pinned) - Number(a.pinned)))[0]
})

const listConversations = computed(() => {
  const fgKey = featuredGroup.value?.key
  return allConversations.value.filter((c) => {
    if (c.key === fgKey && (filter.value === 'all' || filter.value === 'group')) return false
    if (filter.value === 'unread') return c.unread > 0
    if (filter.value === 'group') return c.isGroup
    if (filter.value === 'federated') return c.federated
    return true
  })
})

function openConv(c) {
  if (c.isGroup) router.push({ path: '/chat', query: { groupId: String(c.id) } })
  else if (c.id) router.push({ path: '/chat', query: { conversationId: String(c.id) } })
  else if (c.peerUserId) router.push({ path: '/chat', query: { userId: String(c.peerUserId) } })
}

function openDirectByUser(userId) {
  router.push({ path: '/chat', query: { userId: String(userId) } })
}

function openConvActions(c) {
  actionTarget.value = c
}

async function togglePin(c) {
  const next = !c.pinned
  actionTarget.value = null
  try {
    if (typeof im.setConversationPinned === 'function' && c.convKey != null) {
      await im.setConversationPinned(c.convKey, next)
    } else if (c.isGroup) {
      await pinImGroupConversation(c.id, next)
      await im.loadConversations?.()
    } else {
      await pinImConversation(c.id, next)
      await im.loadConversations?.()
    }
  } catch (err) {
    feedback.error(err?.message || '操作失败')
  }
}

async function toggleMute(c) {
  const next = !c.muted
  actionTarget.value = null
  try {
    if (typeof im.setConversationMuted === 'function' && c.convKey != null) {
      await im.setConversationMuted(c.convKey, next)
    } else if (c.isGroup) {
      await muteImGroupConversation(c.id, next)
      await im.loadConversations?.()
    } else {
      await muteImConversation(c.id, next)
      await im.loadConversations?.()
    }
  } catch (err) {
    feedback.error(err?.message || '操作失败')
  }
}

async function removeConv(c) {
  actionTarget.value = null
  try {
    if (typeof im.deleteConversation === 'function' && c.convKey != null) {
      await im.deleteConversation(c.convKey)
    } else if (c.isGroup) {
      await deleteImGroupConversation(c.id)
      await im.loadConversations?.()
    } else {
      await deleteImConversation(c.id)
      await im.loadConversations?.()
    }
  } catch (err) {
    feedback.error(err?.message || '移除失败')
  }
}

onMounted(async () => {
  if (!auth.isLoggedIn) {
    loading.value = false
    return
  }
  loading.value = !(im.conversations?.length > 0)
  try {
    await im.loadConversations?.()
  } catch { /* fallback to current store */ }
  finally {
    loading.value = false
  }
})
</script>

<style scoped>
.vx-tab-title {
  margin: 0 0 16px;
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-empty-pair {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
  width: 100%;
}

.vx-skel-strip {
  display: flex;
  gap: 14px;
  overflow: hidden;
}

.vx-online-strip {
  display: flex;
  gap: 14px;
  overflow-x: auto;
  scrollbar-width: none;
  margin: 0 -20px 18px;
  padding: 2px 20px;
}
.vx-online-strip::-webkit-scrollbar { display: none; }

.vx-online-item {
  flex: none;
  width: 58px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.vx-online-name {
  max-width: 58px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  color: var(--ink);
}

.vx-featured-group {
  padding: 16px;
  margin-bottom: 18px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 124px;
  gap: 14px;
  align-items: stretch;
  cursor: pointer;
}

.vx-fg-copy {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.vx-fg-title {
  margin: 0 0 6px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-fg-msg {
  margin: 0 0 4px;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-fg-typing {
  margin: 0;
  color: var(--sub);
}

.vx-fg-foot {
  margin-top: auto;
  padding-top: 12px;
  display: flex;
  align-items: center;
  gap: 10px;
}

.vx-fg-avatars {
  display: flex;
  align-items: center;
}

.vx-fg-av {
  margin-left: -6px;
  box-shadow: 0 0 0 2px var(--card);
}
.vx-fg-av:first-child { margin-left: 0; }

.vx-fg-pill {
  display: inline-flex;
  align-items: center;
  height: 24px;
  padding: 0 10px;
  border-radius: 12px;
  background: var(--badge);
  color: var(--badgeT);
  font-size: 12px;
  font-weight: 600;
}

.vx-fg-media {
  width: 124px;
  height: 124px;
  border-radius: 20px;
  overflow: hidden;
  background: var(--fill);
}

.vx-fg-media img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-fg-art {
  width: 100%;
  height: 100%;
  background: linear-gradient(145deg, var(--own), var(--btn));
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-inbox-filters {
  margin-bottom: 10px;
}

.vx-conv-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.vx-conv-row {
  width: 100%;
  padding: 10px 0;
  display: flex;
  align-items: center;
  gap: 14px;
  text-align: left;
}

.vx-group-pair {
  position: relative;
  flex: none;
  width: 52px;
  height: 52px;
}

.vx-gp-a {
  position: absolute;
  left: 0;
  top: 0;
}

.vx-gp-b {
  position: absolute;
  right: 0;
  bottom: 0;
  box-shadow: 0 0 0 2px var(--bg);
}

.vx-conv-copy {
  flex: 1;
  min-width: 0;
}

.vx-conv-top {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 3px;
}

.vx-conv-name-wrap {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.vx-conv-name {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-station-tag {
  flex: none;
  padding: 2px 8px;
  border-radius: 9px;
  background: var(--fill);
  color: var(--sub);
  font-size: 11px;
  line-height: 15px;
  font-weight: 500;
}

.vx-pin-ic {
  color: var(--on);
  flex: none;
}

.vx-conv-time {
  flex: none;
  font-variant-numeric: tabular-nums;
}

.vx-conv-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vx-conv-preview {
  color: var(--sub);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-mute-dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--sub);
  opacity: .55;
  flex: none;
}

.vx-filter-empty {
  text-align: center;
  color: var(--sub);
  padding: 40px 0;
}

.vx-action-sheet-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-sheet-action {
  width: 100%;
  height: 52px;
  padding: 0 16px;
  border-radius: 20px;
  background: var(--card);
  color: var(--ink);
  font-size: 16px;
  font-weight: 500;
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-sheet-action.is-danger {
  color: var(--err);
}
</style>
