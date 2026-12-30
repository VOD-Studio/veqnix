<template>
  <div ref="chatPageEl" class="chat-page" :class="{ 'is-chat-open': im.currentConversation || deepLinkError, 'has-permission-banner': showPermissionBanner,
         'is-floating': windowMode !== 'full', 'is-compact': compact }"
       data-quiet-motion :style="{ '--chat-visual-vh': viewportHeight != null ? `${viewportHeight}px` : undefined }">
    <section v-if="showPermissionBanner" ref="permissionBannerEl" class="chat-page__permission-banner"
             aria-label="浏览器权限" :inert="workspaceInert">
      <div class="chat-page__permission-items">
        <div v-if="needsSecurePage" class="chat-page__permission-item">
          <AppIcon name="info" :size="16" />
          <span>{{ desktopAlerts ? '录音和桌面通知' : '录音' }}需要通过可信的 HTTPS 地址打开。</span>
        </div>
        <template v-else>
          <div v-if="showMicrophonePermission" class="chat-page__permission-item">
            <AppIcon name="mic" :size="16" />
            <span v-if="microphonePermission === 'denied'">请在地址栏的「网站权限」中允许麦克风，再试一次录音。</span>
            <template v-else>
              <span>允许使用麦克风后可发送语音消息。</span>
              <button type="button" class="chat-page__permission-enable" :disabled="chatWindowEl?.microphoneBusy"
                      @click="runPermissionAction($event, requestMicrophone)">允许麦克风</button>
            </template>
          </div>
          <div v-if="showNotificationPermission" class="chat-page__permission-item">
            <AppIcon name="bell" :size="16" />
            <span v-if="notificationPermission === 'denied'">请在地址栏的「网站权限」中允许通知。</span>
            <template v-else>
              <span>开启后可在浏览器退到后台时接收消息提醒。</span>
              <button type="button" class="chat-page__permission-enable" :disabled="requestingNotificationPermission"
                      @click="runPermissionAction($event, enableDesktopNotify)">开启桌面通知</button>
            </template>
          </div>
        </template>
      </div>
      <button type="button" class="chat-page__permission-dismiss" aria-label="关闭本次权限提示"
              @click="runPermissionAction($event, dismissPermissionBanner)">
        <AppIcon name="close" :size="13" />
      </button>
    </section>
    <ConversationSidebar
      ref="sidebarEl"
      class="chat-page__sidebar"
      :active-tab="tab"
      :window-mode="windowMode"
      :contact-kind="contactKind"
      :conversations="im.orderedConversations"
      :users="im.orderedUsers"
      :groups="im.groupContacts"
      :keyword="keyword"
      :active-id="im.currentConversationId"
      :inert="workspaceInert"
      :unread-total="im.unreadTotal"
      :account-id="accountId"
      :connection-state="im.socketState"
      :connection-label="compact || !im.currentConversation ? connectionLabel : ''"
      :loading-conversations="im.loadingConversations"
      :conversation-error="im.conversationError"
      :loading-group-contacts="im.loadingGroupContacts"
      :group-contact-error="im.groupContactsError"
      :loading-users="im.loadingUsers"
      :user-has-more="im.userHasMore"
      :deleting="deletePending"
      :pinning="pinPending"
      @search="onSearch"
      @select="selectConversation"
      @start="startConversation"
      @start-group="startGroupFromContacts"
      @tab="onTab"
      @contact-kind="onContactKind"
      @more-users="im.searchUsers(im.userKeyword, true).catch(showChatFeedback)"
      @retry-conversations="im.loadConversations().catch(() => {})"
      @retry-group-contacts="loadGroupContacts"
      @delete-conversation="deleteConversation"
      @pin-conversation="toggleConversationPin"
      @mute-conversation="toggleConversationMuted"
      @create-group="openGroupCreate"
      :request-direct="requestDirectFromList"
      @favorites="openFavorites"
      @profile="openUserProfile"
      @group-profile="openGroupProfile"
      :can-edit-appearance="canEditAppearance"
      :settings-open="settingsVisible"
      @appearance="openAppearance"
      @settings="openSettings"
    />

    <ChatWindow
      ref="chatWindowEl"
      class="chat-page__window"
      :conversation="im.currentConversation"
      :inert="workspaceInert"
      :messages="im.currentMessages"
      :current-user="auth.userInfo"
      :account-id="accountId"
      :connection-state="im.socketState"
      :connection-label="connectionLabel"
      :connection-error="im.socketError"
      :unavailable="deepLinkError"
      :loading="im.loadingMessages"
      :loading-older="im.loadingOlder"
      :has-more="im.currentHasMore"
      :has-newer="im.currentHasNewer"
      @load-newer="im.loadNewer().catch(showChatFeedback)"
      @latest="loadLatest"
      :members="currentGroupMembers"
      :pins="currentGroupPins"
      :can-pin="canPinGroupMessage"
      :typing-user-ids="typingUserIds"
      :drafts="im.currentDrafts"
      :window-mode="windowMode"
      :viewing="viewing"
      :deliver-text="sendText"
      :show-appearance-action="canEditAppearance"
      @send-video="sendVideoFile"
      @send-voice="sendVoiceFile"
      @send-sticker="sendSticker"
      @send-attachment="sendAttachment"
      @revoke="revokeMessage"
      @delete-message="deleteMessage"
      @pat="patFromBubble"
      @jump="jumpToMessage"
      @open-announcement="openCurrentAnnouncement"
      @jump-pin="jumpToPin"
      @favorite="favoriteMessage"
      @pin="pinMessage"
      @unpin="confirmUnpinMessage"
      @unpin-pin="unpinMessage"
      @retry-message="retryMessage"
      @notice="showChatFeedback"
      @load-more="im.loadOlder().catch(showChatFeedback)"
      @read="markCurrentRead"
      @back="backToConversations"
      @group-profile="openGroupProfile"
      @group-manage="openCurrentGroupManagement"
      @profile-request="openCompactUserProfile"
      @typing="im.reportTyping()"
      @profile-saved="im.applyUserProfile"
      @start-private="startConversation"
      @message-federated="startFederatedDirectConversation($event, true)"
      @create-task="openTaskCreate"
      @create-vote="openVoteCreate"
      @open-task="openTaskDetail"
      @open-vote="openVoteDetail"
      @appearance="openAppearance"
      @search-history="openHistorySearch"
    >
      <template #header-actions>
        <button v-if="windowMode !== 'full' || narrowScreen" type="button" class="chat-page__favorites-button" title="消息收藏"
                aria-label="消息收藏" @click="openFavorites($event.currentTarget)">
          <AppIcon name="bookmark" :size="17" />
        </button>
        <button v-if="canPip && windowMode === 'full' && !narrowScreen" type="button" data-im-minimize class="chat-page__mini-button"
                title="切换为置顶小窗" aria-label="切换为小窗" @click="emit('minimize')">
          <AppIcon name="window-mini" :size="18" /> 小窗
        </button>
      </template>
    </ChatWindow>

    <CompactChatPanel v-if="compactPanel" :panel="compactPanel" :current-user-id="accountId" :inert="Boolean(announcementContext)"
                      :federated-direct-pending="federatedDirectPending" :federated-direct-error="federatedDirectError"
                      @close="closeCompactPanel" @created="onGroupCreated" @left="onCompactGroupLeft"
                      @message-group="openGroupConversation" @message-user="startConversationFromGroupManage"
                      @message-federated="startFederatedDirectConversation"
                      @announcement="openAnnouncement($event.groupId, false, $event.trigger)"
                      @profile-saved="im.applyUserProfile" />

    <template v-if="windowMode === 'full'">
      <GroupCreateDialog :visible="groupCreateVisible" @close="groupCreateVisible = false"
                       @created="onGroupCreated" />
      <GroupManageDrawer ref="groupManageDrawer" :visible="groupManageVisible && currentIsGroupChat"
                       :conversation="im.currentConversation"
                       :current-user-id="auth.userInfo?.userId"
                       :federated-direct-pending="federatedDirectPending" :federated-direct-error="federatedDirectError"
                       :pins="currentGroupPins"
                       :show-appearance-action="canEditAppearance"
                       @close="groupManageVisible = false"
                       @closed="onGroupManageClosed"
                       @open-announcement="openAnnouncementFromManage"
                       @jump-pin="jumpFromGroupManage"
                       @unpin="unpinMessage"
                       @message="startConversationFromGroupManage"
                       @message-federated="startFederatedDirectConversation"
                       @appearance="openAppearance"
                       @left="onGroupLeft" />
      <GroupProfileCard :visible="groupProfileVisible" :conversation="groupProfileConversation"
                      :current-user-id="auth.userInfo?.userId" :x="groupProfileX" :y="groupProfileY"
                      @close="groupProfileVisible = false" @message="openGroupConversation"
                      @search-history="searchGroupHistory" @manage="openGroupManagement" @announcement="openAnnouncementFromProfile" />
      <!-- 群协作：发起任务/投票 + 任务确认名单 / 投票结果统计 -->
      <GroupTaskCreateDialog :visible="taskCreateVisible && !isCurrentGroupArchived"
                             :group-id="im.currentConversation?.groupId ?? null"
                             :can-federate="canShareGroupVote"
                             @close="taskCreateVisible = false"
                             @created="onCollabCreated('任务已发布到群聊')" />
      <GroupVoteCreateDialog :visible="voteCreateVisible && !isCurrentGroupArchived"
                             :group-id="im.currentConversation?.groupId ?? null"
                             :can-federate="canShareGroupVote"
                             @close="voteCreateVisible = false"
                             @created="onCollabCreated('投票已发起到群聊')" />
      <GroupTaskDetailDialog v-if="taskDetailState" :visible="Boolean(taskDetailState)"
                             :task-id="taskDetailState.taskId" :group-id="taskDetailState.groupId"
                             :account-id="accountId" :read-only="isCurrentGroupArchived"
                             @close="taskDetailState = null" />
      <GroupVoteDetailDialog v-if="voteDetailState" :visible="Boolean(voteDetailState)"
                             :vote-id="voteDetailState.voteId" :group-id="voteDetailState.groupId"
                             :account-id="accountId" :read-only="isCurrentGroupArchived"
                             @close="voteDetailState = null" />
    </template>

    <AppModal v-model="settingsVisible" :container="confirmOutlet" placement="drawer" drawer-icon="sliders" title="聊天设置"
              width="440px" focus-title @closed="onSettingsClosed">
      <ChatSettings :key="accountId" />
    </AppModal>
    <ChatAppearanceDrawer v-if="canEditAppearance" v-model="appearanceVisible" :current-user="auth.userInfo"
                          @saved="onAppearanceSaved" @closed="onAppearanceClosed" />
    <ChatHistorySearchModal :visible="historySearchVisible" :conversation="im.currentConversation"
                            :members="currentGroupMembers" :current-user="auth.userInfo"
                            @close="historySearchVisible = false" @jump="jumpFromHistorySearch" />
    <div v-if="contained" ref="confirmOutlet" class="chat-page__confirm-outlet"
         :class="{ 'is-over-panel': compactPanel && announcementContext }"></div>
    <GroupAnnouncementDialog :visible="announcementVisible" :group-id="announcementContext?.groupId"
                             :start-editing="announcementContext?.edit" :container="confirmOutlet"
                             @close="announcementVisible = false" @closed="onAnnouncementClosed" @notice="showChatFeedback" />
    <MessageFavoritesDrawer :visible="favoritesVisible" :container="confirmOutlet"
                            :jump-pending="favoriteJumpPending" :jump-error="favoriteJumpError"
                            @close="closeFavorites" @closed="onFavoritesClosed" @jump="openFavorite" />
    <AppConfirm :state="confirmState" :container="confirmOutlet" @settle="settleConfirmation" />

  </div>
