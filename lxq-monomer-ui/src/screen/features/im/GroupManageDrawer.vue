<template>
  <!-- 群管理抽屉：群信息编辑（群主+管理员）、成员管理（拉人全员可拉，踢人/管理员按角色矩阵显隐）、退群/解散 -->
  <Teleport to="body">
    <Transition name="group-drawer" appear @after-leave="emit('closed')">
    <div v-if="visible" class="im-overlay group-drawer__mask" @pointerdown="onMask" @keydown="onDrawerKeydown">
      <div ref="panel" class="group-drawer" role="dialog" aria-label="群管理" tabindex="-1"
             :aria-modal="!memberProfileVisible || undefined" :data-side="mobile ? 'bottom' : 'right'"
             :data-detent="sheetDetent" :data-dragging="dragging || undefined" :style="drawerStyle">
        <button v-if="mobile" type="button" class="group-drawer__handle" :inert="inviteVisible || !!view"
                :aria-label="detent === 'full' ? '收起群管理' : '展开群管理'"
                :aria-controls="bodyId" :aria-expanded="detent === 'full'"
                @click="onHandleClick" @keydown="onHandleKeydown"
                @pointerdown="startDrag" @pointermove="moveDrag" @pointerup="finishDrag"
                @pointercancel="cancelDrag" @lostpointercapture="cancelDrag">
          <span aria-hidden="true"></span>
        </button>
        <header class="group-drawer__header" :inert="inviteVisible || !!view">
          <strong>
            <span class="group-drawer__tech-prefix" aria-hidden="true">&gt;&gt;&gt;</span>
            <AppIcon name="users" :size="20" /><span class="group-drawer__title-label">群聊信息</span>
            <small class="group-drawer__tech-name">{{ conversation?.groupName || '未命名群聊' }}</small>
          </strong>
          <button ref="closeButton" type="button" aria-label="关闭" @click="close">
            <AppIcon name="close" :size="15" />
          </button>
        </header>

        <div :id="bodyId" class="group-drawer__body" :inert="inviteVisible || !!view">
          <section class="group-drawer__identity">
            <DrawerLandscape balloon />
            <div class="group-drawer__avatar" :role="canEditGroupInfo ? 'button' : undefined"
                 :tabindex="canEditGroupInfo ? 0 : undefined" @keydown.enter.prevent="pickAvatar" @keydown.space.prevent="pickAvatar" :class="{ 'is-editable': canEditGroupInfo }"
                 :title="canEditGroupInfo ? '更换群头像' : ''" @click="pickAvatar">
              <GroupAvatar :name="conversation?.groupName" :src="avatarValue" :members="rosterAvatars" :size="52" />
              <span v-if="canEditGroupInfo" class="group-drawer__avatar-mask">
                <AppIcon name="image" :size="16" />
              </span>
            </div>
            <!-- 文件输入放在头像容器外，避免点击事件冒泡后再次打开选择器。 -->
            <input v-if="canEditGroupInfo" ref="avatarInputEl" type="file" accept="image/png,image/jpeg,image/gif,image/webp" hidden
                   @click.stop @change="onAvatarPicked" />
            <div class="group-drawer__name-block">
              <div v-if="!editingName" class="group-drawer__name-line">
                <strong>{{ conversation?.groupName }}</strong>
                <button v-if="canEditGroupInfo" type="button" class="group-drawer__icon-btn" title="修改群名"
                        aria-label="修改群名" @click="startEditName">
                  <AppIcon name="edit" :size="14" />
                </button>
              </div>
              <div v-else class="group-drawer__name-edit">
                <input ref="nameInputEl" v-model="nameDraft" type="text" aria-label="群名" maxlength="30"
                       @keydown.enter.prevent="saveName" @keydown.esc.stop.prevent="editingName = false" />
                <button type="button" title="保存" aria-label="保存群名" :disabled="acting" @click="saveName">
                  <AppIcon name="check" :size="14" />
                </button>
                <button type="button" title="取消" aria-label="取消修改" @click="editingName = false">
                  <AppIcon name="close" :size="14" />
                </button>
              </div>
              <small><AppIcon :name="isOwner ? 'crown' : 'user'" :size="14" />{{ myRoleText }} · {{ memberCount }} 人<span v-if="isFederated && !isArchived">跨站已开启</span><template v-if="iAmMuted"> · 已被禁言</template></small>
            </div>
          </section>

          <section class="group-drawer__section">
            <h3>群成员
              <button type="button" @click="openView('members', $event)">
                查看全部<AppIcon name="chevron-right" :size="14" />
              </button>
            </h3>
            <GroupMembersSubView preview v-bind="rosterProps" @activate="activateMember"
                                 @profile="openMemberProfile" @invite="openInvite" />
          </section>

          <div v-if="botPending" class="group-bot-link is-pending" :class="{ 'is-member': !canEditGroupInfo }" aria-hidden="true">
            <span class="drawer-icon"><AppIcon name="sparkles" :size="21" /></span>
            <span><strong>群机器人</strong><small>正在读取配置…</small></span>
          </div>
          <button v-else-if="botState" class="group-bot-link" :class="{ 'is-member': !canEditGroupInfo }" type="button" @click="openView('bot', $event)">
            <BotPortrait :src="botState.botAvatar" :name="botState.botName" :size="46" />
            <span>
              <strong>{{ canEditBot ? '群智能机器人' : '我的机器人偏好与查询' }}</strong>
              <small :class="{ enabled:botState.enabled }">{{ botState.botName }} · {{ botState.enabled ? '已启用' : '已停用' }}</small>
              <small v-if="!canEditBot && botState.enabled">输入 @{{ botState.botName }} 提问</small>
            </span>
            <AppIcon name="sparkles" :size="23" />
            <AppIcon name="chevron-right" :size="17" />
          </button>

          <section class="group-drawer__section">
            <h3>群内容与协作</h3>
            <div class="group-drawer__announcement" role="group" aria-label="公告操作">
              <button type="button" class="group-row" aria-label="查看群公告" @click="openAnnouncement(false)">
                <span class="drawer-icon amber"><AppIcon name="megaphone" :size="17" /></span>群公告<small>{{ announcementPreview || '未设置' }}</small>
                <AppIcon name="chevron-right" :size="14" />
              </button>
              <button v-if="canEditSharedInfo" type="button" aria-label="编辑群公告" title="编辑群公告" @click="openAnnouncement(true)">
                <AppIcon name="edit" :size="16" />
              </button>
            </div>
            <button type="button" class="group-row" @click="openView('pins', $event)">
              <span class="drawer-icon rose"><AppIcon name="pin" :size="17" /></span>群置顶<small>{{ pins.length }} 条</small><AppIcon name="chevron-right" :size="14" />
            </button>
            <button type="button" class="group-row" @click="openView('activities', $event)">
              <span class="drawer-icon sky"><AppIcon name="history" :size="17" /></span>群历史动态<small>查看群内变动</small><AppIcon name="chevron-right" :size="14" />
            </button>
            <button v-if="showFederation" type="button" class="group-row" @click="openView('federation', $event)">
              <span class="drawer-icon jade"><AppIcon name="globe" :size="17" /></span>
              跨站群聊<small>{{ federationSummary }}</small><AppIcon name="chevron-right" :size="14" />
            </button>
          </section>

          <section class="group-drawer__section">
            <h3>我在本群的设置<small>仅对我生效</small></h3>
            <button type="button" class="group-row" :disabled="isArchived" :aria-expanded="editingIdentity"
                    aria-label="我的群昵称" @click="toggleIdentity">
              <span class="drawer-icon iris"><AppIcon name="user" :size="17" /></span>我的群昵称<small>{{ myGroupNickname || '使用原昵称' }}</small>
              <AppIcon v-if="!isArchived" :name="editingIdentity ? 'close' : 'chevron-right'" :size="14" />
            </button>
            <form v-if="editingIdentity && !isArchived" class="group-identity" @submit.prevent="saveIdentity">
              <input ref="identityInput" v-model="identityNicknameDraft" type="text" maxlength="30"
                     aria-label="我的群昵称" placeholder="留空显示原昵称" :disabled="identitySaving"
                     @keydown.esc.stop.prevent="editingIdentity = false" />
              <button type="submit" :disabled="identitySaving || identityNicknameDraft.trim() === myGroupNickname">
                {{ identitySaving ? '保存中…' : '保存昵称' }}
              </button>
            </form>
            <GroupCollaboration v-if="inApp && groupId" :can-federate="federation?.role === 'owner' && !federation?.archived" :key="groupId" :group-id="groupId" :account-id="currentUserId" :read-only="isArchived" />
    <GroupHeaderSettings v-if="groupId" :key="groupId" :conversation="conversation" inline />
          </section>
        </div>

        <footer v-if="canLeave || canDissolve" class="group-drawer__footer" :inert="inviteVisible || !!view">
          <button v-if="canLeave" type="button" class="group-drawer__leave" :disabled="acting" @click="requestExit('leave')"><AppIcon name="logout" :size="16" />退出群聊</button>
          <button v-if="canDissolve" type="button" class="group-drawer__dissolve" :disabled="acting" @click="requestExit('dissolve')"><AppIcon name="trash" :size="16" />解散该群</button>
        </footer>

        <Transition name="group-level">
          <section v-if="view || federationVisited" v-show="!!view" class="group-drawer__invite" :inert="inviteVisible || !view"
                   :aria-label="view === 'federation' ? undefined : titles[view]">
            <header>
              <button ref="backButton" type="button" aria-label="返回" @click="back">
                <AppIcon name="arrow-left" :size="16" />返回
              </button>
              <strong>{{ titles[view] }}</strong>
              <button type="button" class="sub-close" aria-label="关闭群管理" @click="close">
                <AppIcon name="close" :size="17" />
              </button>
            </header>
            <div ref="detail" class="group-drawer__detail">
              <GroupMembersSubView v-if="view === 'members'" v-bind="rosterProps" @activate="activateMember"
                                   @profile="openMemberProfile" @invite="openInvite" />
              <template v-if="view === 'pins'">
                <GroupPinList v-if="pins.length" :key="groupId" :pins="pins" compact :can-manage="canEditSharedInfo"
                              @jump="emit('jump-pin', $event)" @unpin="emit('unpin', $event)" />
                <p v-else class="group-drawer__hint empty-pins"><AppIcon name="pin" :size="25" />暂无置顶消息</p>
              </template>
              <GroupActivitiesSubView v-if="view === 'activities'" :group-id="groupId" :current-user-id="currentUserId" />
              <GroupBotSubView v-if="view === 'bot' && botState" :key="groupId" :group-id="groupId" :bot-state="botState"
                               :can-edit-bot="canEditBot" :is-federated="isFederated" @saved="botState = $event; refresh()" />
              <div v-if="federationVisited" v-show="view === 'federation'">
                <GroupFederationPanel :group-id="groupId" :federation="federation"
                                      @change="im.updateGroupFederation($event)" />
              </div>
            </div>
          </section>
        </Transition>

        <Transition name="group-level">
          <!-- 邀请成员面板 -->
          <div v-if="inviteVisible" class="group-drawer__invite">
            <header>
              <button ref="inviteBackButton" type="button" aria-label="返回" @click="inviteVisible = false">
                <AppIcon name="arrow-left" :size="16" />
              </button>
              <strong>邀请成员</strong>
              <button type="button" class="group-drawer__invite-submit" :disabled="!inviteSelected.length || inviting"
                      @click="submitInvite">
                {{ inviting ? '邀请中…' : `邀请（${inviteSelected.length}）` }}
              </button>
            </header>
            <label class="group-drawer__invite-search" data-search-field>
              <AppIcon name="search" :size="15" />
              <input v-model="inviteKeyword" type="search" maxlength="30" placeholder="搜索昵称或账号" />
            </label>
            <div v-sliding-highlight="{ items: '.group-drawer__invite-user' }" class="group-drawer__invite-list">
              <div v-if="inviteLoading && !inviteUsers.length" class="group-drawer__hint tech-loading tech-loading--inline">
                <span class="group-drawer__ink-only">正在加载…</span>
                <span class="group-drawer__tech-only">候选成员同步中…</span>
              </div>
              <button v-for="user in displayedInviteUsers" :key="user.userId" type="button" class="group-drawer__invite-user"
                      :class="{ 'is-checked': inviteChecked(user), 'is-disabled': inGroup(user) }"
                      :disabled="inGroup(user)" :aria-pressed="inviteChecked(user) || inGroup(user)" @click="inviteToggle(user)">
                <AvatarPendant :name="inviteName(user)" :src="user.avatar" :size="34"
                               :frame="imAppearance.appearanceFor(user.userId)?.avatarFrameId" />
                <span class="group-drawer__invite-copy">
                  <strong>{{ inviteName(user) }}</strong>
                  <small>@{{ user.userName }}{{ inGroup(user) ? ' · 已在群中' : '' }}</small>
                </span>
                <i class="group-drawer__invite-check">
                  <AppIcon v-if="inviteChecked(user) || inGroup(user)" name="check" :size="12" />
                </i>
              </button>
              <p v-if="!inviteLoading && !inviteUsers.length" class="group-drawer__hint">没有找到匹配用户</p>
              <button v-if="inviteHasMore" type="button" class="group-drawer__more" :disabled="inviteLoading"
                      @click="searchInvite(invitePage + 1)">
                <template v-if="inviteLoading">
                  <span class="group-drawer__ink-only">加载中…</span>
                  <span class="group-drawer__tech-only">候选成员同步中…</span>
                </template>
                <template v-else>加载更多用户</template>
              </button>
            </div>
          </div>
        </Transition>
      </div>
    </div>
    </Transition>
  </Teleport>

  <AppConfirm :state="confirmState" @settle="settle" />
  <!-- 与聊天头像完全复用同一资料卡；群管理权限操作只通过可选上下文操作区追加。 -->
  <ProfileCard :visible="visible && memberProfileVisible" :loading="memberProfileLoading"
               :profile="memberProfileData" :group-id="groupId" :self-id="currentUserId"
               :x="memberProfileX" :y="memberProfileY" elevated
               context-label="群成员管理" :context-actions="memberProfileActions"
               :context-busy="acting ? (memberActionKey || 'busy') : ''" :show-appearance-action="showAppearanceAction"
               @close="closeMemberProfile(true)" @saved="onMemberProfileSaved"
               @message="startMemberConversation" @context-action="runMemberAction"
               @appearance="emit('appearance', $event)"
               @error="feedback.error" />
  <BotProfile ref="botProfile" />
  <AppModal :model-value="!!avatarPreview" placement="center" title="设置群头像" width="350px"
            @update:model-value="clearAvatarPreview">
    <img v-if="avatarPreview" class="avatar-preview" :src="avatarPreview" alt="新群头像预览" />
    <template #footer>
      <AppButton type="plain" @click="clearAvatarPreview">取消</AppButton>
      <AppButton @click="saveAvatar">保存头像</AppButton>
    </template>
  </AppModal>
  <GroupMemberConfirm ref="memberConfirm" />
