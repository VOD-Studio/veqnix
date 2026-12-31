<template>
  <aside ref="sidebarRoot" v-swipe-tabs="'.chat-sidebar__tabs'" class="chat-sidebar" aria-label="即时协作列表">
    <header class="chat-sidebar__header">
      <div>
        <h1 ref="listHeading" tabindex="-1">
          <AppAvatar v-if="yundu && auth.isLoggedIn" :name="auth.displayName" :src="auth.userInfo?.avatar" :size="31" />
          {{ phoneList ? '消息' : '即时协作' }}
        </h1>
        <span v-if="unreadTotal" class="chat-sidebar__total" :aria-label="`${unreadTotal} 条未读消息`">
          <span :key="unreadTotal" class="chat-sidebar__count">{{ badge(unreadTotal) }}</span><span class="chat-sidebar__total-label"> 条未读</span>
        </span>
        <p v-if="connectionLabel" class="chat-sidebar__connection" :class="`is-${connectionState}`" role="status">{{ connectionLabel }}</p>
      </div>
      <div v-if="inApp && phoneList" class="chat-sidebar__header-actions">
        <button type="button" class="chat-sidebar__tool" aria-label="查看联系人" @click="$emit('tab', 'contacts')"><AppIcon name="users" :size="20" /></button>
        <button ref="quickTrigger" type="button" class="chat-sidebar__tool" aria-label="快捷操作" aria-haspopup="dialog"
                :aria-expanded="quickOpen" @click="quickOpen = true"><AppIcon name="plus" :size="22" /></button>
      </div>
      <div v-else class="chat-sidebar__header-actions">
        <button v-if="canEditAppearance" type="button" class="chat-sidebar__tool" title="聊天外观"
                aria-label="聊天外观" aria-haspopup="dialog" @click="$emit('appearance', $event)">
          <AppIcon name="palette" :size="19" />
        </button>
        <button type="button" class="chat-sidebar__tool" title="消息收藏" aria-label="消息收藏"
                @click="$emit('favorites', $event.currentTarget)">
          <AppIcon name="bookmark" :size="19" />
        </button>
        <button type="button" class="chat-sidebar__tool" title="发起群聊" aria-label="发起群聊"
                @click="$emit('create-group')">
          <AppIcon name="group-add" :size="20" />
        </button>
        <button type="button" class="chat-sidebar__tool" title="聊天设置" aria-label="聊天设置"
                aria-haspopup="dialog" :aria-expanded="settingsOpen" @click="$emit('settings', $event.currentTarget)">
          <AppIcon name="sliders" :size="19" />
        </button>
        <button v-if="phoneList" class="chat-sidebar__tool chat-sidebar__nav-btn" type="button" aria-label="打开导航" @click="more.emit($event.currentTarget)">
          <AppIcon name="grid" :size="20" />
        </button>
      </div>
    </header>

    <div class="chat-sidebar__search" data-search-field role="search">
      <AppIcon name="search" :size="16" />
      <input :value="keyword" type="search" maxlength="30" autocomplete="off" :aria-label="searchLabel"
             :placeholder="searchLabel" @input="$emit('search', $event.target.value)" />
      <button v-if="keyword" type="button" aria-label="清空搜索" @click="$emit('search', '')">
        <AppIcon name="close" :size="14" />
      </button>
    </div>

    <nav v-sliding-highlight="tabHighlight" class="chat-sidebar__tabs" aria-label="切换协作列表">
      <template v-if="compactTabs">
        <button v-for="item in filters" :key="item.id" type="button"
                :class="{ 'is-active': activeTab === 'conversations' && filter === item.id }"
                :aria-pressed="activeTab === 'conversations' && filter === item.id" @click="selectInbox(item.id)">{{ item.label }}</button>
      </template>
      <button v-else type="button" :class="{ 'is-active': activeTab === 'conversations' }"
              :aria-pressed="activeTab === 'conversations'" @click="$emit('tab', 'conversations')">会话</button>
      <button type="button" :class="{ 'is-active': activeTab === 'contacts' }"
              :aria-pressed="activeTab === 'contacts'" @click="$emit('tab', 'contacts')">联系人</button>
    </nav>

    <div v-sliding-highlight="{ items: '.conversation-entry, .contact-item', selected: '.conversation-entry.is-active' }"
         class="chat-sidebar__content">
      <template v-if="activeTab === 'conversations'">
        <p v-if="keyword" class="chat-sidebar__label">{{ displayedConversations.length ? '匹配的会话' : '没有匹配的会话' }}</p>
        <div v-else-if="conversations.length && !compactTabs" v-sliding-highlight="tabHighlight" class="chat-sidebar__filters" role="group" aria-label="筛选会话">
          <button v-for="item in filters" :key="item.id" type="button" :aria-pressed="filter === item.id"
                  @click="filter = item.id">{{ item.label }}</button>
        </div>
        <div v-if="conversationError && !loadingConversations" class="chat-sidebar__empty" role="status">
          <p>{{ conversationError }}</p>
          <AppButton type="plain" class="chat-sidebar__retry" @click="$emit('retry-conversations')">重新加载</AppButton>
        </div>
        <div v-if="loadingConversations && !conversations.length" class="chat-sidebar__loading tech-loading" role="status">会话同步中…</div>
        <div v-for="item in displayedConversations" :key="item.conversationId" class="conversation-entry"
             :class="{ 'is-active': isCurrent(item), 'is-pinned': item.pinnedAt }">
          <button type="button" class="conversation-item" data-no-scene-pulse :class="{ 'is-active': isCurrent(item), 'is-unread': item.unreadCount }"
                  :data-conversation-id="item.conversationId" :aria-current="isCurrent(item) ? 'true' : undefined"
                  aria-haspopup="menu" :aria-expanded="menuItem?.conversationId === item.conversationId"
                  @contextmenu.stop.prevent="onConversationContextMenu(item, $event)"
                  @keydown="onConversationKeydown(item, $event)"
                  @pointerdown="startConversationPress(item, $event)" @pointermove="moveConversationPress"
                  @pointerup="finishConversationPress" @pointercancel="finishConversationPress"
                  @pointerleave="cancelConversationPress" @click.capture="suppressLongPressClick(item, $event)"
                  @click="$emit('select', item.conversationId)">
            <span v-if="isFederatedDirectConversation(item)" class="contact-item__avatar">
              <AvatarPendant :name="conversationName(item)" :src="item.groupAvatar" :size="45"
                             :grayscale="!item.online && !item.federation?.archived" />
            </span>
            <span v-else-if="item.chatType === 'group'" class="contact-item__avatar is-profile conversation-item__group-avatar"
                  title="查看群资料" @click.stop="$emit('group-profile', item.groupId, $event)">
              <GroupAvatar :name="item.groupName" :src="item.groupAvatar"
                           :members="item.memberAvatarList" :size="45" />
              <span v-if="item.announcementUnread" class="conversation-item__announcement"
                    role="img" aria-label="有新公告" title="有新公告"></span>
            </span>
            <span v-else class="contact-item__avatar is-profile" title="查看资料"
                  v-shared="{ name: MOMENT_AVATAR_NAME, id: item.peerUserId, instance: `chat-row:${item.conversationId}` }"
                  @click.stop="item.peerBot ? botProfile.show(item) : $emit('profile', item.peerUserId, $event)">
              <BotPortrait v-if="item.peerBot && !item.peerAvatar" :name="conversationName(item)" :size="45" />
              <AvatarPendant v-else :name="conversationName(item)" :src="item.peerAvatar" :size="45" :grayscale="!item.online"
                             :frame="imAppearance.appearanceFor(item.peerUserId)?.avatarFrameId" />
            </span>
            <span class="conversation-item__copy">
              <span class="conversation-item__top">
                <strong>{{ conversationName(item) }}<span v-if="item.peerBot" class="conversation-item__bot-tag">AI</span><em v-if="item.chatType === 'group' && !isFederatedDirectConversation(item)"
                  class="conversation-item__member-count">({{ item.memberCount || 0 }})</em></strong>
                <span class="conversation-item__meta">
                  <span v-if="item.pinnedAt" class="conversation-item__pin" role="img" aria-label="已置顶" title="已置顶">
                    <AppIcon name="pin" :size="13" />
                  </span>
                  <span v-if="item.notifyMuted" class="conversation-item__muted" role="img" aria-label="已开启免打扰" title="已开启免打扰">
                    <AppIcon name="bell-off" :size="13" />
                  </span>
                  <time>{{ shortTime(item.lastMessageTime) }}</time>
                </span>
              </span>
              <span class="conversation-item__bottom">
                <ImPresence v-if="item.chatType !== 'group' || (isFederatedDirectConversation(item) && !item.federation?.archived)" :online="Boolean(item.online)" :away="item.away" :bot="item.peerBot" />
                <span v-if="isFederatedDirectConversation(item)" class="conversation-item__direct">跨站私聊</span>
                <em v-if="hasMention(item)" class="conversation-item__at-me">@我</em>
                <small>{{ hasDraft(item) ? '草稿' : previewText(item) }}</small>
                <b v-if="item.unreadCount" :class="{ 'is-muted': item.notifyMuted }" :aria-label="`${item.unreadCount} 条未读`">{{ badge(item.unreadCount) }}</b>
              </span>
            </span>
          </button>
        </div>
        <p v-if="!keyword && conversations.length && !displayedConversations.length" class="chat-sidebar__empty">
          {{ filter === 'mentions' ? '暂无未读的 @我 消息' : '暂无未读会话' }}
        </p>
        <div v-if="!keyword && !conversationError && !loadingConversations && !conversations.length" class="chat-sidebar__empty">
          <p>还没有会话</p>
          <button type="button" class="chat-sidebar__empty-action" @click="$emit('tab', 'contacts')">
            <AppIcon name="message" :size="14" />
            找联系人开聊
          </button>
        </div>
      </template>

      <div v-if="activeTab === 'contacts'" v-sliding-highlight="tabHighlight" class="chat-sidebar__filters" role="group" aria-label="联系人分类">
        <button type="button" :aria-pressed="contactKind === 'friends'" @click="$emit('contact-kind', 'friends')">好友</button>
        <button type="button" :aria-pressed="contactKind === 'groups'" @click="$emit('contact-kind', 'groups')">群聊</button>
      </div>

      <template v-if="showGroups">
        <div v-if="groupContactError" class="chat-sidebar__empty" role="status">
          <p>{{ groupContactError }}</p>
          <AppButton type="plain" class="chat-sidebar__retry" @click="$emit('retry-group-contacts')">重新加载</AppButton>
        </div>
        <div v-else-if="loadingGroupContacts" class="chat-sidebar__loading tech-loading" role="status">群聊同步中…</div>
        <button v-for="group in matchingGroups" :key="group.groupId" type="button" class="contact-item" data-no-scene-pulse
                @click="$emit('start-group', group.groupId)">
          <GroupAvatar class="contact-item__avatar" :name="group.groupName" :src="group.groupAvatar"
                       :members="group.memberAvatarList" :size="43" />
          <span class="contact-item__copy">
            <strong>{{ group.groupName }}</strong>
            <small>{{ group.memberCount || 0 }} 位成员</small>
          </span>
          <AppIcon name="message" :size="17" />
        </button>
        <p v-if="!loadingGroupContacts && !groupContactError && !matchingGroups.length" class="chat-sidebar__empty">
          {{ keyword ? '没有匹配的群聊' : '还没有加入群聊' }}
        </p>
      </template>

      <template v-else-if="keyword || activeTab === 'contacts'">
        <p v-if="activeTab === 'conversations'" class="chat-sidebar__label">匹配的好友</p>
        <div v-if="loadingUsers && !users.length" class="chat-sidebar__loading tech-loading">
          {{ keyword ? '搜索结果同步中…' : '好友同步中…' }}
        </div>
        <div v-for="user in users" :key="user.userId" class="contact-row">
          <button type="button" class="contact-item" data-no-scene-pulse
                  @click="$emit('start', user.userId)">
            <span class="contact-item__avatar is-profile" title="查看资料"
                  v-shared="{ name: MOMENT_AVATAR_NAME, id: user.userId, instance: `chat-contact:${user.userId}` }"
                  @click.stop="user.bot ? botProfile.show(user) : $emit('profile', user.userId, $event)">
              <BotPortrait v-if="user.bot && !user.avatar" :name="contactName(user)" :size="43" />
              <AvatarPendant v-else :name="contactName(user)" :src="user.avatar" :size="43" :grayscale="!user.online"
                             :frame="imAppearance.appearanceFor(user.userId)?.avatarFrameId" />
            </span>
            <span class="contact-item__copy">
              <strong>{{ contactName(user) }}<span v-if="user.bot" class="conversation-item__bot-tag">AI</span></strong>
              <span class="contact-item__meta">
                <ImPresence :online="user.online" :away="user.away" :bot="user.bot" />
                <small>{{ user.bot ? '全局 AI 好友' : `@${user.userName}` }}</small>
              </span>
            </span>
            <AppIcon v-if="!canInvite(user)" name="message" :size="17" />
          </button>
          <QqInviteButton v-if="canInvite(user)" class="contact-row__invite" :peer="user" />
        </div>
        <p v-if="!loadingUsers && !users.length" class="chat-sidebar__empty">
          {{ keyword ? '没有匹配的好友' : '暂无可联系的好友' }}
        </p>
        <button v-if="userHasMore" class="chat-sidebar__more" :class="{ 'tech-loading tech-loading--inline': loadingUsers }"
                type="button" :disabled="loadingUsers" @click="$emit('more-users')">{{ loadingUsers ? '好友同步中…' : '加载更多好友' }}</button>
      </template>
    </div>

    <YunduArt v-if="yundu" scene="river" class="yd-chat-river" />
    <Teleport v-if="menu && menuItem" :to="menu.document.body">
      <div ref="menuElement" v-sliding-highlight="{ items: 'button' }" class="portal-overlay conversation-menu" role="menu" tabindex="-1"
           :aria-label="`${conversationName(menuItem)}的会话操作`" :style="menuStyle" @keydown="onMenuKeydown">
        <button type="button" role="menuitem" tabindex="-1" :disabled="pinning.has(String(menuItem.conversationId))"
                @click="runMenuAction('pin-conversation')">
          <AppIcon name="pin" :size="16" /> {{ menuItem.pinnedAt ? '取消置顶' : '置顶会话' }}
        </button>
        <button type="button" role="menuitem" tabindex="-1" @click="runMenuAction('mute-conversation')">
          <AppIcon :name="menuItem.notifyMuted ? 'bell' : 'bell-off'" :size="16" /> {{ menuItem.notifyMuted ? '取消免打扰' : '消息免打扰' }}
        </button>
        <QqInviteButton v-if="canInvite(menuItem)" :peer="menuItem" variant="menu" role="menuitem" tabindex="-1"
                        @start="closeMenu(true)" />
        <button type="button" role="menuitem" tabindex="-1" class="conversation-menu__danger" :disabled="deleting"
                @click="runMenuAction('delete-conversation')">
          <AppIcon name="trash" :size="16" /> 删除会话
        </button>
      </div>
    </Teleport>
    <AppModal v-if="inApp && phoneList" v-model="quickOpen" title="快捷操作" placement="sheet" @closed="finishQuick">
      <div class="quick-list">
        <button v-for="action in quickActions" :key="action.key" type="button" @click="chooseQuick(action.key)">
          <AppIcon :name="action.icon" :size="23" />{{ action.title }}
        </button>
      </div>
      <button class="quick-nav" type="button" @click="chooseQuick('nav')"><AppIcon name="grid" :size="19" />打开导航</button>
    </AppModal>
    <AppModal v-if="inApp && phoneList" v-model="directOpen" title="跨站私聊" placement="sheet">
      <form class="direct-form" @submit.prevent="submitAddress">
        <label for="chat-direct-address">跨站地址</label>
        <input id="chat-direct-address" :disabled="directPending" @input="directError = ''" v-model.trim="address" placeholder="账号@站点" maxlength="200" autocomplete="off" />
        <p v-if="directError" role="alert">{{ directError }}</p>
        <p v-else>也可在共同跨站群的成员列表中选择对方。</p>
        <AppButton :disabled="!validAddress || directPending" native-type="submit" @click.prevent="submitAddress">{{ directPending ? '正在连接…' : directError ? '重试' : '发起私聊' }}</AppButton>
      </form>
    </AppModal>
    <BotProfile ref="botProfile" />
  </aside>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import { useAuthStore } from '@/screen/app/store/auth'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import BotProfile from '@/screen/features/im/BotProfile.vue'