</template>

<script setup>
import { feedbackFor } from '@/utils/feedback'
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useSitePreferencesStore } from '@/screen/app/store/sitePreferences'
import { useImStore } from '@/screen/app/store/im'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { inApp } from '@/screen/shared/native'
import ChatWindow from '@/screen/features/im/ChatWindow.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import ChatSettings from '@/screen/features/im/ChatSettings.vue'
import ChatAppearanceDrawer from '@/screen/features/im/ChatAppearanceDrawer.vue'
import ChatHistorySearchModal from '@/screen/features/im/ChatHistorySearchModal.vue'
import ConversationSidebar from '@/screen/features/im/ConversationSidebar.vue'
import GroupCreateDialog from '@/screen/features/im/GroupCreateDialog.vue'
import GroupManageDrawer from '@/screen/features/im/GroupManageDrawer.vue'
import GroupProfileCard from '@/screen/features/im/GroupProfileCard.vue'
import GroupTaskCreateDialog from '@/screen/features/im/GroupTaskCreateDialog.vue'
import GroupVoteCreateDialog from '@/screen/features/im/GroupVoteCreateDialog.vue'
import GroupTaskDetailDialog from '@/screen/features/im/GroupTaskDetailDialog.vue'
import GroupVoteDetailDialog from '@/screen/features/im/GroupVoteDetailDialog.vue'
import GroupAnnouncementDialog from '@/screen/features/im/GroupAnnouncementDialog.vue'
import MessageFavoritesDrawer from '@/screen/features/im/MessageFavoritesDrawer.vue'
import { addImFavorite } from '@/screen/entities/im/api'
import { federationRequestError, isArchivedFederationMirror, isFederatedDirectConversation } from '@/screen/entities/im/federation'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import { desktopAlerts, desktopPermission, requestDesktopPermission } from '@/screen/features/im/notify'
import { isChatForeground, watchChatVisibility } from '@/screen/features/im/chatForeground'
import { chatPipSupported } from '@/screen/features/im/chatPip'

const CompactChatPanel = defineAsyncComponent(() => import('@/screen/features/im/compact/CompactChatPanel.vue'))