</template>

<script setup>
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import GroupMemberConfirm from './GroupMemberConfirm.vue'
import BotProfile from '@/screen/features/im/BotProfile.vue'
import feedback from '@/utils/feedback'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useId, watch } from 'vue'
const botProfile = ref(null)
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { useMediaQuery } from '@vueuse/core'
import DrawerLandscape from '@/screen/shared/ui/DrawerLandscape.vue'
import BotPortrait from './BotPortrait.vue'
import './groupDrawerControls.css'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import GroupAvatar from '@/screen/features/im/GroupAvatar.vue'
import ProfileCard from '@/screen/features/im/ProfileCard.vue'
import AvatarPendant from '@/screen/features/im/AvatarPendant.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import GroupMembersSubView from './GroupMembersSubView.vue'
import GroupActivitiesSubView from './GroupActivitiesSubView.vue'
import GroupBotSubView from './GroupBotSubView.vue'
import { useLiveImProfiles } from '@/screen/features/im/useLiveImProfiles'
import GroupPinList from './GroupPinList.vue'
import GroupFederationPanel from './GroupFederationPanel.vue'
import { inApp } from '@/screen/shared/native'
import GroupCollaboration from './GroupCollaboration.vue'
import GroupHeaderSettings from './GroupHeaderSettings.vue'
import { isArchivedFederationMirror, usesFederatedGroupRules } from '@/screen/entities/im/federation'
import {
  dissolveImGroup,
  fetchImGroupBot,
  fetchImUsers,
  inviteImGroupMembers,
  leaveImGroup,
  updateImGroup,
  uploadImFile
} from '@/screen/entities/im/api'
import { normalizeGroupAvatarUrl } from '@/screen/entities/im/media'
import { buildGroupMemberActions, executeGroupMemberAction } from '@/screen/features/im/groupMemberActions.js'
import { useImStore } from '@/screen/app/store/im'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { useRemarkStore } from '@/screen/app/store/remark'
import { isBotMember } from '@/screen/entities/im/mentions'