import { canInvite } from './qqInvite'
import QqInviteButton from './QqInviteButton.vue'
import { vSwipeTabs } from '@/screen/shared/swipeTabs'
import { inApp } from '@/screen/shared/native'
import { useMediaQuery, useEventBus } from '@vueuse/core'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AvatarPendant from '@/screen/features/im/AvatarPendant.vue'
import BotPortrait from '@/screen/features/im/BotPortrait.vue'
import GroupAvatar from '@/screen/features/im/GroupAvatar.vue'
import ImPresence from '@/screen/features/im/ImPresence.vue'
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
const botProfile = ref(null)
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { mediaPreviewText } from '@/screen/entities/im/media'
import { groupPreviewText } from '@/screen/entities/im/mentions'
import { useImStore } from '@/screen/app/store/im'
import { isFederatedDirectConversation } from '@/screen/entities/im/federation'
import { useRemarkStore } from '@/screen/app/store/remark'
import { conversationDraftKey, readConversationDraft } from '@/screen/features/im/drafts'
import { MOMENT_AVATAR_NAME } from '@/screen/shared/motion/viewTransition/scopes'
import { vShared } from '@/screen/shared/motion/viewTransition/sharedElement'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const phone = useMediaQuery('(max-width: 767px)')
const more = useEventBus('portal:more')
const phoneList = computed(() => phone.value && props.windowMode === 'full')
const props = defineProps({
  requestDirect: Function,
  canEditAppearance: Boolean,
  settingsOpen: Boolean,
  activeTab: { type: String, default: 'conversations' },
  windowMode: { type: String, default: 'full' },
  contactKind: { type: String, default: 'friends' },
  conversations: { type: Array, default: () => [] },
  users: { type: Array, default: () => [] },
  groups: { type: Array, default: () => [] },
  keyword: { type: String, default: '' },
  // 单聊为数字会话ID，群聊为 `g${groupId}` 字符串键
  activeId: { type: [Number, String], default: null },
  accountId: { type: [Number, String], default: null },
  unreadTotal: { type: Number, default: 0 },
  connectionState: { type: String, default: 'disconnected' },
  connectionLabel: { type: String, default: '' },
  loadingConversations: { type: Boolean, default: false },
  conversationError: { type: String, default: '' },
  loadingGroupContacts: { type: Boolean, default: false },
  groupContactError: { type: String, default: '' },
  loadingUsers: { type: Boolean, default: false },
  userHasMore: { type: Boolean, default: false },
  deleting: { type: Boolean, default: false },
  pinning: { type: Set, default: () => new Set() }
})