const auth = useAuthStore()
const im = useImStore()
const imAppearance = useImAppearanceStore()
const props = defineProps({ windowMode: { type: String, default: 'full' } })
const emit = defineEmits(['minimize'])
const canPip = chatPipSupported()
const route = useRoute()
const router = useRouter()
const keyword = ref('')
const tab = ref('conversations')
const contactKind = ref('friends')
const confirmOutlet = ref(null)
const deletePending = ref(false)
const pinPending = ref(new Set())
const { confirmState, confirm, settle: settleConfirmation } = useConfirm()
const deepLinkError = ref('')
const accountId = computed(() => auth.userInfo?.userId ?? im.socketUserId)
const connectionLabel = computed(() => ({
  connected: '实时连接正常',
  connecting: '正在连接',
  reconnecting: '正在重连',
  disconnected: '连接已断开'
}[im.socketState] || '连接已断开'))
const chatWindowEl = ref(null)
const sidebarEl = ref(null)
const narrowScreen = useMediaQuery('(max-width: 767px)')
const compact = computed(() => props.windowMode !== 'full' || narrowScreen.value)
const contained = computed(() => props.windowMode === 'pip')
const canEditAppearance = computed(() => props.windowMode === 'full' && auth.isLoggedIn)
const appearanceVisible = ref(false)
const settingsVisible = ref(false)
const historySearchVisible = ref(false)
const compactPanel = shallowRef(null)
const announcementContext = shallowRef(null)
const announcementVisible = ref(false)
const favoritesVisible = ref(false)
const favoriteJumpPending = ref(false)
const favoriteJumpError = ref('')
const workspaceInert = computed(() => Boolean(compactPanel.value) || (contained.value &&
  (confirmState.value.open || announcementVisible.value || favoritesVisible.value || settingsVisible.value)))
const viewing = computed(() => props.windowMode !== 'hidden' && !compactPanel.value && Boolean(im.currentConversation))
const groupCreateVisible = ref(false)
const groupManageDrawer = ref(null)
const groupManageVisible = ref(false)
const federatedDirectPending = ref('')
const federatedDirectError = ref('')
const currentIsGroupChat = computed(() => im.currentConversation?.chatType === 'group'
  && !isFederatedDirectConversation(im.currentConversation))
const groupProfileVisible = ref(false)
const groupProfileConversation = ref(null)
const groupProfileX = ref(0)
const groupProfileY = ref(0)
// 群协作弹窗状态（2026-12-09）：创建任务/投票 + 任务/投票详情（{taskId|voteId, groupId}）
const taskCreateVisible = ref(false)
const voteCreateVisible = ref(false)
const taskDetailState = ref(null)
const voteDetailState = ref(null)
const sitePrefs = useSitePreferencesStore()
const notificationPermission = ref(desktopPermission())
const requestingNotificationPermission = ref(false)
const microphonePermission = computed(() => chatWindowEl.value?.microphonePermission)
const chatPageEl = ref(null)
const permissionBannerEl = ref(null)
const permissionBannerDismissed = ref(false)
const showMicrophonePermission = computed(() =>
  sitePrefs.microphoneEnabled && ['prompt', 'denied'].includes(microphonePermission.value))
const showNotificationPermission = computed(() =>
  desktopAlerts.value && sitePrefs.desktopNotifyEnabled && props.windowMode === 'full' && ['default', 'denied'].includes(notificationPermission.value))
const needsSecurePage = computed(() =>
  microphonePermission.value === 'insecure' || notificationPermission.value === 'insecure')
const viewportHeight = ref(null)
// WebView 只在用户点录音时申请权限，且不支持网页桌面通知。
// 手机网页按实际可用高度收起提示，避免输入框失焦在按下和松开之间挪动消息。
const showPermissionBanner = computed(() => !inApp && props.windowMode !== 'hidden' && !permissionBannerDismissed.value &&
  !(narrowScreen.value && viewportHeight.value && viewportHeight.value < 480) &&
  (needsSecurePage.value || showMicrophonePermission.value || showNotificationPermission.value))
let onViewportFocusOut = null
let stopChatVisibility
let notificationPermissionStatus
let viewportTimer
let searchTimer
let linkRequest = 0
let routeReady = false
let disposed = false
let groupOverlayOpener
let announcementOpener
let pendingAnnouncement
let favoritesOpener
let appearanceOpener
let settingsOpener
let favoriteRequest = 0
let jumpSequence = 0
const groupPinWrites = new Set()

function refreshNotificationPermission() {
  notificationPermission.value = desktopPermission()
}

function dismissPermissionBanner() {
  permissionBannerDismissed.value = true
}

function requestMicrophone() {
  return chatWindowEl.value?.requestMicrophonePermission()
}

async function runPermissionAction(event, action) {
  const control = event.currentTarget
  const doc = control.ownerDocument
  const hadFocus = doc.activeElement === control
  await action()
  await nextTick()
  if (!hadFocus || doc.activeElement !== doc.body || chatPageEl.value?.ownerDocument !== doc ||
      props.windowMode === 'hidden' || workspaceInert.value) return

  const target = control.isConnected && !control.disabled ? control
    : permissionBannerEl.value?.querySelector('button:not(:disabled)')
  if (target) target.focus({ preventScroll: true })
  else if (im.currentConversation) chatWindowEl.value?.focusConversation()
  else sidebarEl.value?.focusConversation()
}

async function enableDesktopNotify() {
  if (requestingNotificationPermission.value) return
  requestingNotificationPermission.value = true
  try {
    notificationPermission.value = await requestDesktopPermission()
  } finally {
    requestingNotificationPermission.value = false
  }
}

function showChatFeedback(result) {
  const feedback = feedbackFor(chatPageEl.value?.ownerDocument)
  if (result?.tone === 'success') feedback.success(result.message)
  else feedback.error(result)
}

function onTab(value) {
  if (tab.value === value) return
  tab.value = value
  onSearch('')
  if (value === 'contacts' && contactKind.value === 'groups') loadGroupContacts()
}

function onContactKind(kind) {
  if (contactKind.value === kind) return
  contactKind.value = kind
  onSearch('')
  if (kind === 'groups') loadGroupContacts()
}

function loadGroupContacts() {
  return im.loadGroupContacts().catch(() => {})
}

function onSearch(value) {
  keyword.value = value
  window.clearTimeout(searchTimer)
  if (tab.value === 'contacts' && contactKind.value === 'groups') return
  if (!value.trim()) {
    if (tab.value === 'contacts' && (im.userKeyword || !im.users.length)) im.searchUsers('').catch(showChatFeedback)
    return
  }
  searchTimer = window.setTimeout(() => im.searchUsers(value).catch(showChatFeedback), 260)
}

const sameConversation = (left, right) => left != null && right != null && String(left) === String(right)

function replaceConversationQuery(id) {
  if (route.name !== 'PortalChat') return
  const { conversationId, groupId, userId, user, ...query } = route.query
  if (id != null) {
    const key = String(id)
    if (key.startsWith('g')) query.groupId = key.slice(1)
    else query.conversationId = key
  } else if (conversationId == null && groupId == null && userId == null && user == null) {
    return
  }
  return router.replace({ query, hash: route.hash })
}

async function activateConversation(conversationId, request) {
  deepLinkError.value = ''
  await Promise.all([im.selectConversation(conversationId), replaceConversationQuery(conversationId)])
  if (compact.value && request === linkRequest && sameConversation(im.currentConversationId, conversationId)) {
    await nextTick()
    if (request === linkRequest) chatWindowEl.value?.focusConversation()
  }
}

async function selectConversation(conversationId) {
  const request = ++linkRequest
  try {
    await activateConversation(conversationId, request)
  } catch (error) {
    if (request === linkRequest) showChatFeedback(error)
  }
}