const props = defineProps({
  visible: { type: Boolean, default: false },
  /** 群会话对象（chatType=group，含 groupId/groupName/groupAvatar/memberCount/myRole） */
  conversation: { type: Object, default: null },
  pins: { type: Array, default: () => [] },
  currentUserId: { type: [Number, String], default: null },
  showAppearanceAction: { type: Boolean, default: false },
  federatedDirectPending: { type: String, default: '' },
  federatedDirectError: { type: String, default: '' }
})
const emit = defineEmits(['close', 'closed', 'left', 'message', 'message-federated', 'open-announcement', 'jump-pin', 'unpin', 'appearance'])

const panel = ref(null)
const closeButton = ref(null)
const inviteButton = ref(null)
const inviteBackButton = ref(null)
const mobile = useMediaQuery('(max-width: 767px)')
const bodyId = `group-drawer-body-${useId()}`
const detent = ref('half')
const dragOffset = ref(0)
const dragging = ref(false)
const viewport = ref(null)
const drawerStyle = computed(() => mobile.value ? {
  '--drawer-drag': `${dragOffset.value}px`,
  '--drawer-viewport': viewport.value ? `${viewport.value.height}px` : undefined,
  '--drawer-keyboard': viewport.value ? `${viewport.value.bottom}px` : undefined
} : undefined)
let previousFocus
let memberProfileTrigger
let gesture
let dragFrame
let suppressPointerClick = false

const DETENT_DISTANCE = 55
const CLOSE_VELOCITY = .65
const VELOCITY_WINDOW = 120
const DRAG_SLOP = 6
const TAB_TARGETS = 'a[href], button, input:not([type="hidden"]), select, textarea, [tabindex], [contenteditable="true"]'

onBeforeUnmount(() => {
  document.removeEventListener('keydown', onDrawerKeydown)
  resetDrag()
  memberProfileRequestId += 1
  window.clearTimeout(inviteTimer)
})

const im = useImStore()
const imAppearance = useImAppearanceStore()
const remarkStore = useRemarkStore()
const loading = ref(false)
const acting = ref(false)
const editingName = ref(false)
const nameDraft = ref('')
const nameInputEl = ref(null)
const avatarInputEl = ref(null)
const avatarValue = ref('')

// ---- 成员资料卡：与聊天资料卡共用数据接口与展示，只追加群管理动作。 ----
const memberConfirm = ref(null)
const memberProfileVisible = ref(false)
watch([() => props.conversation?.groupId, memberProfileVisible], () => memberConfirm.value?.cancel())
const memberProfileLoading = ref(false)
const memberProfileData = ref(null)
const memberProfileUserId = ref(null)
const memberProfileX = ref(0)
const memberProfileY = ref(0)
const memberActionKey = ref('')
let memberProfileRequestId = 0

// ---- 邀请面板 ----
const inviteVisible = ref(false)
const inviteKeyword = ref('')
const inviteUsers = ref([])
const inviteSelected = ref([])
const liveInviteProfile = useLiveImProfiles(() => props.visible && inviteVisible.value
  ? inviteUsers.value.map(({ userId }) => userId)
  : [])
const displayedInviteUsers = computed(() => inviteUsers.value.map(liveInviteProfile))
const inviteLoading = ref(false)
const inviteHasMore = ref(false)
const invitePage = ref(1)
const inviting = ref(false)
let inviteTimer

const { confirmState, confirm, settle } = useConfirm()
const view = ref('')
const sheetDetent = computed(() => mobile.value ? (view.value || inviteVisible.value ? 'full' : detent.value) : undefined)
const reducedMotion = useMediaQuery('(prefers-reduced-motion: reduce)')

// 高度只切换一次，用位移衔接前后位置，避免每帧重排成员列表和输入区。
watch(sheetDetent, (next, previous, onCleanup) => {
  const sheet = panel.value
  if (!props.visible || !next || !previous || !sheet?.animate || reducedMotion.value) return
  const top = sheet.offsetTop
  let motion
  let cancelled = false
  onCleanup(() => {
    cancelled = true
    motion?.cancel()
  })
  nextTick(() => {
    if (cancelled || !props.visible || !sheet.isConnected) return
    const distance = top - sheet.offsetTop
    if (!distance) return
    motion = sheet.animate([{ translate: '0 ' + distance + 'px' }, { translate: '0 0' }],
      { duration: 240, easing: 'cubic-bezier(.2,.75,.25,1)' })
  })
})
// 首次进入才读取跨站设置；在本群抽屉内返回再进入，仍能撤销刚发出的邀请。
const federationVisited = ref(false)
const backButton = ref(null)
const detail = ref(null)
const titles = { members: '群成员', pins: '群置顶', activities: '群历史动态', bot: '群机器人配置', federation: '跨站群聊管理' }
let viewTrigger

// Only open a subview after the selected conversation and permissions agree.
function openProfileAction(id, action) {
  if (!inApp || !props.visible || String(id) !== String(groupId.value)) return
  if (action === 'pins') openView('pins')
  else if (action === 'members') openView('members')
  else if (action === 'bot' && localBotGroupId.value) {
    if (botState.value) openView('bot')
    else if (botPending.value) openBotAfterLoad = true
  }
  else if (action === 'nickname' && !isArchived.value && !editingIdentity.value) toggleIdentity()
  else if (action === 'leave' && canLeave.value) requestExit('leave')
}
defineExpose({ openProfileAction })

function openView(name, event) {
  viewTrigger = event?.currentTarget
  if (name === 'federation') federationVisited.value = true
  view.value = name
  nextTick(() => {
    detail.value?.scrollTo(0, 0)
    backButton.value?.focus({ preventScroll: true })
  })
}

function back() {
  view.value = ''
  nextTick(() => (viewTrigger?.isConnected ? viewTrigger : closeButton.value)?.focus({ preventScroll: true }))
}

function openInvite(event) {
  if (!canInviteLocal.value) return
  inviteButton.value = event.currentTarget
  inviteVisible.value = true
}

const groupId = computed(() => props.conversation?.groupId)
const members = computed(() => im.groupMembers[groupId.value] || [])
const announcementPreview = computed(() =>
  im.groupAnnouncements[groupId.value]?.content ?? props.conversation?.announcementPreview ?? '')

function openAnnouncement(edit) {
  if (groupId.value != null) emit('open-announcement', { groupId: groupId.value, edit })
}
const isOwner = computed(() => Number(props.conversation?.myRole) === 1)
const federation = computed(() => props.conversation?.federation)
const canMessageFederatedMembers = computed(() => federation.value?.available && !federation.value.archived)
const isFederated = computed(() => usesFederatedGroupRules(federation.value))
const isArchived = computed(() => isArchivedFederationMirror(federation.value))
const canEditGroupInfo = computed(() => !isArchived.value && [1, 2].includes(Number(props.conversation?.myRole)))
const canEditSharedInfo = computed(() => canEditGroupInfo.value && federation.value?.role !== 'mirror')
const canInviteLocal = computed(() => federation.value?.role !== 'mirror')
const canLeave = computed(() => !(isFederated.value && federation.value?.role === 'owner' && isOwner.value))
const canDissolve = computed(() => isOwner.value && federation.value?.role !== 'mirror')
/** 本人是否被禁言（信息区提示，输入区禁用在 ChatWindow） */
const iAmMuted = computed(() => Boolean(props.conversation?.muted))
const myRoleText = computed(() =>
  ({ 1: '群主', 2: '管理员', 3: '成员' })[Number(props.conversation?.myRole)] || '成员')