const emit = defineEmits(['appearance', 'settings', 'search', 'select', 'start', 'start-group', 'more-users', 'tab', 'contact-kind', 'create-group', 'profile',
  'group-profile', 'retry-conversations', 'retry-group-contacts', 'pin-conversation', 'mute-conversation', 'delete-conversation', 'favorites'])
const imAppearance = useImAppearanceStore()
const auth = useAuthStore()
const yundu = useYundu()
const im = useImStore()

const quickTrigger = ref(null)
const quickOpen = ref(false)
const directOpen = ref(false)
const directPending = ref(false)
const directError = ref('')
const address = ref('')
const validAddress = computed(() => /^[^@\s]+@[^@\s]+$/.test(address.value))
const quickActions = computed(() => [
  { key:'private', title:'发起私聊', icon:'users' },
  { key:'create-group', title:'发起群聊', icon:'group-add' },
  { key:'direct', title:'跨站私聊', icon:'link' },
  { key:'favorites', title:'消息收藏', icon:'bookmark' },
  ...(props.canEditAppearance ? [{ key:'appearance', title:'聊天外观', icon:'palette' }] : []),
  { key:'settings', title:'聊天设置', icon:'sliders' }
])
let pendingAction = ''
function chooseQuick(key) {
  pendingAction = key
  quickOpen.value = false
}
function finishQuick() {
  const key = pendingAction
  pendingAction = ''
  const trigger = quickTrigger.value
  if (!trigger || !key) return
  trigger.focus({preventScroll:true})
  if (key === 'private') {
    emit('tab','contacts')
    emit('contact-kind','friends')
    nextTick(() => sidebarRoot.value?.querySelector('input[type=search]')?.focus())
  } else if (key === 'direct') {
    directError.value = ''
    address.value = ''
    directOpen.value = true
  } else if (key === 'nav') more.emit(trigger)
  else if (key === 'appearance') emit('appearance', {currentTarget:trigger})
  else if (key === 'create-group') emit('create-group')
  else emit(key, trigger)
}
async function submitAddress() {
  if (!validAddress.value || !directOpen.value || directPending.value) return
  directPending.value = true
  directError.value = ''
  try {
    directError.value = await props.requestDirect(address.value) || ''
    if (!directError.value) directOpen.value = false
  } finally {
    directPending.value = false
  }
}
const sidebarRoot = ref(null)
const listHeading = ref(null)
const tabHighlight = { items: 'button', selected: 'button[aria-pressed="true"]' }
const isCurrent = (item) => String(item.conversationId) === String(props.activeId)
const compactTabs = computed(() => inApp && phoneList.value && !props.keyword && props.conversations.length > 0)
function selectInbox(id) {
  filter.value = id
  if (props.activeTab !== 'conversations') emit('tab', 'conversations')
}
const filter = ref('all')
const showGroups = computed(() => props.activeTab === 'contacts' && props.contactKind === 'groups')
const searchLabel = computed(() => showGroups.value ? '搜索群聊' : '搜索昵称或账号')
const searchTerm = computed(() => props.keyword.trim().toLowerCase())
const filters = [
  { id: 'all', label: '全部会话' },
  { id: 'unread', label: '未读' },
  { id: 'mentions', label: '@我' }
]
const hasMention = (item) => item.chatType === 'group' && Boolean(item.mentionUnread || item.mentionedMeUnread)
const displayedConversations = computed(() => {
  const term = searchTerm.value
  if (term) return props.conversations.filter((item) => {
    const searchable = item.chatType === 'group' ? [item.groupName, conversationName(item)] : [conversationName(item), item.peerNickName, item.peerUserName]
    return searchable.some((value) => value?.toLowerCase().includes(term))
  }).slice(0, 10)
  if (filter.value === 'unread') return props.conversations.filter((item) => item.unreadCount)
  if (filter.value === 'mentions') return props.conversations.filter(hasMention)
  return props.conversations
})
const appearanceIds = computed(() => {
  if (props.windowMode === 'hidden' || props.accountId == null) return []
  const conversations = props.activeTab === 'conversations' ? displayedConversations.value : []
  const contacts = !showGroups.value && (props.keyword || props.activeTab === 'contacts') ? props.users : []
  return [...new Set([...conversations.map(({ peerUserId }) => peerUserId), ...contacts.map(({ userId }) => userId)]
    .filter((id) => id != null).map(String))].sort()
})
watch(() => appearanceIds.value.join(','), (ids) => {
  if (ids) imAppearance.loadPeers(appearanceIds.value)
}, { immediate: true })
watch(() => props.accountId, () => { filter.value = 'all' })