// 等待聊天容器挂载，避免路由和容器的监听器重复消费邀请。
let pendingInvite
function openInvite(userId) {
  if (props.windowMode === 'hidden') return
  if (pendingInvite?.id === userId && pendingInvite.revision === linkRequest) return pendingInvite.promise
  const promise = startConversation(userId)
  pendingInvite = { id: userId, promise, revision: linkRequest }
  return promise.finally(() => { if (pendingInvite?.promise === promise) pendingInvite = null })
}

async function startConversation(userId) {
  const request = ++linkRequest
  deepLinkError.value = ''
  try {
    const conversation = await im.startConversation(userId)
    if (!conversation || request !== linkRequest || props.windowMode === 'hidden') return
    keyword.value = ''
    tab.value = 'conversations'
    await activateConversation(conversation.conversationId, request)
  } catch (error) {
    if (request === linkRequest) showChatFeedback(error)
  }
}

async function startGroupFromContacts(groupId) {
  const request = ++linkRequest
  deepLinkError.value = ''
  try {
    const conversation = await im.openGroup(groupId)
    if (!conversation || request !== linkRequest || props.windowMode === 'hidden') return
    keyword.value = ''
    tab.value = 'conversations'
    await activateConversation(conversation.conversationId, request)
  } catch (error) {
    if (request === linkRequest) showChatFeedback(error)
  }
}

function openCompactPanel(kind, context = {}, event) {
  const trigger = event?.target?.closest('button') || document.activeElement
  compactPanel.value = { kind, trigger, ...context }
}

function closeCompactPanel() {
  compactPanel.value = null
}

function openGroupCreate() {
  if (contained.value) openCompactPanel('create')
  else groupCreateVisible.value = true
}

function openCurrentGroupManagement(trigger) {
  if (!currentIsGroupChat.value) return
  federatedDirectError.value = ''
  groupOverlayOpener = trigger
  if (contained.value) openCompactPanel('manage', { conversation: im.currentConversation, trigger })
  else groupManageVisible.value = true
}

/* ---------------- 群协作弹窗（2026-12-09）：任务/投票的创建与详情 ---------------- */

function openTaskCreate() {
  if (!currentIsGroupChat.value || isCurrentGroupArchived.value) return
  if (contained.value) {
    showChatFeedback({ message: '小窗模式暂不支持发起任务，请返回聊天页操作' })
    return
  }
  taskCreateVisible.value = true
}

function openVoteCreate() {
  if (!currentIsGroupChat.value || isCurrentGroupArchived.value) return
  if (contained.value) {
    showChatFeedback({ message: '小窗模式暂不支持发起投票，请返回聊天页操作' })
    return
  }
  voteCreateVisible.value = true
}

function openTaskDetail({ taskId, groupId }) {
  if (!taskId) return
  if (contained.value) {
    showChatFeedback({ message: '小窗模式暂不支持查看任务详情，请返回聊天页操作' })
    return
  }
  taskDetailState.value = { taskId, groupId }
}

function openVoteDetail({ voteId, groupId }) {
  if (!voteId) return
  if (contained.value) {
    showChatFeedback({ message: '小窗模式暂不支持查看投票详情，请返回聊天页操作' })
    return
  }
  voteDetailState.value = { voteId, groupId }
}

/** 任务/投票创建成功后的轻提示（卡片消息经 WS 实时进聊天流）。 */
function onCollabCreated(message) {
  showChatFeedback({ message, tone: 'success' })
  scheduleListRefreshSafe()
}

/** 会话列表刷新兜底（创建后未读水位/最后消息由事件驱动，这里兜底可见性）。 */
function scheduleListRefreshSafe() {
  im.loadConversations().catch(() => {})
}

function openCompactUserProfile({ userId, event }) {
  openCompactPanel('user', { userId, conversation: im.currentConversation }, event)
}

function onCompactGroupLeft(groupId) {
  closeCompactPanel()
  onGroupLeft(groupId)
}

function onGroupCreated(conversation) {
  groupCreateVisible.value = false
  closeCompactPanel()
  showChatFeedback({ message: '群聊已创建', tone: 'success' })
  if (conversation) selectConversation(conversation.conversationId)
}

async function startConversationFromGroupManage(userId) {
  groupManageVisible.value = false
  closeCompactPanel()
  await startConversation(userId)
}

function requestDirectFromList(address) {
  return startFederatedDirectConversation(address, true, true)
}

async function startFederatedDirectConversation(address, fromConversation = false, fromList = false) {
  if (!address || federatedDirectPending.value) return
  const request = ++linkRequest
  const panel = compactPanel.value
  const origin = im.currentConversationId
  const active = () => request === linkRequest && props.windowMode !== 'hidden'
    && (fromConversation ? sameConversation(origin, im.currentConversationId)
      : panel ? compactPanel.value === panel : groupManageVisible.value)
  federatedDirectPending.value = address
  federatedDirectError.value = ''
  try {
    const conversation = await im.startFederatedDirectConversation(address)
    if (!conversation || !active()) return
    groupManageVisible.value = false
    closeCompactPanel()
    keyword.value = ''
    tab.value = 'conversations'
    await activateConversation(conversation.conversationId, request)
  } catch (error) {
    if (request === linkRequest) {
      const message = federationRequestError(error, address, '打开跨站私聊失败，请重试。')
      if (fromList) return message
      if (!fromConversation && active()) federatedDirectError.value = message
      else showChatFeedback({ message })
    }
  } finally {
    federatedDirectPending.value = ''
  }
}

/** 联系人/会话列表头像与聊天区共用同一张资料卡。 */
function openUserProfile(userId, event) {
  chatWindowEl.value?.openProfile?.(userId, event)
}

function openGroupProfile(groupId, event) {
  const conversation = im.conversations.find((item) =>
    item.chatType === 'group' && String(item.groupId) === String(groupId)) || null
  if (!conversation || isFederatedDirectConversation(conversation)) return
  federatedDirectError.value = ''
  groupOverlayOpener = event?.currentTarget?.closest('button')
  if (contained.value) {
    openCompactPanel('group', { conversation }, event)
    return
  }
  groupProfileConversation.value = conversation
  groupProfileX.value = event?.clientX || window.innerWidth / 2
  groupProfileY.value = event?.clientY || 120
  groupProfileVisible.value = true
}

async function openGroupConversation(groupId) {
  groupProfileVisible.value = false
  closeCompactPanel()
  await selectConversation(`g${groupId}`)
}

async function openGroupManagement(groupId, action) {
  groupProfileVisible.value = false
  await selectConversation(`g${groupId}`)
  if (currentIsGroupChat.value && String(im.currentConversation.groupId) === String(groupId)) {
    groupManageVisible.value = true
    if (action) {
      await nextTick()
      groupManageDrawer.value?.openProfileAction(groupId, action)
    }
  }
}

function restoreOverlayFocus(opener) {
  if (props.windowMode === 'hidden') return
  if (opener?.isConnected && opener.getClientRects().length && !opener.closest('[inert]')) {
    opener.focus({ preventScroll: true })
  } else if (!workspaceInert.value) {
    if (im.currentConversation) chatWindowEl.value?.focusConversation()
    else sidebarEl.value?.focusConversation()
  }
}

function openAnnouncement(groupId, edit, opener) {
  if (!groupId) return
  announcementOpener = opener
  announcementContext.value = { groupId, edit }
  announcementVisible.value = true
}

function openCurrentAnnouncement(trigger) {
  openAnnouncement(im.currentConversation?.groupId, false, trigger)
}