const activeMembers = computed(() => members.value.filter((item) => item.status === '0'))
const leftMembers = computed(() => members.value.filter((item) => item.status !== '0' && !isBotMember(item)))
const canOpenMember = (member) => isBotMember(member) || (!member.federationId || canMessageFederatedMembers.value)

const memberCount = computed(() => props.conversation?.memberCount || activeMembers.value.length)
const rosterProps = computed(() => ({
  activeMembers: activeMembers.value,
  leftMembers: view.value === 'members' ? leftMembers.value : [],
  canInviteLocal: canInviteLocal.value,
  memberActions,
  canOpenMember,
  federatedDirectError: props.federatedDirectError,
  federatedDirectPending: props.federatedDirectPending
}))
const showFederation = computed(() => !!(federation.value?.role || federation.value?.canManage))
const federationSummary = computed(() => {
  const state = federation.value
  if (state?.archived) return state.role === 'mirror' ? '已归档' : '已关闭'
  if (!state?.role) return '未开启'
  return state.role === 'owner' ? '已开启 · 归属本站' : '已开启 · ' + (state.ownerDomain || '归属远端')
})

const botState = ref(null)
const botPending = ref(false)
let openBotAfterLoad = false

// 镜像群只展示归属站同步的机器人成员，不读取或创建本站配置。
const localBotGroupId = computed(() => props.visible && federation.value?.role !== 'mirror'
  && federation.value?.kind !== 'direct' ? groupId.value : null)
const canEditBot = computed(() => Boolean(localBotGroupId.value && canEditGroupInfo.value && botState.value?.canEdit))

watch(localBotGroupId, async (id, _, onCleanup) => {
  botState.value = null
  openBotAfterLoad = false
  botPending.value = Boolean(id)
  if (!id) return
  let stale = false
  onCleanup(() => { stale = true })
  const config = await fetchImGroupBot(id).catch(() => null)
  if (stale) return
  botPending.value = false
  if (config?.botName) botState.value = config
  if (openBotAfterLoad && botState.value && !view.value && !inviteVisible.value) openView('bot')
  openBotAfterLoad = false
}, { immediate: true })

watch(localBotGroupId, allowed => {
  if (!allowed && view.value === 'bot') back()
})

const appearanceIds = computed(() => [
  ...(view.value === 'members' ? members.value : activeMembers.value.slice(0, 9))
    .filter((member) => !member.federationId).map(({ userId }) => userId),
  ...(inviteVisible.value ? inviteUsers.value.map(({ userId }) => userId) : [])
])
watch(() => props.visible ? appearanceIds.value.join(',') : '', (ids) => {
  if (ids) imAppearance.loadPeers(appearanceIds.value)
}, { immediate: true })

const selectedMember = computed(() => activeMembers.value.find((item) =>
  String(item.userId) === String(memberProfileUserId.value)) || null)
const memberProfileActions = computed(() => selectedMember.value ? memberActions(selectedMember.value) : [])
/** 默认头像九宫格数据源：在群成员头像（名录已按角色+入群时间排序，群主在前） */
const rosterAvatars = computed(() => {
  const avatars = []
  for (const member of activeMembers.value) {
    if (member.avatar) avatars.push(member.avatar)
    if (avatars.length === 9) break
  }
  return avatars
})

const myMember = computed(() => activeMembers.value.find((item) =>
  String(item.userId) === String(props.currentUserId)) || null)
const myGroupNickname = computed(() => myMember.value?.groupNickname || '')
const identityNicknameDraft = ref('')
const identitySaving = ref(false)
const editingIdentity = ref(false)
const identityInput = ref(null)
function toggleIdentity() {
  identityNicknameDraft.value = myGroupNickname.value
  editingIdentity.value = !editingIdentity.value
  if (editingIdentity.value) nextTick(() => identityInput.value?.focus())
}

watch(myGroupNickname, (value) => { identityNicknameDraft.value = value }, { immediate: true })

async function saveIdentity() {
  const groupId = props.conversation?.groupId
  const nickname = identityNicknameDraft.value.trim()
  if (!groupId || identitySaving.value || isArchived.value || nickname === myGroupNickname.value) return
  if (nickname.length > 30) {
    feedback.warning('群昵称不能超过30个字符')
    return
  }
  identitySaving.value = true
  try {
    await im.updateMyGroupIdentity(groupId, { groupNickname: nickname })
    editingIdentity.value = false
    feedback.success(nickname ? '群昵称已更新' : '已恢复默认群昵称')
  } catch (error) {
    feedback.error(error?.message || '群昵称保存失败，请稍后重试')
  } finally {
    identitySaving.value = false
  }
}

const inviteName = user => im.groupDisplayName(groupId.value, user.userId, user.remark || user.nickName || user.userName)
const inGroup = (user) => activeMembers.value.some((item) => String(item.userId) === String(user.userId))
const inviteChecked = (user) => inviteSelected.value.some((item) => item.userId === user.userId)

/** 成员操作矩阵：与聊天窗资料卡共用（groupMemberActions.js，权限口径唯一来源）。 */
function memberActions(member) {
  return buildGroupMemberActions({
    myRole: Number(props.conversation?.myRole),
    member,
    currentUserId: props.currentUserId,
    federation: federation.value
  })
}

async function activateMember(member, event) {
  if (isBotMember(member)) return botProfile.value.show(member)
  if (!canOpenMember(member)) return
  if (member.federationId) {
    if (canMessageFederatedMembers.value) emit('message-federated', member.federationId)
    return
  }
  await openMemberProfile(member, event)
}

async function openMemberProfile(member, event) {
  if (isBotMember(member)) return botProfile.value.show(member)
  if (!member.userId) return
  const requestId = ++memberProfileRequestId
  memberProfileUserId.value = member.userId
  memberProfileX.value = event?.clientX || window.innerWidth / 2
  memberProfileY.value = event?.clientY || 120
  memberProfileData.value = member.federationId
    ? { ...member, remark: remarkStore.displayNameOf(member.userId, member.remark || member.nickName) }
    : null
  memberProfileLoading.value = !member.federationId
  memberProfileTrigger = event?.currentTarget
  memberProfileVisible.value = true
  if (member.federationId) return
  try {
    const profile = await im.loadUserProfile(member.userId)
    if (requestId === memberProfileRequestId) memberProfileData.value = profile
  } catch (error) {
    if (requestId !== memberProfileRequestId) return
    closeMemberProfile()
    feedback.error(error)
  } finally {
    if (requestId === memberProfileRequestId) memberProfileLoading.value = false
  }
}

function closeMemberProfile(restoreFocus = false) {
  const trigger = memberProfileTrigger
  memberProfileTrigger = undefined
  memberProfileRequestId += 1
  memberProfileVisible.value = false
  memberProfileLoading.value = false
  memberProfileData.value = null
  memberProfileUserId.value = null
  memberActionKey.value = ''
  if (restoreFocus) nextTick(() => {
    if (!props.visible || memberProfileVisible.value) return
    const target = trigger?.isConnected ? trigger : closeButton.value
    target?.focus({ preventScroll: true })
  })
}

function onMemberProfileSaved(profile, message) {
  if (memberProfileVisible.value && String(memberProfileUserId.value) === String(profile?.userId)) {
    memberProfileData.value = profile
  }
  im.applyUserProfile(profile)
  feedback.success(message || '资料已保存')
}

function startMemberConversation(userId) {
  const remoteAddress = selectedMember.value?.federationId
  closeMemberProfile()
  if (remoteAddress) {
    if (canMessageFederatedMembers.value) emit('message-federated', remoteAddress)
    return
  }
  emit('message', userId)
}