const menu = shallowRef(null)
const menuElement = ref(null)
const menuStyle = shallowRef(null)
const menuItem = computed(() => menu.value && displayedConversations.value
  .find((item) => item.conversationId === menu.value.id))
let conversationPress = null
let longPressClick = null

function closeMenu(restoreFocus = false) {
  const opener = menu.value?.opener
  menu.value = null
  if (restoreFocus && opener?.isConnected) opener.focus({ preventScroll: true })
}

function enabledMenuItems() {
  return [...(menuElement.value?.querySelectorAll('button:not(:disabled)') || [])]
}

async function openMenu(item, opener, x, y) {
  if (!opener.isConnected) return
  const anchor = { id: item.conversationId, opener, document: opener.ownerDocument }
  menuStyle.value = { visibility: 'hidden', left: '0px', top: '0px' }
  menu.value = anchor
  await nextTick()
  const element = menuElement.value
  const view = anchor.document.defaultView
  if (menu.value !== anchor || !element || !view) return
  const inset = 8
  const left = Math.max(inset, Math.min(x, view.innerWidth - element.offsetWidth - inset))
  const top = Math.max(inset, Math.min(y, view.innerHeight - element.offsetHeight - inset))
  menuStyle.value = { left: `${left}px`, top: `${top}px` }
  await nextTick()
  if (menu.value === anchor) (enabledMenuItems()[0] || element).focus({ preventScroll: true })
}

function onConversationContextMenu(item, event) {
  cancelConversationPress()
  const opener = event.currentTarget
  const bounds = opener.getBoundingClientRect()
  const fromKeyboard = event.clientX === 0 && event.clientY === 0
  if (event.pointerType === 'touch') longPressClick = { id: item.conversationId, until: Date.now() + 750 }
  openMenu(item, opener, fromKeyboard ? bounds.left : event.clientX, fromKeyboard ? bounds.bottom : event.clientY)
}

function onConversationKeydown(item, event) {
  if (event.key !== 'ContextMenu' && !(event.shiftKey && event.key === 'F10')) return
  event.preventDefault()
  event.stopPropagation()
  const bounds = event.currentTarget.getBoundingClientRect()
  openMenu(item, event.currentTarget, bounds.left, bounds.bottom)
}

function startConversationPress(item, event) {
  if (event.pointerType !== 'touch' || !event.isPrimary) return
  cancelConversationPress()
  longPressClick = null
  const opener = event.currentTarget
  const view = opener.ownerDocument.defaultView
  if (!view) return
  const { clientX: x, clientY: y } = event
  const timer = view.setTimeout(() => {
    conversationPress = null
    longPressClick = { id: item.conversationId, until: Infinity }
    openMenu(item, opener, x, y)
  }, 500)
  conversationPress = { view, x, y, timer }
}

function moveConversationPress(event) {
  const press = conversationPress
  if (press && Math.hypot(event.clientX - press.x, event.clientY - press.y) > 10) cancelConversationPress()
}