function openAnnouncementFromManage(context) {
  pendingAnnouncement = context
  groupManageVisible.value = false
}

function onGroupManageClosed() {
  const context = pendingAnnouncement
  pendingAnnouncement = null
  if (context && props.windowMode !== 'hidden' && sameConversation(im.currentConversation?.groupId, context.groupId)) {
    openAnnouncement(context.groupId, context.edit, groupOverlayOpener)
  }
}

function openAnnouncementFromProfile(groupId) {
  groupProfileVisible.value = false
  openAnnouncement(groupId, false, groupOverlayOpener)
}

function onAnnouncementClosed() {
  if (announcementVisible.value) return
  const opener = announcementOpener
  announcementContext.value = null
  announcementOpener = null
  nextTick(() => restoreOverlayFocus(opener))
}

function openFavorites(trigger) {
  favoritesOpener = trigger
  favoriteJumpError.value = ''
  favoritesVisible.value = true
}

function closeFavorites() {
  favoriteRequest += 1
  if (favoriteJumpPending.value) jumpSequence += 1
  favoriteJumpPending.value = false
  favoritesVisible.value = false
}

function onFavoritesClosed() {
  if (favoritesVisible.value) return
  restoreOverlayFocus(favoritesOpener)
  favoritesOpener = null
}

function openSettings(trigger) {
  settingsOpener = trigger
  settingsVisible.value = true
}

function onSettingsClosed() {
  if (settingsVisible.value) return
  refreshNotificationPermission()
  restoreOverlayFocus(settingsOpener)
  settingsOpener = null
}

function openAppearance(event) {
  if (!canEditAppearance.value || appearanceVisible.value) return
  appearanceOpener = event.currentTarget
  appearanceVisible.value = true
}

function onAppearanceSaved() {
  showChatFeedback({ message: '聊天外观已保存', tone: 'success' })
}

function onAppearanceClosed() {
  if (appearanceVisible.value) return
  restoreOverlayFocus(appearanceOpener)
  appearanceOpener = null
}

async function searchGroupHistory(groupId) {
  groupProfileVisible.value = false
  await openHistorySearch(`g${groupId}`)
}

async function openHistorySearch(target) {
  if (typeof target === 'number' || typeof target === 'string') {
    await selectConversation(target)
    if (String(im.currentConversation?.conversationId) !== String(target)) return
  }
  if (!im.currentConversation) return
  historySearchVisible.value = true
}

function jumpFromHistorySearch(messageId, options) {
  historySearchVisible.value = false
  return jumpToMessage(messageId, options)
}

/** 从编辑区提交普通文字或引用，群聊提及继续走现有 WS 协议。 */
function sendText({ text, quote, mentions }) {
  return quote ? im.sendQuotedText(text, quote, mentions) : im.sendText(text, mentions)
}

/** 视频消息：store 内完成"上屏→读时长→上传→发送"，失败保留本地可重发。 */
function sendVideoFile(file) {
  im.sendVideoMessage(file).catch(showChatFeedback)
}

function sendAttachment(file, conversationId) {
  im.sendAttachmentMessage(file, conversationId).catch(showChatFeedback)
}

/** 表情包消息：内置大表情无需上传，直接经 WebSocket 发出。 */
function sendSticker(url) {
  im.sendStickerMessage(url).catch(showChatFeedback)
}

/** 语音消息：store 内完成"上屏→上传→发送"，失败保留本地可重发。 */
function sendVoiceFile({ file, duration }) {
  im.sendVoiceMessage(file, duration).catch(showChatFeedback)
}

/** 撤回（服务端限 2 分钟内）。 */
function revokeMessage(message) {
  im.revokeMessage(message?.msgId).catch(showChatFeedback)
}

async function confirmDeletion(title, message, remove) {
  if (deletePending.value) return
  const confirmed = await confirm({ title, message, danger: true, confirmText: '删除' })
  if (!confirmed) return
  deletePending.value = true
  try {
    await remove()
  } catch (error) {
    showChatFeedback(error)
  } finally {
    deletePending.value = false
  }
}

function deleteMessage(message) {
  const id = message?.conversationId ?? im.currentConversationId
  if (id == null) return
  if (message?.failed && !message.msgId && message.clientMsgId) {
    return confirmDeletion('删除失败消息', '删除这条待重发消息及本地保存的内容。', async () => {
      if (!await im.discardFailedOutgoing(message.clientMsgId, id)) {
        showChatFeedback(new Error('消息状态已变化，请查看最新记录后再操作。'))
      }
    })
  }
  if (!message?.msgId) return
  return confirmDeletion('仅为我删除消息', '这条消息将从你的聊天记录中移除，其他人仍可查看。', async () => {
    await im.deleteMessage(message.msgId, id)
  })
}

function deleteConversation(conversation) {
  const id = conversation.conversationId
  const directory = conversation.chatType === 'group' ? '群聊' : '好友'
  const reopen = isFederatedDirectConversation(conversation)
    ? '可从共同跨站群的成员列表重新打开。'
    : `可从联系人中的「${directory}」重新打开。`
  return confirmDeletion('删除会话', `会话将从你的列表移除，聊天记录会保留。${reopen}`, async () => {
    await im.deleteConversation(id)
    await nextTick()
    sidebarEl.value?.focusConversation(im.currentConversationId)
  })
}

async function toggleConversationPin(conversation) {
  const id = String(conversation.conversationId)
  if (pinPending.value.has(id)) return
  pinPending.value.add(id)
  try {
    await im.setConversationPinned(conversation.conversationId, !conversation.pinnedAt)
  } catch (error) {
    showChatFeedback(error)
  } finally {
    pinPending.value.delete(id)
  }
}

async function toggleConversationMuted(conversation) {
  try {
    await im.setConversationMuted(conversation.conversationId, !conversation.notifyMuted)
  } catch (error) {
    showChatFeedback(error)
  }
}

/** 头像菜单拍一拍：按当前会话定位（群 groupId / 单聊 conversationId）。 */
function patFromBubble(message) {
  im.patUser(message?.senderId).catch(showChatFeedback)
}

async function loadLatest() {
  const id = im.currentConversationId
  if (!id) return
  try {
    await im.loadMessages(id, true)
    await nextTick()
    if (sameConversation(id, im.currentConversationId) && !im.currentHasNewer) chatWindowEl.value?.followOutgoing()
  } catch (error) {
    showChatFeedback(error)
  }
}

/** 引用、群置顶、消息收藏复用同一个历史定位入口。 */
async function jumpToMessage(messageId, { collapsePins = false, quiet = false, allowRevoked = true, mediaIndex } = {}) {
  const target = String(messageId ?? '')
  const conversationId = im.currentConversationId
  const request = ++jumpSequence
  const current = () => request === jumpSequence && sameConversation(conversationId, im.currentConversationId)
  const find = () => im.currentMessages.find((item) => String(item.msgId) === target)
  if (!conversationId || !queryId(target)) return false
  try {
    im.cancelHistoryJump(conversationId)
    if (!find()) await im.loadMessages(conversationId, true, false, { cursor: 'around', target })
    await nextTick()
    if (!current()) return false
    const message = find()
    if (message && (allowRevoked || Number(message.msgType) !== 4)
        && chatWindowEl.value?.jumpToMessageRow(target, collapsePins, mediaIndex)) return true
    if (!quiet) showChatFeedback({ message: '消息已删除或不在可见范围' })
  } catch (error) {
    if (!quiet && current()) showChatFeedback(error)
  }
  return false
}