async function refresh() {
  if (!groupId.value) return
  loading.value = true
  try {
    await im.loadGroupMembers(groupId.value, true)
  } catch (error) {
    feedback.error(error)
  } finally {
    loading.value = false
  }
}

watch(() => [props.visible, groupId.value], ([visible]) => {
  closeMemberProfile()
  settle(false)
  federationVisited.value = false
  if (!visible) return
  editingName.value = false
  identityNicknameDraft.value = myGroupNickname.value
  inviteVisible.value = false
  view.value = ''
  editingIdentity.value = false
  avatarValue.value = props.conversation?.groupAvatar || ''
  refresh()
})

watch(canInviteLocal, allowed => { if (!allowed) inviteVisible.value = false })

watch(canEditGroupInfo, (allowed) => {
  if (!allowed) editingName.value = false
})

function close() {
  if (acting.value) return
  closeMemberProfile()
  emit('close')
}

function onMask(event) {
  if (event.button !== 0 || event.composedPath()[0] !== event.currentTarget) return
  event.preventDefault()
  if (memberProfileVisible.value) closeMemberProfile(true)
  else if (inviteVisible.value) inviteVisible.value = false
  else if (view.value) back()
  else close()
}

function onDrawerKeydown(event) {
  if (!props.visible || event.defaultPrevented || event.isComposing || event.keyCode === 229 ||
    document.querySelector('dialog:modal')) return
  if (event.key === 'Escape') {
    if (memberProfileVisible.value) return
    event.preventDefault()
    event.stopPropagation()
    if (inviteVisible.value) inviteVisible.value = false
    else if (view.value) back()
    else close()
  } else if (event.key === 'Tab') {
    const profile = memberProfileVisible.value && document.querySelector('.profile-card.is-elevated')
    const container = profile || panel.value
    const targets = [...(container?.querySelectorAll(TAB_TARGETS) ?? [])].filter((element) =>
      !element.disabled && element.tabIndex >= 0 && element.getClientRects().length && !element.closest('[inert]'))
    const current = targets.indexOf(document.activeElement)
    const edge = event.shiftKey ? 0 : targets.length - 1
    if (current >= 0 && current !== edge) return
    event.preventDefault()
    const next = (event.shiftKey ? targets.at(-1) : targets[0]) ?? memberProfileTrigger ?? panel.value
    next?.focus({ preventScroll: true })
  }
}

function syncViewport() {
  const visual = window.visualViewport
  const height = visual?.height ?? window.innerHeight
  const bottom = Math.max(0, window.innerHeight - height - (visual?.offsetTop ?? 0))
  viewport.value = { height, bottom }
}

function resetDrag() {
  if (dragFrame !== undefined) window.cancelAnimationFrame(dragFrame)
  dragFrame = undefined
  gesture = undefined
  dragOffset.value = 0
  dragging.value = false
}

function onHandleClick(event) {
  if (event.detail && suppressPointerClick) {
    suppressPointerClick = false
    return
  }
  detent.value = detent.value === 'half' ? 'full' : 'half'
}

function onHandleKeydown(event) {
  if (event.key === 'ArrowUp' || event.key === 'Home') detent.value = 'full'
  else if (event.key === 'ArrowDown' || event.key === 'End') detent.value = 'half'
  else return
  event.preventDefault()
}

function startDrag(event) {
  if (event.button !== 0 || gesture || acting.value || memberProfileVisible.value) return
  suppressPointerClick = false
  gesture = {
    id: event.pointerId,
    start: event.clientY,
    height: panel.value.getBoundingClientRect().height,
    samples: [{ y: event.clientY, time: event.timeStamp }]
  }
  event.currentTarget.setPointerCapture?.(event.pointerId)
}

function recordSample(event) {
  const time = event.timeStamp
  gesture.samples = gesture.samples.filter((sample) => time - sample.time <= VELOCITY_WINDOW)
  gesture.samples.push({ y: event.clientY, time })
}

function moveDrag(event) {
  if (gesture?.id !== event.pointerId) return
  recordSample(event)
  const delta = event.clientY - gesture.start
  if (!dragging.value && Math.abs(delta) < DRAG_SLOP) return
  dragging.value = true
  const available = viewport.value?.height ?? window.innerHeight
  const upLimit = detent.value === 'half' ? Math.max(0, available - 24 - gesture.height) : 0
  gesture.offset = Math.max(-upLimit, Math.min(gesture.height, delta))
  if (dragFrame !== undefined) return
  dragFrame = window.requestAnimationFrame(() => {
    dragFrame = undefined
    dragOffset.value = gesture?.offset ?? 0
  })
}

function finishDrag(event) {
  if (gesture?.id !== event.pointerId) return
  if (!dragging.value) {
    resetDrag()
    return
  }
  recordSample(event)
  const first = gesture.samples[0]
  const last = gesture.samples.at(-1)
  const velocity = (last.y - first.y) / Math.max(1, last.time - first.time)
  const distance = event.clientY - gesture.start
  const height = gesture.height
  suppressPointerClick = true
  resetDrag()
  if (acting.value) return

  const downFast = velocity > CLOSE_VELOCITY && distance >= 24
  const closeDistance = Math.min(120, Math.max(70, height * .28))
  if (detent.value === 'half') {
    if (downFast || distance >= closeDistance) close()
    else if (distance <= -DETENT_DISTANCE || (velocity < -CLOSE_VELOCITY && distance <= -24)) detent.value = 'full'
  } else if ((downFast && distance >= 80) || distance >= height * .55) close()
  else if (downFast || distance >= DETENT_DISTANCE) detent.value = 'half'
}

function cancelDrag(event) {
  if (gesture?.id !== event.pointerId) return
  suppressPointerClick ||= dragging.value
  resetDrag()
}

watch(mobile, () => {
  if (props.visible) syncViewport()
  resetDrag()
})

onMounted(() => {
  document.addEventListener('keydown', onDrawerKeydown)
  const visual = window.visualViewport
  watch(() => props.visible, (open, _, onCleanup) => {
    if (open) {
      previousFocus = document.activeElement
      detent.value = 'half'
      suppressPointerClick = false
      syncViewport()
      window.addEventListener('resize', syncViewport, { passive: true })
      visual?.addEventListener('resize', syncViewport, { passive: true })
      visual?.addEventListener('scroll', syncViewport, { passive: true })
      onCleanup(() => {
        window.removeEventListener('resize', syncViewport)
        visual?.removeEventListener('resize', syncViewport)
        visual?.removeEventListener('scroll', syncViewport)
      })
      nextTick(() => { if (props.visible) closeButton.value?.focus({ preventScroll: true }) })
      return
    }
    resetDrag()
    const origin = previousFocus
    previousFocus = undefined
    if (!origin) return
    nextTick(() => {
      if (props.visible || document.querySelector('dialog:modal')) return
      const fallback = document.querySelector('.chat-window__group-manage')
      const target = origin.isConnected && origin !== document.body ? origin : fallback
      target?.focus({ preventScroll: true })
    })
  }, { immediate: true })
})

/** 操作成功后本地同步：成员名录重拉 + 会话列表刷新（群名/成员数/头像） */
async function afterAction() {
  await refresh()
  await im.loadConversations().catch(() => {})
}

// ---- 群信息编辑 ----
function pickAvatar() {
  if (!canEditGroupInfo.value || acting.value) return
  avatarInputEl.value?.click()
}

const avatarPreview = ref('')
let avatarCandidate
function clearAvatarPreview() {
  if (avatarPreview.value) URL.revokeObjectURL(avatarPreview.value)
  avatarPreview.value = ''
  avatarCandidate = null
}
watch([groupId, canEditGroupInfo, () => props.visible], clearAvatarPreview)
onBeforeUnmount(clearAvatarPreview)

function onAvatarPicked(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!canEditGroupInfo.value || acting.value || !file) return
  if (!/^image\/(png|jpe?g|gif|webp)$/i.test(file.type)) {
    feedback.warning('仅支持 png / jpg / gif / webp 图片')
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    feedback.warning('图片不能超过 10MB')
    return
  }
  clearAvatarPreview()
  avatarCandidate = file
  avatarPreview.value = URL.createObjectURL(file)
}