function cancelConversationPress() {
  const press = conversationPress
  if (press) press.view.clearTimeout(press.timer)
  conversationPress = null
}

function finishConversationPress() {
  cancelConversationPress()
  if (longPressClick) longPressClick.until = Date.now() + 750
}

function suppressLongPressClick(item, event) {
  const touchClick = event.pointerType === 'touch' || event.sourceCapabilities?.firesTouchEvents
  if (!touchClick || longPressClick?.id !== item.conversationId || Date.now() > longPressClick.until) return
  longPressClick = null
  event.preventDefault()
  event.stopPropagation()
}

function onMenuKeydown(event) {
  if (event.key === 'Escape') {
    event.preventDefault()
    event.stopPropagation()
    closeMenu(true)
  } else if (event.key === 'Tab') {
    closeMenu(true)
  } else if (['ArrowUp', 'ArrowDown', 'Home', 'End'].includes(event.key)) {
    event.preventDefault()
    const items = enabledMenuItems()
    if (!items.length) return
    const active = items.indexOf(menu.value.document.activeElement)
    let next = 0
    if (event.key === 'End') next = items.length - 1
    else if (event.key === 'ArrowDown') next = (active + 1) % items.length
    else if (event.key === 'ArrowUp') next = active < 0 ? items.length - 1 : (active + items.length - 1) % items.length
    items[next]?.focus()
  }
}

function runMenuAction(action) {
  const conversation = menuItem.value
  closeMenu(true)
  if (conversation) emit(action, conversation)
}

watch(menu, (anchor, _, onCleanup) => {
  if (!anchor) return
  const doc = anchor.document
  const view = doc.defaultView
  const dismiss = () => closeMenu()
  const outside = (event) => {
    if (!event.composedPath().includes(menuElement.value)) dismiss()
  }
  doc.addEventListener('pointerdown', outside, true)
  doc.addEventListener('scroll', dismiss, true)
  view?.addEventListener('resize', dismiss)
  view?.addEventListener('pagehide', dismiss)
  onCleanup(() => {
    doc.removeEventListener('pointerdown', outside, true)
    doc.removeEventListener('scroll', dismiss, true)
    view?.removeEventListener('resize', dismiss)
    view?.removeEventListener('pagehide', dismiss)
  })
}, { flush: 'sync' })

watch([() => props.activeTab, () => props.windowMode, () => props.accountId, searchTerm, filter], () => {
  cancelConversationPress()
  longPressClick = null
  closeMenu()
})
watch(menuItem, (item) => { if (!item) closeMenu() })
onBeforeUnmount(cancelConversationPress)

function hasDraft(item) {
  return Boolean(readConversationDraft(conversationDraftKey(props.accountId, item.conversationId)))
}

const remarkStore = useRemarkStore()
const conversationName = (item) => {
  if (item.chatType === 'group') {
    if (isFederatedDirectConversation(item) && item.directPeerUserId) {
      return remarkStore.displayNameOf(item.directPeerUserId, item.groupName)
    }
    return item.groupName
  }
  return remarkStore.peerNameOf(item)
}
const contactName = (user) => remarkStore.contactNameOf(user)

const matchingGroups = computed(() => props.groups.filter((group) => !isFederatedDirectConversation(group)
  && (!searchTerm.value || group.groupName?.toLowerCase().includes(searchTerm.value))))