function jumpToPin(messageId) {
  return jumpToMessage(messageId, { collapsePins: true })
}

function jumpFromGroupManage(messageId) {
  groupManageVisible.value = false
  return jumpToPin(messageId)
}

async function changeMessagePin(groupId, messageId, pinned) {
  if (!groupId || !messageId) return
  const key = `${groupId}:${messageId}`
  if (groupPinWrites.has(key)) return
  groupPinWrites.add(key)
  try {
    if (pinned) await im.pinGroupMessage(groupId, messageId)
    else await im.unpinGroupMessage(groupId, messageId)
    showChatFeedback({ message: pinned ? '已置顶' : '已取消置顶', tone: 'success' })
  } catch (error) {
    showChatFeedback(error)
  } finally {
    groupPinWrites.delete(key)
  }
}

function pinMessage(message) {
  if (canPinGroupMessage.value) return changeMessagePin(im.currentConversation.groupId, message.msgId, true)
}

function unpinMessage(messageId) {
  if (canPinGroupMessage.value) return changeMessagePin(im.currentConversation.groupId, messageId, false)
}

async function confirmUnpinMessage(message) {
  if (!canPinGroupMessage.value) return
  const groupId = im.currentConversation.groupId
  if (await confirm({ title: '取消群置顶', message: '此消息将从所有成员的群置顶列表移除。', confirmText: '取消置顶' })) {
    await changeMessagePin(groupId, message.msgId, false)
  }
}

async function favoriteMessage(message) {
  const conversation = im.currentConversation
  if (!conversation || !message?.msgId) return
  const source = conversation.chatType === 'group'
    ? { sourceType: 2, groupId: conversation.groupId }
    : { sourceType: 1, conversationId: conversation.conversationId }
  try {
    await addImFavorite({ ...source, messageId: message.msgId })
    showChatFeedback({ message: '已收藏，可在消息收藏中查看', tone: 'success' })
  } catch (error) {
    showChatFeedback(error)
  }
}

async function openFavorite(favorite) {
  if (favoriteJumpPending.value) return
  const request = ++favoriteRequest
  const link = ++linkRequest
  favoriteJumpPending.value = true
  favoriteJumpError.value = ''
  try {
    const conversation = Number(favorite.sourceType) === 2
      ? await im.openGroup(favorite.groupId)
      : await im.startConversation(favorite.peerUserId)
    if (request !== favoriteRequest || link !== linkRequest) return
    if (conversation) {
      keyword.value = ''
      tab.value = 'conversations'
      await activateConversation(conversation.conversationId, link)
      if (request !== favoriteRequest || link !== linkRequest) return
      const found = await jumpToMessage(favorite.messageId, { quiet: true, allowRevoked: false })
      if (request !== favoriteRequest) return
      if (found) return closeFavorites()
    }
    favoriteJumpError.value = '原会话或原消息不可用，已为你保留收藏内容'
  } catch {
    if (request === favoriteRequest) favoriteJumpError.value = '原会话或原消息不可用，已为你保留收藏内容'
  } finally {
    if (request === favoriteRequest) favoriteJumpPending.value = false
  }
}

function retryMessage(clientMsgId) {
  im.retryOutgoingMessage(clientMsgId).catch(showChatFeedback)
}

function markCurrentRead() {
  if (viewing.value && isChatForeground()) im.markRead().catch(() => {})
}

watch(viewing, (visible) => { im.chatVisible = visible }, { immediate: true, flush: 'sync' })
watch(() => props.windowMode, (mode) => {
  settleConfirmation(false)
  if (!contained.value) compactPanel.value = null
  pendingAnnouncement = null
  announcementVisible.value = false
  closeFavorites()
  settingsVisible.value = false
  if (mode !== 'full') {
    appearanceVisible.value = false
    appearanceOpener = null
  }
  if (mode === 'hidden') {
    historySearchVisible.value = false
    groupCreateVisible.value = false
    groupManageVisible.value = false
    groupProfileVisible.value = false
  }
})

/** 当前群会话的成员名录（气泡昵称/头像映射；单聊为空数组） */
const currentGroupMembers = computed(() => {
  const conversation = im.currentConversation
  if (conversation?.chatType !== 'group') return []
  return im.groupMembers[conversation.groupId] || []
})
const currentGroupPins = computed(() => {
  const id = im.currentConversation?.groupId
  return (im.groupPins[id] || []).map(pin => ({
    ...pin,
    senderNickName: im.groupDisplayName(id, pin.senderId, pin.senderNickName),
    pinnedByName: im.groupDisplayName(id, pin.pinnedBy, pin.pinnedByName)
  }))
})
const isCurrentGroupArchived = computed(() => isArchivedFederationMirror(im.currentConversation?.federation))
const canShareGroupVote = computed(() => currentIsGroupChat.value
  && im.currentConversation.federation?.role === 'owner' && !im.currentConversation.federation.archived)
const canPinGroupMessage = computed(() => currentIsGroupChat.value
  && im.currentConversation.federation?.role !== 'mirror'
  && !isCurrentGroupArchived.value
  && [1, 2].includes(Number(im.currentConversation.myRole)))

watch(() => {
  const id = announcementContext.value?.groupId
  return id && [im.conversations, im.groupContacts].some((list) => list.some((item) => sameConversation(item.groupId, id)))
}, (available) => {
  if (!available) announcementVisible.value = false
})
watch(accountId, (id, previous) => {
  if (previous != null && !sameConversation(id, previous)) {
    announcementVisible.value = false
    closeFavorites()
    settingsVisible.value = false
  }
})
watch(() => auth.token, (token) => {
  if (token) imAppearance.loadMine().catch(() => {})
}, { immediate: true })

/** 当前会话正在输入的成员 ID：单聊即对方，群聊由聊天窗按成员名录解析成称呼。按 ID 升序，多人时名单顺序稳定。 */
const typingUserIds = computed(() => Object.keys(im.typingByConversation[im.currentConversationId] || {})
  .sort((left, right) => Number(left) - Number(right)))

/** 退群/解散成功：本地退出会话（WS group_event 同步其他端） */
function onGroupLeft(groupId) {
  groupProfileVisible.value = false
  const current = sameConversation(im.currentConversation?.groupId, groupId)
  im.removeGroup(groupId)
  if (current) backToConversations()
}

const queryId = (value) => typeof value === 'string' && /^[1-9]\d*$/.test(value) ? value : null
const deepLinkConversation = computed(() => {
  const conversationId = queryId(route.query.conversationId)
  const groupId = queryId(route.query.groupId)
  return conversationId || (groupId ? `g${groupId}` : null)
})
const deepLinkUser = computed(() => queryId(route.query.userId) || queryId(route.query.user))