async function saveAvatar() {
  const file = avatarCandidate
  clearAvatarPreview()
  if (!props.visible || !canEditGroupInfo.value || acting.value || !file) return
  const targetGroupId = groupId.value
  acting.value = true
  try {
    const uploaded = await uploadImFile(file)
    // 入库统一 /statics/... 形态（与 sys_user.avatar 同形，AppAvatar 原生可显）
    const url = normalizeGroupAvatarUrl(uploaded?.url)
    if (!url) throw new Error('上传返回的文件地址不合法')
    if (!canEditGroupInfo.value || groupId.value !== targetGroupId) return
    await updateImGroup(targetGroupId, { avatar: url })
    if (groupId.value !== targetGroupId) return
    avatarValue.value = url
    await afterAction()
    feedback.success('群头像已更新')
  } catch (error) {
    feedback.error(error)
  } finally {
    acting.value = false
  }
}

function startEditName() {
  if (!canEditGroupInfo.value || acting.value) return
  nameDraft.value = props.conversation?.groupName || ''
  editingName.value = true
  nextTick(() => nameInputEl.value?.focus())
}

async function saveName() {
  if (!canEditGroupInfo.value || acting.value) return
  const name = nameDraft.value.trim()
  if (!name || name === props.conversation?.groupName) {
    editingName.value = false
    return
  }
  acting.value = true
  try {
    await updateImGroup(groupId.value, { name })
    editingName.value = false
    await afterAction()
    feedback.success('群名已修改')
  } catch (error) {
    feedback.error(error)
  } finally {
    acting.value = false
  }
}

// ---- 成员操作 ----
async function runMemberAction(key) {
  const member = selectedMember.value
  const action = member ? memberActions(member).find((item) => item.key === key) : null
  if (acting.value || !member || !action) return
  acting.value = true
  memberActionKey.value = key
  try {
    const originalGroup = groupId.value
    const options = await memberConfirm.value.ask(action, member, props.conversation)
    if (!options || !memberProfileVisible.value || props.conversation?.groupId !== originalGroup
        || selectedMember.value?.userId !== member.userId) return
    await executeGroupMemberAction(originalGroup, member, key, options)
    await afterAction()
    if (key === 'remove') closeMemberProfile()
    feedback.success(action.successLabel || `${action.label}成功`)
  } catch (error) {
    feedback.error(error)
  } finally {
    acting.value = false
    memberActionKey.value = ''
  }
}

// ---- 邀请 ----
async function searchInvite(page = 1) {
  inviteLoading.value = true
  try {
    const result = await fetchImUsers({
      keyword: inviteKeyword.value.trim() || undefined, pageNum: page, pageSize: 30
    })
    invitePage.value = Number(result?.pageNum || page)
    inviteHasMore.value = Boolean(result?.hasMore)
    inviteUsers.value = page === 1
      ? (result?.records || [])
      : [...inviteUsers.value, ...(result?.records || [])]
  } catch (error) {
    feedback.error(error)
  } finally {
    inviteLoading.value = false
  }
}

function inviteToggle(user) {
  const index = inviteSelected.value.findIndex((item) => item.userId === user.userId)
  if (index >= 0) inviteSelected.value.splice(index, 1)
  else if (inviteSelected.value.length >= 50) feedback.warning('单次最多邀请 50 人')
  else inviteSelected.value.push(user)
}

async function submitInvite() {
  if (!canInviteLocal.value || !inviteSelected.value.length || inviting.value) return
  inviting.value = true
  try {
    await inviteImGroupMembers(groupId.value, inviteSelected.value.map((user) => user.userId))
    inviteVisible.value = false
    inviteSelected.value = []
    await afterAction()
    feedback.success('已邀请入群')
  } catch (error) {
    feedback.error(error)
  } finally {
    inviting.value = false
  }
}

watch(inviteVisible, (value) => {
  nextTick(() => {
    if (!props.visible || value !== inviteVisible.value) return
    const target = value ? inviteBackButton.value : inviteButton.value
    target?.focus({ preventScroll: true })
  })
  if (!value) return
  inviteKeyword.value = ''
  inviteSelected.value = []
  inviteUsers.value = []
  searchInvite(1)
})

watch(inviteKeyword, () => {
  window.clearTimeout(inviteTimer)
  inviteTimer = window.setTimeout(() => searchInvite(1), 260)
})

async function requestExit(kind) {
  const dissolve = kind === 'dissolve'
  const allowed = dissolve ? canDissolve : canLeave
  if (acting.value || !allowed.value) return
  const id = groupId.value
  const name = props.conversation?.groupName || '此群'
  const ownerNote = isOwner.value ? '群主将自动转让给其他成员。若没有可接任的成员，群聊将解散。' : ''
  const ok = await confirm({
    title: dissolve ? '解散该群？' : '退出群聊？',
    message: dissolve ? '解散「' + name + '」后，所有成员都将退出群聊，此操作无法撤销。'
      : '退出「' + name + '」后，你将不再接收本群的新消息。' + ownerNote,
    danger: true,
    confirmText: dissolve ? '确认解散' : '确认退出'
  })
  if (!ok || !props.visible || id !== groupId.value || !allowed.value || acting.value) return
  acting.value = true
  try {
    if (kind === 'leave') await leaveImGroup(id)
    else await dissolveImGroup(id)
    feedback.success(kind === 'leave' ? '已退出群聊' : '群聊已解散')
    emit('left', id)
    emit('close')
  } catch (error) {
    feedback.error(error)
  } finally {
    acting.value = false
  }
}
</script>

<style scoped>
.avatar-preview { width:min(56vw,208px);aspect-ratio:1;object-fit:cover;border-radius:50%;margin:16px auto;display:block }
:global(html:has(.group-drawer__mask)) { overflow: hidden; }

.group-drawer__mask {
  position: fixed;
  --group-enter: var(--motion-duration-280ms);
  z-index: var(--im-floating-overlay-layer, 9000);
  inset: 0;
  overflow: hidden;
  background: color-mix(in srgb, var(--screen-bg-mask, rgba(26, 26, 26, .48)) 72%, transparent);
}

.group-drawer-enter-active { transition: opacity var(--group-enter) ease-out; }
.group-drawer-leave-active { transition: opacity var(--motion-float-out) ease-in; pointer-events: none; }
.group-drawer-enter-from,
.group-drawer-leave-to { opacity: 0; }