const badge = (count) => Number(count) > 99 ? '99+' : Number(count)
const previewText = (item) => {
  if (item.chatType === 'group' && !isFederatedDirectConversation(item)) {
    const members = im.groupMembers[item.groupId]
    const preview = mediaPreviewText(item.lastMessageType, item.lastMessageContent || '群聊已创建，打个招呼吧',
      (id, fallback, address) => im.groupDisplayName(item.groupId, id, fallback, address))
    const body = groupPreviewText(preview, item.lastMessageType, item.lastMessageMentionList, members, remarkStore)
    if (!item.lastMessageContent || [4, 8, 12].includes(Number(item.lastMessageType))) return body
    const name = im.groupDisplayName(item.groupId, item.lastSenderId, item.lastSenderNickName)
    return name ? `${name}：${body}` : body
  }
  return mediaPreviewText(item.lastMessageType, item.lastMessageContent || '会话已创建，打个招呼吧')
}
function shortTime(value) {
  if (!value) return ''
  const date = new Date(String(value).replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return ''
  const now = new Date()
  const pad = (number) => String(number).padStart(2, '0')
  if (date.toDateString() === now.toDateString()) return `${pad(date.getHours())}:${pad(date.getMinutes())}`
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

function focusConversation(id) {
  const row = id == null ? null : sidebarRoot.value?.querySelector(`[data-conversation-id="${CSS.escape(String(id))}"]`)
  const target = row || listHeading.value
  target?.focus({ preventScroll: true })
}

defineExpose({ focusConversation })
</script>

<style scoped>
.quick-list { display:grid;grid-template-columns:repeat(3,1fr);gap:10px }
.quick-list button,.quick-nav { display:flex;align-items:center;justify-content:center;gap:9px;min-height:48px;color:var(--ink);font-weight:600 }
.quick-list button { flex-direction:column;border-radius:24px;background:var(--lg-surface);box-shadow:var(--lg-depth);font-size:14px;min-height:82px }
.quick-nav { width:100%;margin-top:14px;color:var(--on) }
.direct-form {display:grid;gap:12px}
.direct-form input {padding:12px 16px;font-size:16px;background:var(--lg-surface);border-radius:24px;color:var(--ink)}
.chat-sidebar {
  display: flex;
  min-width: 0;
  margin: 0;
  padding: 0;
  flex-direction: column;
  color: var(--screen-text-primary);
  background: var(--portal-surface, var(--screen-bg-card));
  border-right: 1px solid var(--portal-border, var(--screen-border-hairline));
  border-radius: 0;
  font: inherit;
}
.chat-sidebar__header { display:flex;min-height:72px;padding:16px 17px 7px;align-items:center;justify-content:space-between;gap:6px; }
.chat-sidebar__header h1 { position: relative; }
.chat-sidebar__header h1::after {
  position: absolute;
  inset: auto 0 -2px;
  height: 2px;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--screen-color-accent), transparent);
  opacity: 0;
  pointer-events: none;
  transform-origin: left;
  content: '';
}
.chat-sidebar__header-actions { display:flex; align-items:center; gap:4px; flex:none; }
.chat-sidebar__tool {
  display:grid; place-items:center; width:36px; height:36px; padding:0; cursor:pointer;
  border:0; border-radius:50%; color:var(--screen-text-regular); background:var(--portal-soft, var(--screen-bg-soft));
}
.chat-sidebar__tool:is(:hover, [aria-expanded="true"], :focus-visible) {
  color:var(--portal-accent); background:var(--portal-accent-soft);
}
.chat-sidebar__tool:focus-visible { outline:2px solid var(--screen-border-focus); outline-offset:2px; }
.chat-sidebar__header h1 { white-space:nowrap; }
.chat-sidebar__header > div:first-child { min-width:0; }
.chat-sidebar__header .chat-sidebar__total { margin-top:2px; }
.chat-sidebar__header:has(.chat-sidebar__total) .chat-sidebar__connection.is-connected { position:absolute; clip-path:inset(50%); }
.conversation-item__group-avatar { position:relative; }
.conversation-item__announcement { position:absolute;inset-block-start:-1px;inset-inline-end:-1px;width:10px;height:10px;background:var(--screen-color-cinnabar);border:1px solid var(--portal-surface,var(--screen-bg-card));border-radius:50%;pointer-events:none; }
.conversation-item__member-count { margin-left:3px;color:var(--screen-text-secondary);font-size:11px;font-style:normal;font-weight:500; }
.conversation-item__direct { flex:none;color:var(--screen-color-primary);font-size:10px;white-space:nowrap; }
.chat-sidebar__label { color:var(--screen-text-secondary);font-size:12px;font-weight:650; }
.chat-sidebar__connection { display:flex;align-items:center;gap:6px;color:var(--screen-text-secondary);font-size:12px; }
.chat-sidebar__connection::before { width:5px;height:5px;flex:0 0 auto;border-radius:50%;background:currentColor;content:''; }
.chat-sidebar__connection.is-connected { color:var(--screen-color-success); }
.chat-sidebar__connection:is(.is-connecting,.is-reconnecting) { color:var(--screen-color-warning); }
.chat-sidebar__header h1 { font-family:var(--portal-serif,var(--screen-font-serif));font-size:clamp(21px,2.1vw,26px);font-weight:650;line-height:1.38;color:var(--screen-text-primary); }
.chat-sidebar__total,.conversation-item__bottom b { display:inline-grid;min-width:20px;height:20px;padding:0 6px;place-items:center;color:var(--screen-text-on-primary);background:var(--screen-color-primary);border-radius:999px;font-family:var(--portal-mono,var(--screen-font-numeric));font-size:11px;font-weight:650;font-style:normal;line-height:1;letter-spacing:0;font-variant-numeric:tabular-nums; }
.chat-sidebar__total { display:inline-flex;flex:none;align-items:center;gap:2px;white-space:nowrap; }
.chat-sidebar__search { display:flex;min-height:44px;margin:11px 13px 7px;padding:0 11px;align-items:center;gap:8px;color:var(--screen-text-secondary);background:var(--portal-soft,var(--screen-bg-soft));border:1px solid transparent;border-radius:10px; }
.chat-sidebar__search:focus-within { border-color:var(--screen-border-focus); }
.chat-sidebar__search input { min-width:0;flex:1;color:var(--screen-text-primary);background:transparent;border:0;outline:0;font-size:13px; }
.chat-sidebar__search input::-webkit-search-cancel-button { appearance:none; }
.chat-sidebar__search button { display:grid;width:32px;height:32px;place-items:center;color:var(--screen-text-secondary);border-radius:50%; }
.chat-sidebar__search button:hover { background:var(--portal-surface,var(--screen-bg-card)); }
.chat-sidebar__tabs {
  --chat-tab-selected-border: var(--screen-border-hairline);
  --sliding-highlight-background: color-mix(in srgb, var(--portal-surface,var(--screen-bg-card)) 60%, transparent);
  --sliding-highlight-radius: 999px;
  --sliding-selected-background: var(--portal-surface,var(--screen-bg-card));
  --sliding-selected-shadow: inset 0 0 0 1px var(--chat-tab-selected-border);
  display:flex;gap:4px;margin:8px 13px 7px;padding:3px;background:var(--portal-soft,var(--screen-bg-soft));border:1px solid var(--screen-border-hairline);border-radius:999px;
}
.chat-sidebar__tabs button { flex:1;min-height:35px;color:var(--screen-text-secondary);border:1px solid transparent;border-radius:999px;font-size:13px;font-weight:600;cursor:pointer;transition:background var(--screen-transition-fast),color var(--screen-transition-fast); }
.chat-sidebar__tabs button:hover { color:var(--screen-text-primary); }
.chat-sidebar__tabs button.is-active { color:var(--screen-text-primary); }
@media (min-width:768px) and (max-width:959px) {
  .chat-sidebar__header { padding-inline:9px; }
  .chat-sidebar__header-actions { gap:1px; }
  .chat-sidebar__tool { width:32px; height:32px; }
  .chat-sidebar__header h1 { font-size:18px; }
  .chat-sidebar__total-label { display:none; }
}
@media (pointer: coarse) {
  .chat-sidebar__search input { font-size:16px; }
  .chat-sidebar__tool,
  .chat-sidebar__search button { width:44px;height:44px; }
  .chat-sidebar__tabs button { min-height:44px; }
}
.chat-sidebar__filters { --sliding-highlight-background:var(--portal-soft,var(--screen-bg-soft));--sliding-highlight-radius:999px;--sliding-selected-background:var(--screen-color-accent-soft);display:flex;align-items:center;gap:5px;padding:0 3px 7px;border-bottom:1px solid var(--screen-border-hairline);margin-bottom:5px; }
.chat-sidebar__filters button { min-height:36px;padding:0 9px;border-radius:999px;color:var(--screen-text-secondary);font-size:12px; }
.chat-sidebar__filters button[aria-pressed='true'] { color:var(--screen-text-primary);font-weight:650; }
.chat-sidebar__content {
  --chat-selection-border: var(--portal-border,var(--screen-border-hairline));
  --sliding-highlight-background: var(--portal-soft,var(--screen-bg-soft));
  --sliding-highlight-radius: 11px;
  --sliding-selected-background: var(--screen-color-accent-soft);
  --sliding-selected-shadow: inset 2px 0 var(--screen-color-accent), inset 0 0 0 1px var(--chat-selection-border);
  min-height:0;flex:1;padding:3px 10px 18px;overflow-y:auto;
}
.chat-sidebar__label { padding:7px 9px; }
.conversation-item,.contact-item { display:flex;width:100%;min-height:65px;padding:8px;align-items:center;gap:9px;color:var(--screen-text-primary);border-radius:11px;text-align:left; }
.conversation-entry,.contact-item { border:1px solid transparent;border-radius:11px;transition:background var(--screen-transition-fast); }
.conversation-entry { display:flex;min-width:0;align-items:center; }
.conversation-entry.is-pinned:not(.is-active) {
  background: color-mix(in srgb, var(--screen-color-accent-soft) 62%, transparent);
  border-color: color-mix(in srgb, var(--screen-color-accent) 18%, var(--screen-border-hairline));
}
.conversation-item { min-width:0;flex:1; }
.conversation-item__meta { display:flex;flex:0 0 auto;align-items:center;gap:6px; }
.conversation-item__pin { display:inline-flex;color:var(--screen-color-accent); }
.conversation-item__muted { display:inline-flex;color:var(--screen-text-secondary); }
.contact-row { display:flex;align-items:center; }
.contact-row .contact-item { flex:1;min-width:0; }
.conversation-menu {
  --sliding-highlight-background:var(--portal-soft,var(--screen-bg-soft));--sliding-highlight-radius:7px;
  position:fixed;z-index:var(--im-floating-menu-layer,1100);width:144px;max-width:calc(100% - 16px);min-height:0;
  padding:4px;border:1px solid var(--screen-border-color);border-radius:11px;background:var(--portal-surface,var(--screen-bg-card));
  box-shadow:var(--screen-shadow-elevated);color:var(--screen-text-primary);font:inherit;
}
.conversation-menu button { background:transparent;border:0;color:inherit;display:flex;width:100%;min-height:40px;align-items:center;gap:8px;padding:0 10px;border-radius:7px;font-size:13px;text-align:start;cursor:pointer; }
.conversation-menu button:disabled { opacity:.45;cursor:default; }
.conversation-menu .conversation-menu__danger { color:var(--screen-color-danger); }
@media (pointer:coarse) {
  .conversation-menu button { min-height:44px; }
}
.contact-item__avatar { position:relative;flex:0 0 auto; }
.contact-item__avatar.is-profile { cursor:pointer; }
.contact-item__avatar.is-profile:hover :deep(.app-avatar) { box-shadow:0 0 0 2px var(--screen-color-primary-soft),0 0 0 3px var(--screen-color-primary); }
.conversation-item__copy,.contact-item__copy { min-width:0;flex:1; }
.conversation-item__top,.conversation-item__bottom { display:flex;min-width:0;align-items:center;justify-content:space-between;gap:8px; }
.conversation-item strong,.contact-item strong { overflow:hidden;font-size:13px;text-overflow:ellipsis;white-space:nowrap; }
.contact-item strong { display:block; }
.conversation-item.is-unread strong { font-weight:750; }
.conversation-item time { flex:0 0 auto;color:var(--screen-text-secondary);font-family:var(--portal-mono,var(--screen-font-numeric));font-size:10px; }
.conversation-item__bottom { margin-top:3px;gap:5px; }
.conversation-item__bottom > :deep(.im-presence) { flex:0 0 auto;white-space:nowrap; }
.conversation-item__direct { flex:0 0 auto;white-space:nowrap; }
.contact-item__meta { display:flex;align-items:center;gap:6px;margin-top:3px; }
.conversation-item small,.contact-item small { display:block;min-width:0;overflow:hidden;color:var(--screen-text-secondary);font-size:11px;text-overflow:ellipsis;white-space:nowrap; }
.conversation-item__bottom > small { flex:1; }
/* 群聊"有人@我"未读提示：预览行前缀红字（微信式），进群已读即消 */
.conversation-item__at-me { flex:0 0 auto;color:var(--screen-color-danger);font-size:11px;font-style:normal;font-weight:700; }
.conversation-item__bottom b { min-width:18px;height:18px;flex:0 0 auto; }
.conversation-item__bottom b.is-muted { color:var(--screen-text-secondary);background:var(--screen-bg-soft); }
.contact-item > .app-icon { color:var(--screen-color-primary); }
.chat-sidebar__loading,.chat-sidebar__empty { padding:28px 12px;color:var(--screen-text-secondary);font-size:12px;text-align:center; }
.chat-sidebar__empty p { margin:0; }
.chat-sidebar__empty-action { display:inline-flex;min-height:44px;margin-top:10px;padding:0 16px;align-items:center;gap:6px;color:var(--screen-text-on-primary);background:var(--screen-color-primary);border:0;border-radius:999px;font-size:12px;font-weight:600;cursor:pointer; }
.chat-sidebar__empty-action:hover { opacity:.88; }
.chat-sidebar__retry { margin-top:8px; }
.chat-sidebar__more { width:100%;min-height:40px;color:var(--screen-color-primary);font-size:12px; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .chat-sidebar {
  background-image: var(--portal-paper-texture, none);
}

html:not([data-portal-theme='tech']) .chat-sidebar__tabs button.is-active {
  color: var(--screen-color-accent);
}

html[data-portal-theme='tech'] .chat-sidebar {
  position: relative;
  border-right-color: color-mix(in srgb, var(--screen-color-accent) 24%, var(--screen-border-hairline));
  background: linear-gradient(180deg,
    color-mix(in srgb, var(--screen-color-accent) 7%, var(--screen-bg-page)),
    var(--screen-bg-page) 45%,
    color-mix(in srgb, var(--screen-color-primary) 5%, var(--screen-bg-page)));
}

html[data-portal-theme='tech'] .chat-sidebar::after {
  position: absolute;
  top: 0;
  right: -1px;
  bottom: 0;
  width: 1px;
  background: linear-gradient(180deg,
    transparent,
    color-mix(in srgb, var(--screen-color-accent) 78%, transparent) 30%,
    color-mix(in srgb, var(--screen-color-primary) 70%, transparent) 60%,
    transparent);
  background-size: 100% 220%;
  pointer-events: none;
  content: '';
}

html[data-portal-theme='tech'] .chat-sidebar__connection::before { border-radius: 1px; transform: rotate(45deg); }
html[data-portal-theme='tech'] .chat-sidebar__content {
  --sliding-highlight-radius: 7px;
  --chat-selection-border: color-mix(in srgb, var(--screen-color-accent) 36%, var(--screen-border-hairline));
}

html[data-portal-theme='tech'] .conversation-entry.is-active {
  position: relative;
  overflow: hidden;
  border-color: color-mix(in srgb, var(--screen-color-accent) 44%, transparent);
  box-shadow:
    inset 3px 0 0 var(--screen-color-accent),
    0 0 18px -8px color-mix(in srgb, var(--screen-color-accent) 55%, transparent);
}

html[data-portal-theme='tech'] .conversation-entry.is-active::after {
  position: absolute;
  inset: 0;
  background: linear-gradient(108deg, transparent 22%, color-mix(in srgb, var(--screen-color-accent) 16%, transparent) 50%, transparent 78%);
  transform: translateX(-120%);
  pointer-events: none;
  content: '';
}

html[data-portal-theme='tech'] .chat-sidebar__search:focus-within {
  border-color: color-mix(in srgb, var(--screen-color-accent) 62%, transparent);
  box-shadow: 0 0 16px -6px color-mix(in srgb, var(--screen-color-accent) 48%, transparent);
}

.chat-sidebar__content:has(.conversation-entry.is-active.is-pinned) {
  --sliding-selected-background: color-mix(in srgb, var(--screen-color-accent) 12%, var(--screen-color-accent-soft));
}

html[data-portal-theme='tech'] .chat-sidebar__tabs {
  --chat-tab-selected-border: color-mix(in srgb, var(--screen-color-accent) 34%, var(--screen-border-hairline));
}

@media (prefers-reduced-motion: no-preference) {
  .chat-sidebar__tool,
  .chat-sidebar__tabs button { transition: background-color 155ms ease, border-color 155ms ease, color 155ms ease, transform 155ms var(--screen-ease); }
  .chat-sidebar__tool:active,
  .chat-sidebar__tabs button:active { transform: scale(.95); }
  .conversation-entry { transition: background-color 155ms ease, border-color 155ms ease, box-shadow 155ms ease; }

  html:not([data-ambient-paused], [data-ambient-inactive]):not(:where([data-portal-theme='porcelain'])) .chat-sidebar__header h1::after {
    animation: chat-index-ink 4.8s var(--screen-ease) 130ms infinite;
  }

  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-sidebar__header h1::after {
    background: linear-gradient(90deg, transparent 3%, var(--screen-color-accent) 60%, transparent);
    animation: chat-index-signal 4.4s var(--screen-ease) 110ms;
  }

  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .chat-sidebar::after {
    animation: chat-sidebar-circuit 7.5s linear infinite;
  }

  html[data-portal-theme='tech']:not([data-ambient-paused], [data-ambient-inactive]) .conversation-entry.is-active::after {
    animation: chat-sidebar-sweep 5.6s ease-in-out infinite;
  }
}

@keyframes chat-sidebar-circuit {
  0% { background-position: 0 200%; }
  100% { background-position: 0 -40%; }
}

@keyframes chat-sidebar-sweep {
  0%, 66% { transform: translateX(-125%); }
  100% { transform: translateX(125%); }
}

@keyframes chat-index-ink {
  0%, 58%, 100% { opacity: 0; scale: .1 1; }
  13% { opacity: .72; scale: .94 1; }
  29% { opacity: 0; scale: 1 1; }
}

@keyframes chat-index-signal {
  0%, 50%, 100% { opacity: 0; translate: -22% 0; }
  12% { opacity: .95; }
  28% { opacity: 0; translate: 34% 0; }
}

@media (min-width:768px) and (max-width:1050px) and (pointer:coarse) {
  .chat-sidebar__header { flex-wrap:wrap; }
  .chat-sidebar__header-actions { margin-left:auto; }
}
@media (max-width:767px) {
  .chat-sidebar { border-right: 0; }
  .chat-sidebar__header { padding-inline: 16px; }
  .chat-sidebar__search,.chat-sidebar__tabs { margin-inline: 16px; }
  .chat-sidebar__content { padding-inline: 12px; }
  .chat-sidebar__filters button { min-height: 44px; }
}

@media (max-width: 767px) {
  .chat-sidebar { border: 0; }
  .chat-sidebar__header { padding: 4px 6px 4px 16px; min-height: 52px; }
  .chat-sidebar__header h1 { font: 680 20px/1.3 var(--portal-sans); }
  .chat-sidebar__header h1::after { display: none; }
  .chat-sidebar__connection.is-connected, .chat-sidebar__total { position: absolute; clip-path: inset(50%); }
  .chat-sidebar__header-actions { gap: 0; }
  .chat-sidebar__header-actions .chat-sidebar__tool {
    width: 44px; height: 44px; border: 0; background: transparent; color: var(--portal-text);
  }
  .chat-sidebar__header-actions :deep(svg) { width: 20px; height: 20px; }
  .chat-sidebar .chat-sidebar__search { min-height: 42px; margin: 6px 16px 0; border-radius: 10px; background: var(--portal-soft); border-color: transparent; box-shadow: none; }
  .chat-sidebar__search:focus-within { outline: 1px solid var(--portal-accent); }
  .chat-sidebar .chat-sidebar__tabs, .chat-sidebar .chat-sidebar__filters {
    --sliding-selected-background: transparent; --sliding-highlight-background: transparent; --sliding-selected-shadow: none;
    margin: 0; padding: 0 16px; border: 0; border-radius: 0; box-shadow: none; background: transparent; gap: 22px;
  }
  .chat-sidebar .chat-sidebar__tabs { padding-top: 5px; border-bottom: 1px solid var(--portal-border); }
  .chat-sidebar .chat-sidebar__tabs button { flex: none; min-width: 44px; padding: 0; font-size: 16px; border: 0; border-radius: 0; }
  .chat-sidebar .chat-sidebar__tabs button.is-active { background: transparent; box-shadow: inset 0 -3px var(--portal-accent); }
  .chat-sidebar__content { padding: 0; }
  .chat-sidebar .chat-sidebar__filters { gap: 4px; padding-inline: 8px; }
  .chat-sidebar__filters button { font-size: 13px; min-width: 44px; }
  .chat-sidebar__filters button[aria-pressed=true] { color: var(--portal-accent); }
  .conversation-entry { border: 0; border-radius: 0; }
  .conversation-item, .contact-item { padding: 0 16px; gap: 12px; border-radius: 0; }
  .conversation-item:active, .contact-item:active { background: var(--portal-soft); }
  .conversation-item__copy, .contact-item__copy { padding-block: 13px; border-bottom: 1px solid var(--portal-border); }
  .contact-row { position: relative; }
  .contact-row .contact-item { padding-inline-end: 8px; }
  .contact-row .contact-item__copy { border-color: transparent; }
  .contact-row::after {
    content: ''; position: absolute; bottom: 0; inset-inline: 72px 12px;
    height: 1px; background: var(--portal-border); pointer-events: none;
  }
  .conversation-item strong, .contact-item strong { font-size: 16px; font-weight: 600; }
  .conversation-item small, .contact-item small { font-size: 14px; }
  .conversation-item time { font: 12px var(--portal-sans); }
  .conversation-item__bottom :deep(.im-presence) { padding: 1px 4px; font-size: 11px; gap: 3px; }
}
.conversation-item__bot-tag {
  display: inline-flex;
  align-items: center;
  margin-left: 5px;
  padding: 1px 6px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--portal-accent) 13%, transparent);
  color: var(--portal-accent);
  font-size: 10px;
  font-weight: 700;
  line-height: 1.45;
  vertical-align: middle;
}
</style>