async function openDeepLink(conversationId) {
  const request = ++linkRequest
  const account = accountId.value
  deepLinkError.value = ''
  const found = () => im.conversations.some((item) => sameConversation(item.conversationId, conversationId))
  try {
    // 首次进入时，实时连接的后续刷新可能让更早的列表响应失效。
    if (!found()) await im.loadConversations()
    if (request !== linkRequest || (account != null && account !== accountId.value)) return
    if (!found()) {
      if (im.conversationError) throw new Error(im.conversationError)
      deepLinkError.value = '你当前无法访问此会话，可能已退出或会话已解散。'
      im.currentConversationId = null
      return
    }
    await im.selectConversation(conversationId)
    if (inApp && queryId(route.query.messageId)) {
      await jumpToMessage(route.query.messageId, { quiet: true })
    }
  } catch {
    if (request !== linkRequest || (account != null && account !== accountId.value)) return
    deepLinkError.value = '未能载入会话。返回列表后可再次打开。'
    im.currentConversationId = null
  }
}

function syncRouteConversation(retainSelection = false) {
  if (!routeReady || route.name !== 'PortalChat') return
  if (deepLinkConversation.value) {
    if (!sameConversation(im.currentConversationId, deepLinkConversation.value)) {
      closeCompactPanel()
      return openDeepLink(deepLinkConversation.value)
    } else if (inApp && queryId(route.query.messageId)) {
      return jumpToMessage(route.query.messageId, { quiet: true })
    }
  } else if (deepLinkUser.value) {
    closeCompactPanel()
    return openInvite(deepLinkUser.value)
  } else if (!retainSelection) {
    linkRequest += 1
    deepLinkError.value = ''
    im.currentConversationId = null
  }
}

watch([() => route.name, deepLinkConversation, deepLinkUser], ([name], [previousName]) => {
  if (name === 'PortalChat') syncRouteConversation(name !== previousName)
})

if (inApp) {
  // App 从新壳层切入旧聊天页时，SiteLayout 异步加载期间 windowMode 曾短暂为 hidden，挂载完成切回 full 后补一次深链同步
  watch(() => props.windowMode, (mode, previousMode) => {
    if (mode === 'full' && previousMode === 'hidden' && routeReady && route.name === 'PortalChat'
      && (deepLinkUser.value || (deepLinkConversation.value && !im.currentConversationId))) {
      syncRouteConversation()
    }
  })
}

// 被移出群聊或群解散时，store 会清除当前会话，同步清除对应的地址。
watch(() => im.currentConversationId, (id, previous) => {
  if (id == null && !deepLinkError.value && sameConversation(previous, deepLinkConversation.value)) {
    replaceConversationQuery()?.catch(showChatFeedback)
  }
})

function backToConversations() {
  if (chatWindowEl.value?.recording) {
    // 返回只结束录制，留在会话中试听；再次返回沿用既有草稿保存。
    chatWindowEl.value.stopRecording(false)
    return
  }
  const previous = im.currentConversationId
  linkRequest += 1
  deepLinkError.value = ''
  if (sameConversation(previous, deepLinkConversation.value)) im.currentConversationId = null
  else {
    replaceConversationQuery()?.catch(showChatFeedback)
    im.currentConversationId = null
  }
  nextTick(() => sidebarEl.value?.focusConversation(previous))
}

/** 键盘是否已收起（视口恢复到接近整屏）：此时页面本就无可滚动内容，任何滚动偏移都是浏览器为聚焦输入补偿出的残留 */
function isKeyboardClosed() {
  const viewport = window.visualViewport
  return !viewport || viewport.height >= window.innerHeight - 4
}

/** 重测可视视口并修复键盘收起后的残留状态（resize 与 focusout 兜底共用）。 */
function syncViewportHeight() {
  const viewport = window.visualViewport
  viewportHeight.value = viewport ? viewport.height * viewport.scale : null
  // 键盘收起后部分手机 webview 不回滚页面：整页停在半空，输入区下方露出 body 底色（空白条）。主动归零。
  // 只在键盘已收起时归位——键盘弹出期间浏览器正是靠这个补偿滚动把输入框顶到键盘上方的，不能动。
  if (props.windowMode === 'full' && narrowScreen.value && isKeyboardClosed() && window.scrollY > 0) {
    window.scrollTo(0, 0)
  }
}

onMounted(async () => {
  stopChatVisibility = watchChatVisibility(() => {
    markCurrentRead()
    refreshNotificationPermission()
  })
  if (!inApp) window.addEventListener('focus', refreshNotificationPermission)
  if (!inApp) window.navigator.permissions?.query({ name: 'notifications' }).then((status) => {
    if (disposed) return
    notificationPermissionStatus = status
    refreshNotificationPermission()
    status.addEventListener('change', refreshNotificationPermission)
  }).catch(() => { /* 不支持查询的浏览器在窗口重新获得焦点时检查。 */ })
  // 移动端软键盘适配：跟随 visualViewport 收缩聊天区高度，输入框始终贴在键盘上方；
  // 桌面端 visualViewport 高度即视口高度，设置该变量无副作用。
  window.visualViewport?.addEventListener('resize', syncViewportHeight)
  syncViewportHeight()
  // 兜底：微信 XWeb 等收起键盘不触发 visualViewport resize——输入失焦后延时重测，
  // 把停留在"键盘高度"的 --chat-visual-vh 与残留滚动一并修正
  onViewportFocusOut = (event) => {
    const target = event.target
    if (!target?.closest('.chat-page') || (target.tagName !== 'TEXTAREA' && target.tagName !== 'INPUT')) return
    window.clearTimeout(viewportTimer)
    viewportTimer = window.setTimeout(() => {
      syncViewportHeight()
    }, 350)
  }
  document.addEventListener('focusout', onViewportFocusOut)
  // 注意：这里不能锁 documentElement 的 overflow——部分 webview 键盘弹出时
  // visualViewport 不 resize，输入框上浮全靠浏览器补偿滚动整页，锁了输入框就留在键盘后面。
  try {
    await im.initialize()
    // 恢复未完成的图片外发（一律标记失败待重发）；需要本人 userId 判定消息归属
    if (!auth.userInfo) {
      try { await auth.fetchUser() } catch { /* 恢复降级：senderId 由 socket 补齐 */ }
    }
    await im.restorePendingImages(auth.userInfo?.userId ?? null)
    if (!disposed) {
      routeReady = true
      if (linkRequest === 0) await syncRouteConversation()
    }
  } catch (error) {
    showChatFeedback(error)
  }
})

onBeforeUnmount(() => {
  disposed = true
  im.chatVisible = false
  linkRequest += 1
  jumpSequence += 1
  favoriteRequest += 1
  stopChatVisibility?.()
  window.removeEventListener('focus', refreshNotificationPermission)
  notificationPermissionStatus?.removeEventListener('change', refreshNotificationPermission)
  window.visualViewport?.removeEventListener('resize', syncViewportHeight)
  if (onViewportFocusOut) {
    document.removeEventListener('focusout', onViewportFocusOut)
  }
  window.clearTimeout(viewportTimer)
  window.clearTimeout(searchTimer)
})

defineExpose({ preserveLayout: () => chatWindowEl.value?.preserveLayout() })
</script>

<style scoped>
.chat-page {
  --chat-height: min(100dvh, var(--chat-visual-vh, 100dvh));
  position: relative;
  display: grid;
  grid-template-columns: clamp(232px, 29vw, 308px) minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr);
  width: min(1320px, 100%);
  height: calc(var(--chat-height) - var(--screen-nav-height) - var(--vx-safe-top, env(safe-area-inset-top, 0px)));
  margin-inline: auto;
  background: var(--portal-bg, var(--screen-bg-page));
  overflow: hidden;
  font-family: var(--portal-sans, var(--screen-font-sans));
}
.chat-page__sidebar,.chat-page__window { min-height: 0; }
.chat-page.is-floating {
  flex: 1;
  width: 100%;
  min-height: 0;
  height: auto;
  border-radius: 0 0 14px 14px;
  overscroll-behavior: contain;
}