.group-drawer {
  --drawer-leave-x: 100%;
  --drawer-leave-y: 0%;
  position: absolute;
  inset: 0 0 0 auto;
  display: flex;
  flex-direction: column;
  width: min(440px, 100%);
  background: var(--screen-bg-card, #fcfaf5);
  border-left: 1px solid var(--screen-border-hairline);
  box-shadow: var(--screen-shadow-elevated, -16px 0 42px rgba(26, 26, 26, .2));
  outline: none;
}

.group-drawer-enter-active .group-drawer { transition: transform var(--group-enter) var(--motion-ease); }
.group-drawer-leave-active .group-drawer { transition: transform var(--motion-float-out) var(--motion-ease-out); }
.group-drawer-enter-from .group-drawer,
.group-drawer-leave-to .group-drawer { transform: translate(var(--drawer-leave-x), var(--drawer-leave-y)); }

.group-drawer__handle {
  display: grid;
  width: 84px;
  min-height: 30px;
  flex: none;
  align-self: center;
  place-items: center;
  border-radius: 8px;
  cursor: grab;
  touch-action: none;
  user-select: none;
}

.group-drawer__handle span {
  width: 34px;
  height: 4px;
  border-radius: 3px;
  background: var(--screen-text-placeholder);
  pointer-events: none;
}

.group-drawer [type='button']:focus-visible,
.group-drawer :is(input, textarea, select):focus-visible {
  outline: 2px solid var(--screen-border-focus);
  outline-offset: 2px;
}

.group-drawer[data-dragging] { transition: none; }
.group-drawer[data-dragging] .group-drawer__handle { cursor: grabbing; }

.group-drawer__header { display:flex;min-height:52px;padding:0 16px;flex:none;align-items:center;justify-content:space-between;border-bottom:1px solid var(--screen-border-hairline); }
.group-drawer__header strong { font-size:14px;font-weight:700;color:var(--screen-text-primary); }
.group-drawer__tech-prefix,.group-drawer__tech-name,.group-drawer__tech-only { display:none; }
.group-drawer__header button { display:grid;width:44px;height:44px;place-items:center;color:var(--screen-text-muted);background:transparent;border:0;border-radius:6px;cursor:pointer; }
.group-drawer__header button:hover { color:var(--screen-text-primary);background:rgba(26,26,26,.06); }
.group-drawer__body { min-height:0;flex:1;padding:12px 14px 18px; background:var(--portal-bg);overflow-y:auto;overscroll-behavior:contain; }
.group-drawer__identity { position:relative; isolation:isolate; display:flex;align-items:center;gap:14px; min-height:112px; padding:14px 16px; border-radius:18px; }
.group-drawer__identity:not(:has(.group-drawer__name-edit)) { padding-right:26%; }
.group-drawer__avatar { position:relative;flex:0 0 auto;border-radius:14px;overflow:hidden; }
.group-drawer__avatar.is-editable { cursor:pointer; }
.group-drawer__avatar-mask { position:absolute;inset:0;display:grid;place-items:center;color:#fff;background:rgba(26,26,26,.38);opacity:0;transition:opacity .15s ease; }
.group-drawer__avatar.is-editable:hover .group-drawer__avatar-mask { opacity:1; }
.group-drawer__name-block { display:flex;min-width:0;flex:1;flex-direction:column;gap:4px; }
.group-drawer__name-line > strong { overflow:hidden;color:var(--portal-text);font-size:18px;text-overflow:ellipsis;white-space:nowrap; }
.group-drawer__name-block > small { display:flex; align-items:center; gap:5px; flex-wrap:wrap; color:var(--portal-text); font-size:12px; }
.group-drawer__name-line { display:flex; align-items:center; min-width:0; }
.group-drawer__icon-btn { display:grid;flex:none;width:36px;height:36px;margin-block:-4px;place-items:center;color:var(--screen-text-muted);background:transparent;border:0;border-radius:6px;cursor:pointer; }
.group-drawer__icon-btn:hover { color:var(--screen-text-primary);background:rgba(26,26,26,.06); }
.group-drawer__name-edit { display:flex;align-items:center;gap:6px; }
.group-drawer__name-edit input { min-width:0;flex:1;min-height:32px;padding:0 10px;color:var(--screen-text-primary);background:var(--screen-bg-wash,#ece6d8);border:1px solid var(--screen-border-hairline);border-radius:7px;outline:0;font-size:13px; }
.group-drawer__name-edit button { display:grid;width:28px;height:36px;flex:0 0 auto;place-items:center;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline);border-radius:7px;cursor:pointer; }
.group-drawer__name-edit button:hover { color:var(--screen-text-primary); }
.group-drawer__footer { display:flex;flex:none;padding:12px 16px;gap:9px;border-top:1px solid var(--screen-border-hairline); }
.group-drawer__leave, .group-drawer__dissolve {
  flex: 1;
  min-height: 44px;
  display:flex; align-items:center; justify-content:center; gap:7px;
  border-radius: 12px;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
  transition: background-color var(--motion-duration-150ms) var(--motion-ease-standard),
              border-color var(--motion-duration-150ms) var(--motion-ease-standard);
}
.group-drawer__leave { color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline); }
.group-drawer__dissolve {
  border: 1px solid;
  color: var(--screen-color-danger);
  background: var(--screen-bg-card);
  border-color: color-mix(in srgb, var(--screen-color-danger) 22%, var(--portal-surface));
}
/* 邀请面板：抽屉内全屏覆盖 */
.group-drawer__invite { position:absolute;inset:0;z-index:30;display:flex;flex-direction:column;overflow:hidden;background:var(--screen-bg-card,#fcfaf5);border-radius:inherit; }
.group-drawer__invite > header { display:flex;min-height:52px;padding:0 12px;align-items:center;gap:10px;border-bottom:1px solid var(--screen-border-hairline); }
.group-drawer__invite > header strong { flex:1;font-size:14px;font-weight:700;color:var(--screen-text-primary); }
.group-drawer__invite > header > button:first-child { display:flex;align-items:center;gap:2px;min-height:44px;color:var(--screen-text-secondary);background:transparent;border:0;border-radius:6px;cursor:pointer; }
.group-drawer__invite-submit { min-height:30px;padding:0 12px;color:var(--screen-text-on-primary);background:var(--screen-color-primary);border:0;border-radius:7px;font-size:13px;font-weight:700;cursor:pointer; }
.group-drawer__invite-submit:disabled { cursor:not-allowed;opacity:.5; }
.group-drawer__invite-search { display:flex;min-height:36px;margin:10px 12px 4px;padding:0 10px;align-items:center;gap:7px;color:var(--screen-text-secondary);background:var(--screen-bg-wash,#ece6d8);border:1px solid var(--screen-border-hairline);border-radius:8px; }
html:not([data-app-input='touch']) .group-drawer__invite-search:focus-within { border-color:var(--screen-border-focus); }
.group-drawer__invite-search input { min-width:0;flex:1;color:var(--screen-text-primary);background:transparent;border:0;outline:0;font-size:12px; }
.group-drawer__invite-list { min-height:0;flex:1;padding:4px 6px 10px;overflow-y:auto;overscroll-behavior:contain; }
.group-drawer__invite-user { display:flex;width:100%;min-height:50px;padding:7px 8px;align-items:center;gap:10px;background:transparent;border:0;border-radius:8px;cursor:pointer;text-align:left; }
.group-drawer__invite-user.is-disabled { cursor:default;opacity:.5; }
/* 注意：只能用类名选中文字容器——裸 span 选择器会同时命中 AppAvatar 根元素，把头像拉伸成整行宽 */
.group-drawer__invite-copy { display:flex;min-width:0;flex:1;flex-direction:column; }
.group-drawer__invite-user strong { overflow:hidden;color:var(--screen-text-primary);font-size:12px;text-overflow:ellipsis;white-space:nowrap; }
.group-drawer__invite-user small { color:var(--screen-text-secondary);font-size:12px; }
.group-drawer__invite-check { display:grid;width:19px;height:19px;flex:0 0 auto;place-items:center;color:#fff;border:1.5px solid var(--screen-text-placeholder);border-radius:50%; }
.group-drawer__invite-user.is-checked .group-drawer__invite-check,
.group-drawer__invite-user.is-disabled .group-drawer__invite-check { background:var(--screen-color-cinnabar,#b3342a);border-color:var(--screen-color-cinnabar,#b3342a); }
.group-drawer__invite-user.is-disabled .group-drawer__invite-check { opacity:.55; }
.group-drawer__hint { padding:20px 12px;color:var(--screen-text-secondary);font-size:12px;text-align:center; }
.group-drawer__more { width:100%;min-height:34px;color:var(--screen-color-primary);background:transparent;border:0;font-size:12px;cursor:pointer; }

@media (max-width: 767px) {
  .group-drawer {
    --drawer-leave-x: 0%;
    --drawer-leave-y: 100%;
    --drawer-full: max(0px, calc(var(--drawer-viewport, 100dvh) - max(24px, var(--vx-safe-top, env(safe-area-inset-top, 0px)))));
    --drawer-half: min(var(--drawer-full), max(300px, calc(var(--drawer-viewport, 100dvh) * .81)));
    inset: auto 0 var(--drawer-keyboard, 0px);
    width: min(100%, 520px);
    height: var(--drawer-half);
    margin: 0 auto;
    border: 1px solid var(--screen-border-hairline);
    border-bottom: 0;
    border-radius: 28px 28px 0 0;
    transform: translateY(var(--drawer-drag, 0px));
    transition: transform 240ms var(--motion-ease);
  }

  .group-drawer__body { padding-inline:10px; }
  .group-drawer__identity { min-height:100px; }
  .group-drawer[data-detent='full'] { height: var(--drawer-full); }

  /* An upward drag keeps the sheet connected to the bottom edge until it settles. */
  .group-drawer:is([data-detent='half'], [data-dragging])::after {
    position: absolute;
    inset: 100% 0 auto;
    height: max(0px, calc(var(--drawer-full) - var(--drawer-half)));
    background: inherit;
    pointer-events: none;
    content: '';
  }

  .group-drawer__footer { padding-bottom: calc(12px + env(safe-area-inset-bottom, 0px)); }
  .group-drawer__invite-list { padding-bottom: calc(10px + env(safe-area-inset-bottom, 0px)); }
}

.group-drawer__section { margin-top:10px; padding:6px 14px 9px; background:var(--portal-surface); border:1px solid var(--portal-hairline); border-radius:16px; }
.group-drawer__name-block small span { display:inline-block; margin-left:8px; padding:2px 6px; border-radius:6px; color:var(--screen-text-primary); background:var(--screen-bg-active); }
.group-drawer__section h3,.group-row { display:flex; align-items:center; gap:8px; width:100%; justify-content:space-between; min-height:44px; color:var(--screen-text-primary); font-size:14px; }
.group-drawer__section h3 { min-height:34px; margin:0; font-size:15px; font-weight:700; }
.group-drawer__section h3 button,.group-drawer__section h3 small { display:flex; align-items:center; gap:4px; font-size:13px; font-weight:400; color:var(--screen-text-secondary); }
.group-drawer__section h3 button { min-height:36px; }
.group-row { min-width:0; white-space:nowrap; gap:10px; }
.group-row small { flex:1; min-width:0; overflow:hidden; text-align:right; text-overflow:ellipsis; color:var(--screen-text-secondary); font-size:13px; }
.group-drawer__announcement { display:flex; align-items:center; gap:8px; }
.group-drawer__announcement button + button { width:40px; min-height:40px; display:grid; place-items:center; color:var(--screen-text-secondary); border-left:1px solid var(--screen-border-hairline); }
.group-row + .group-row,.group-drawer__announcement + button { border-top:1px solid var(--screen-border-hairline); }
.group-drawer__section .group-row:hover { color:var(--portal-ember); }
.group-identity { display:flex; align-items:center; gap:8px; padding-bottom:10px; }
.group-identity input { flex:1; min-width:0; background:var(--screen-bg-soft); color:inherit; min-height:44px; padding:0 10px; border:1px solid var(--screen-border-hairline); border-radius:12px; }
.group-identity button { min-height:44px; padding:0 14px; color:var(--screen-text-on-primary); background:var(--screen-color-primary); border-radius:99px; }
.group-identity button:disabled { opacity:.6; cursor:default; }
.group-drawer__detail { flex:1; min-height:0; padding:12px 16px calc(16px + env(safe-area-inset-bottom, 0px)); overflow-y:auto; overscroll-behavior:contain; }
.group-drawer__invite-list { --sliding-highlight-background:var(--screen-bg-hover); --sliding-highlight-radius:9px; }

.group-drawer__hint.empty-pins { display:grid; place-items:center; gap:12px; margin-top:36px; font-size:14px; }
.empty-pins svg { color:var(--portal-ember); }
.group-drawer__header strong { display:flex; align-items:center; gap:9px; font-size:17px; }
.group-drawer__header strong svg { color:var(--portal-ember); }
.group-drawer__header button, .group-drawer__invite .sub-close {
  display:grid; place-items:center; width:44px; height:44px; color:var(--portal-muted); border-radius:50%;
  background:var(--portal-soft); background-clip:content-box; padding:6px;
}
.group-drawer__header button:hover, .group-drawer__invite .sub-close:hover { color:var(--portal-ember); }
.group-drawer__invite > header strong { text-align:center; font-size:16px; }
.group-drawer__invite > header > button:first-child { color:var(--portal-ember); font-size:14px; }
.group-drawer__detail { background:var(--portal-bg); padding-inline:14px; }
.group-drawer__avatar { box-shadow:0 0 0 3px var(--portal-surface),0 5px 14px #1c164421; border-radius:50%; }
.group-drawer__icon-btn { color:var(--portal-text); }
.group-drawer__section h3 button { color:var(--portal-ember); }
.group-drawer__section h3 small { font-size:12px; }
.group-drawer__announcement button + button { border:0; color:var(--portal-ember); }
.group-drawer__announcement { gap:0; }
.group-row > svg { color:var(--portal-muted); }
.group-drawer__leave:hover { background:var(--portal-soft); }
.group-drawer__dissolve:hover { background:color-mix(in srgb,var(--screen-color-danger) 8%,var(--portal-surface)); }
.group-bot-link {
  display:flex; align-items:center; gap:12px; width:100%; margin-top:10px; padding:9px 15px;
  text-align:left; border-radius:16px; border:1px solid color-mix(in srgb,var(--portal-accent) 20%,transparent);
  color:var(--portal-text); background:color-mix(in srgb,var(--portal-accent-soft) 55%,var(--portal-surface));
}
.group-bot-link > span:last-of-type { flex:1; min-width:0; display:grid; gap:3px; font-size:14px; }
.group-bot-link small { display:block; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; color:var(--portal-muted); font-size:12px; }
.group-bot-link small.enabled::before { display:inline-block; content:''; width:7px; height:7px; margin-right:6px; border-radius:50%; background:light-dark(#079772,#40dbaf); }
.group-bot-link > svg:nth-last-child(2) { color:var(--portal-accent); opacity:.5; }
.group-bot-link > svg:last-child { color:var(--portal-ember); }
.group-bot-link.is-member > span:last-of-type { min-height:58px; align-content:center; line-height:1.35; }
.group-bot-link.is-pending { min-height:66px; }
.group-bot-link.is-pending .drawer-icon { width:46px; background:none; }
button.group-bot-link:hover { border-color:var(--portal-accent); }
.group-drawer :is(.group-drawer__body,.group-drawer__detail,.group-drawer__invite-list) {
  scrollbar-width:thin; scrollbar-color:color-mix(in srgb,var(--portal-muted) 32%,transparent) transparent;
}
@media (min-width:768px) {
  .group-drawer { overflow:hidden; border-radius:22px 0 0 22px; }
}
@media (min-width:768px) and (max-height:840px) {
  .group-drawer__section { padding-block:3px; margin-top:8px; }
  .group-drawer__body { padding-block:8px; }
  .group-bot-link { margin-top:8px; padding-block:6px; }
  .group-bot-link.is-pending { min-height:60px; }
}
@media (max-width:380px) {
  .group-drawer__identity { gap:10px; padding-left:10px; }
  .group-drawer__name-line > strong { font-size:16px; }
  .group-drawer__identity:not(:has(.group-drawer__name-edit)) { padding-right:21%; }
  .group-drawer__detail { padding-inline:10px; }
  .group-bot-link { gap:8px; padding-inline:10px; }
  .group-bot-link > svg:nth-last-child(2) { display:none; }
}
@media (prefers-reduced-motion:no-preference) {
  .group-bot-link { transition:border-color .18s; }
  .group-bot-link > svg, .group-row > svg { transition:transform .25s var(--motion-ease); }
  .group-bot-link:hover > svg:first-child { transform:translateY(-3px) rotate(8deg); }
  .group-bot-link:hover > svg:last-child, .group-row:hover > svg { transform:translateX(3px); }
  .group-level-enter-active,.group-level-leave-active { transition:transform 190ms var(--motion-ease); }
  .group-level-enter-from,.group-level-leave-to { transform:translateX(100%); }
  .group-level-leave-active { pointer-events:none; }
}
@media (prefers-reduced-motion: reduce) {
  .group-drawer-enter-active,
  .group-drawer-leave-active { transition: opacity 100ms ease; }

  .group-drawer,
  .group-drawer-enter-active .group-drawer,
  .group-drawer-leave-active .group-drawer { transform: none; transition: none; }
  .group-drawer-enter-from .group-drawer,
  .group-drawer-leave-to .group-drawer { transform: none; }

  .group-drawer[data-dragging]::after { display: none; }
}
</style>