.chat-page__mini-button {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 5px;
  min-height: 36px;
  padding: 0 9px;
  color: var(--portal-accent);
  background: transparent;
  border: 1px solid transparent;
  border-radius: 8px;
  font: 600 13px var(--portal-sans);
  white-space: nowrap;
  cursor: pointer;
}

.chat-page__mini-button:hover { background: var(--portal-soft); }
.chat-page__favorites-button { display:grid;width:40px;height:40px;flex:none;place-items:center;color:var(--screen-text-regular);background:var(--portal-surface,var(--screen-bg-card));border:1px solid var(--screen-border-hairline);border-radius:50%;cursor:pointer; }
.chat-page__favorites-button:hover { background:var(--portal-soft,var(--screen-bg-soft));border-color:var(--screen-border-hover); }
.chat-page__favorites-button:focus-visible { outline:2px solid var(--screen-border-focus);outline-offset:2px; }
.chat-page__mini-button:focus-visible { outline: 2px solid var(--portal-accent); outline-offset: 1px; }
.chat-page.is-floating :deep(.chat-sidebar__content) { overscroll-behavior: contain; }
.chat-page__confirm-outlet { position:absolute;inset:0;z-index:26;pointer-events:none; }
.chat-page__confirm-outlet.is-over-panel { z-index:41; }
.chat-page.has-permission-banner { grid-template-rows: auto minmax(0, 1fr); }
.chat-page__permission-banner {
  grid-column: 1 / -1;
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px;
  min-height: 46px;
  padding: 5px 12px;
  color: var(--screen-text-secondary);
  background: var(--portal-soft, var(--screen-bg-soft));
  border-block: 1px solid var(--screen-border-hairline);
  font-size: 13px;
}
.chat-page__permission-items {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 4px 22px;
}
.chat-page__permission-item {
  display: flex;
  gap: 7px;
  align-items: center;
  min-width: 0;
}
.chat-page__permission-item > svg { flex: none; }
.chat-page.is-floating .chat-page__permission-items { justify-content: flex-start; }
.chat-page__permission-enable {
  flex: none;
  min-height: 32px;
  padding: 2px 12px;
  color: var(--screen-text-on-primary);
  background: var(--screen-color-primary);
  border: 0;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
.chat-page__permission-enable:hover:not(:disabled) { background: var(--screen-color-primary-hover); }
.chat-page__permission-enable:disabled { opacity: .65; cursor: wait; }
.chat-page__permission-dismiss {
  display: grid;
  width: 32px;
  height: 32px;
  padding: 0;
  place-items: center;
  color: inherit;
  background: transparent;
  border: 0;
  border-radius: 50%;
  cursor: pointer;
}
.chat-page__permission-dismiss:hover { background: var(--portal-surface, var(--screen-bg-card)); }
.chat-page__permission-banner button:focus-visible { outline: 2px solid var(--portal-accent); outline-offset: 2px; }

.chat-page.is-compact { grid-template-columns: minmax(0, 1fr); }
.chat-page.is-compact .chat-page__window { display:none; }
.chat-page.is-compact.is-chat-open .chat-page__sidebar { display:none; }
.chat-page.is-compact.is-chat-open .chat-page__window { display:flex; }

@media (max-width:767px) {
  .chat-page:not(.is-floating, .is-chat-open) {
    height: calc(var(--chat-height) - var(--screen-nav-height) - var(--portal-dock-space, 0px) - var(--vx-safe-top, env(safe-area-inset-top, 0px)) - env(safe-area-inset-bottom, 0px));
  }
  .chat-page__mini-button { min-height: 44px; }
  .chat-page__favorites-button { width: 40px; height: 40px; }
  .chat-page__permission-items { justify-content: flex-start; }
  .chat-page__permission-enable { min-height: 44px; }
  .chat-page__permission-dismiss { width: 44px; height: 44px; }
}

@media (max-width:767px) and (prefers-reduced-motion: no-preference) {
  .chat-page.is-chat-open .chat-page__window { animation: chat-view-in var(--portal-motion-fast, 160ms) ease-out both; }
}

@media (prefers-reduced-motion: no-preference) {
  html[data-veqnix-legacy] .chat-page.is-compact.is-chat-open .chat-page__window {
    animation: vx-chat-enter var(--vx-page-motion) both;
  }
  html[data-veqnix-legacy] .chat-page.is-compact:not(.is-chat-open) .chat-page__sidebar {
    animation: vx-chat-return var(--vx-page-motion) both;
  }
}
@keyframes vx-chat-enter { from { transform: translate3d(100%,0,0); opacity: .88; } }
@keyframes vx-chat-return { from { transform: translate3d(-24%,0,0); opacity: .52; } }

@keyframes chat-view-in {
  from { opacity: .75; }
  to { opacity: 1; }
}

/* 科技主题外框全息景深与 HUD 边角光束 */
html[data-portal-theme='tech'] .chat-page {
  border-inline: 1px solid color-mix(in srgb, var(--screen-color-accent) 22%, transparent);
  box-shadow:
    inset 0 1px 0 color-mix(in srgb, var(--screen-color-accent) 28%, transparent),
    0 0 42px color-mix(in srgb, var(--screen-color-accent) 9%, transparent);
}

html[data-portal-theme='tech'] .chat-page::before,
html[data-portal-theme='tech'] .chat-page::after {
  position: absolute;
  z-index: 12;
  width: 24px;
  height: 24px;
  pointer-events: none;
  content: '';
}

html[data-portal-theme='tech'] .chat-page::before {
  top: 6px;
  left: 6px;
  border-top: 2px solid color-mix(in srgb, var(--screen-color-accent) 72%, transparent);
  border-left: 2px solid color-mix(in srgb, var(--screen-color-accent) 72%, transparent);
  box-shadow: -2px -2px 12px color-mix(in srgb, var(--screen-color-accent) 32%, transparent);
}

html[data-portal-theme='tech'] .chat-page::after {
  right: 6px;
  bottom: 6px;
  border-right: 2px solid color-mix(in srgb, var(--screen-color-primary) 72%, transparent);
  border-bottom: 2px solid color-mix(in srgb, var(--screen-color-primary) 72%, transparent);
  box-shadow: 2px 2px 12px color-mix(in srgb, var(--screen-color-primary) 30%, transparent);
}

html[data-portal-theme='tech'] .chat-page__permission-banner {
  background: linear-gradient(90deg,
    color-mix(in srgb, var(--screen-color-accent) 12%, var(--screen-bg-page)),
    color-mix(in srgb, var(--screen-color-primary) 9%, var(--screen-bg-page)) 50%,
    color-mix(in srgb, var(--screen-color-accent) 12%, var(--screen-bg-page)));
  border-block-color: color-mix(in srgb, var(--screen-color-accent) 24%, transparent);
}
@media (max-width: 767px) {
  .chat-page .chat-page__favorites-button { background: transparent; border: 0; width: 44px; height: 44px; }
}
</style>
