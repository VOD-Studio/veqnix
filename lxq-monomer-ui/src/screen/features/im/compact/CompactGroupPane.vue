<template>
  <div class="compact-chat-panel__flow">
    <div class="compact-chat-panel__identity">
      <GroupAvatar :name="groupName" :src="groupAvatar" :members="avatarUrls" :size="52" />
      <div class="compact-chat-panel__identity-copy">
        <strong>{{ groupName }}</strong>
        <span>{{ memberCount }} 人 · {{ groupRoleText(role) }}</span>
      </div>
    </div>
    <section v-if="!manage" class="compact-chat-panel__flow" aria-label="群公告">
      <div class="compact-chat-panel__announcement-heading">
        <h3 class="compact-chat-panel__section-label">群公告</h3>
        <button v-if="announcement && groupId" type="button" class="compact-chat-panel__button"
                @click="emit('announcement', { groupId, trigger: $event.currentTarget })">查看全文</button>
      </div>
      <p class="compact-chat-panel__announcement">{{ announcement || '该群还没有公告' }}</p>
    </section>
    <div v-if="!manage" class="compact-chat-panel__actions">
      <button type="button" class="compact-chat-panel__button is-primary" :disabled="!groupId" @click="emit('message', groupId)">
        发消息
      </button>
      <button type="button" class="compact-chat-panel__button" :disabled="!groupId"
              @click="openGroupView('manage')">群管理</button>
    </div>
    <div v-if="manage" class="compact-chat-panel__actions">
      <button v-if="canInviteLocal" type="button" class="compact-chat-panel__button is-primary" :disabled="loading || working || !groupId"
              @click="openGroupView('invite')">邀请成员</button>
      <button v-if="canEditGroupInfo" type="button" class="compact-chat-panel__button" :disabled="working" @click="startEdit">
        修改群名
      </button>
      <label v-if="canEditGroupInfo" class="compact-chat-panel__button compact-chat-panel__button--file">
        更换群头像
        <input type="file" accept="image/png,image/jpeg,image/gif,image/webp" :disabled="working"
               aria-label="更换群头像" @change="changeAvatar" />
      </label>
    </div>
    <form v-if="editingName && canEditGroupInfo" class="compact-chat-panel__flow" @submit.prevent="saveName">
      <label class="compact-chat-panel__field">
        <span>群名称</span>
        <input v-model="name" ref="nameInput" required maxlength="30" :disabled="working" />
      </label>
      <div class="compact-chat-panel__actions">
        <button type="submit" class="compact-chat-panel__button is-primary" :disabled="working || !name.trim()">保存群名</button>
        <button type="button" class="compact-chat-panel__button" :disabled="working" @click="editingName = false">取消修改</button>
      </div>
    </form>

    <p v-if="loadError" class="compact-chat-panel__notice is-error" role="alert">{{ loadError }}</p>

    <section class="compact-chat-panel__flow" aria-label="群成员">
      <h3 class="compact-chat-panel__section-label">群成员</h3>
      <p v-if="federatedDirectError" class="compact-chat-panel__notice is-error" role="alert">{{ federatedDirectError }}</p>
      <p v-if="loading" class="compact-chat-panel__hint" role="status">正在加载成员…</p>
      <button v-else-if="loadFailed" type="button" class="compact-chat-panel__button" @click="refresh">重新加载成员</button>
      <ul v-if="members.length" v-sliding-highlight="{ items: 'button.compact-chat-panel__person' }" class="compact-chat-panel__roster">
        <li v-for="member in members" :key="member.userId" class="compact-chat-panel__member-row">
          <component :is="canOpenMember(member) ? 'button' : 'span'" class="compact-chat-panel__person"
                     :type="canOpenMember(member) ? 'button' : undefined"
                     :aria-label="isBotMember(member) ? '查看 AI 资料' : member.federationId && canOpenMember(member) ? `跨站私聊 ${personName(member)}` : undefined"
                     :disabled="canOpenMember(member) ? (member.federationId ? !!federatedDirectPending : working) : undefined"
                     @click="activateMember(member)">
            <AvatarPendant :name="personName(member)" :src="member.avatar" :size="34"
                           :frame="imAppearance.appearanceFor(member.userId)?.avatarFrameId" />
            <span class="compact-chat-panel__person-name">
              {{ personName(member) }}
              <template v-if="!isBotMember(member) && member.siteBadges?.length">
                <em v-for="badge in member.siteBadges" :key="badge.label" class="compact-chat-panel__site-badge"
                    :class="badge.tone === 'accent' ? 'is-accent' : 'is-neutral'">{{ badge.label }}</em>
              </template>
            </span>
            <small :title="[member.federationId, member.muted && member.mutedUntil ? `禁言至 ${member.mutedUntil.slice(0, 16)}` : '', member.muted && member.muteReason ? `原因：${member.muteReason}` : ''].filter(Boolean).join(' · ')">
              <template v-if="isBotMember(member)">AI 机器人</template>
              <template v-else-if="member.federationId && canMessageFederatedMembers">
                {{ federatedDirectPending === member.federationId ? '打开中…' : '跨站私聊' }}
              </template>
              <template v-else>{{ member.federationId ? member.federationId.split('@')[1] : groupRoleText(member.role) }}</template>
              <template v-if="member.federationId && member.online"> · 在线</template>
              <template v-if="member.muted"> · 禁言{{ member.muteReason ? `（${member.muteReason}）` : '' }}</template>
            </small>
            <AppIcon v-if="canOpenMember(member)"
                     :name="member.federationId ? 'message' : 'arrow-right'" :size="14" />
          </component>
          <button v-if="manage && member.federationId && federatedMemberActions(member).length" type="button"
                  class="compact-chat-panel__icon" :aria-label="`管理 ${personName(member)}`" :disabled="working"
                  @click="emit('open', { kind: 'user', userId: member.userId, federatedMember: member, conversation })">
            <AppIcon name="shield" :size="15" />
          </button>
        </li>
      </ul>
      <p v-else-if="!loading && !loadFailed" class="compact-chat-panel__hint">暂无成员信息</p>
    </section>

    <GroupCollaboration v-if="groupId" :can-federate="federation?.role === 'owner' && !federation?.archived" :key="groupId" :group-id="groupId" :account-id="currentUserId" :read-only="isArchived" />
    <GroupHeaderSettings v-if="manage && groupId" :key="groupId" :conversation="conversation" />
    <details v-if="manage && groupId && (federation?.role || federation?.canManage)">
      <summary>跨站群聊</summary>
      <GroupFederationPanel :group-id="groupId" :federation="federation" @change="im.updateGroupFederation($event)" />
    </details>

    <footer v-if="manage && (canLeave || canDissolve)" class="compact-chat-panel__exit">
      <div v-if="confirmation" class="compact-chat-panel__confirmation" role="group"
           :aria-label="confirmation === 'dissolve' ? '确认解散群聊' : '确认退出群聊'">
        <p>{{ confirmation === 'dissolve' ? '解散后，成员将无法继续在该群发送消息。' : '退出后，你将不再接收该群的新消息。' }}</p>
        <div class="compact-chat-panel__actions">
          <button type="button" class="compact-chat-panel__button" :disabled="working" @click="confirmation = ''">取消</button>
          <button type="button" class="compact-chat-panel__button is-danger" :disabled="working" @click="exitGroup">
            {{ confirmation === 'dissolve' ? '确认解散' : '确认退出' }}
          </button>
        </div>
      </div>
      <div v-else class="compact-chat-panel__actions">
        <button v-if="canLeave" type="button" class="compact-chat-panel__button is-danger" :disabled="working || !groupId"
                @click="confirmation = 'leave'">退出群聊</button>
        <button v-if="canDissolve" type="button" class="compact-chat-panel__button is-danger"
                :disabled="working" @click="confirmation = 'dissolve'">解散群聊</button>
      </div>
    </footer>
    <BotProfile ref="botProfile" />
  </div>
</template>

<script setup>
import BotProfile from '@/screen/features/im/BotProfile.vue'
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
const botProfile = ref(null)
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { dissolveImGroup, fetchImGroup, leaveImGroup, updateImGroup } from '@/screen/entities/im/api'
import { isArchivedFederationMirror, usesFederatedGroupRules } from '@/screen/entities/im/federation'
import { useImStore } from '@/screen/app/store/im'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AvatarPendant from '../AvatarPendant.vue'
import GroupAvatar from '../GroupAvatar.vue'
import GroupFederationPanel from '../GroupFederationPanel.vue'
import GroupCollaboration from '../GroupCollaboration.vue'
import GroupHeaderSettings from '../GroupHeaderSettings.vue'
import { buildGroupMemberActions } from '../groupMemberActions.js'
import { activeGroupMember, compactFeedback, groupRoleText, operationError, uploadGroupAvatar } from './compactChat.js'
import { useRemarkStore } from '@/screen/app/store/remark'
import { groupMemberName, isBotMember } from '@/screen/entities/im/mentions'

const props = defineProps({
  conversation: { type: Object, default: null },
  currentUserId: { type: [String, Number], default: null },
  federatedDirectPending: { type: String, default: '' },
  federatedDirectError: { type: String, default: '' },
  manage: Boolean
})
const emit = defineEmits(['announcement', 'busy', 'left', 'message', 'message-federated', 'open'])
const im = useImStore()
const remarks = useRemarkStore()
const personName = member => groupMemberName(member, remarks)
const imAppearance = useImAppearanceStore()
const detail = ref(null)
const loading = ref(false)
const loadFailed = ref(false)
const working = ref(false)
const editingName = ref(false)
const nameInput = ref(null)
const name = ref('')
const loadError = ref('')
const confirmation = ref('')
let generation = 0
let disposed = false

const groupId = computed(() => props.conversation?.groupId)
const liveConversation = computed(() => {
  const sameGroup = (item) => item.chatType === 'group' && String(item.groupId) === String(groupId.value)
  return im.conversations.find(sameGroup) || im.groupContacts.find(sameGroup)
})
const conversation = computed(() => liveConversation.value || props.conversation)
const members = computed(() => (im.groupMembers[groupId.value] || []).filter(activeGroupMember))
const memberIds = computed(() => members.value.filter((member) => !member.federationId).map(({ userId }) => userId))
watch(() => memberIds.value.join(','), (ids) => {
  if (ids) imAppearance.loadPeers(memberIds.value)
}, { immediate: true })
const role = computed(() => Number(
  members.value.find((member) => String(member.userId) === String(props.currentUserId))?.role
  ?? conversation.value?.myRole ?? detail.value?.myRole ?? 3
))
const federation = computed(() => conversation.value?.federation ?? detail.value?.federation)
const canMessageFederatedMembers = computed(() => federation.value?.available && !federation.value.archived)
const canOpenMember = (member) => isBotMember(member) || (!member.federationId || canMessageFederatedMembers.value)
const isFederated = computed(() => usesFederatedGroupRules(federation.value))
const isArchived = computed(() => isArchivedFederationMirror(federation.value))
const canEditGroupInfo = computed(() => !isArchived.value && (role.value === 1 || role.value === 2))
const canInviteLocal = computed(() => federation.value?.role !== 'mirror')
const canLeave = computed(() => !(isFederated.value && federation.value?.role === 'owner' && role.value === 1))
const canDissolve = computed(() => federation.value?.role !== 'mirror' && role.value === 1)
const groupName = computed(() => liveConversation.value?.groupName || detail.value?.groupName || props.conversation?.groupName || '群聊')
const groupAvatar = computed(() => liveConversation.value?.groupAvatar ?? detail.value?.groupAvatar ?? props.conversation?.groupAvatar ?? '')
const memberCount = computed(() => liveConversation.value?.memberCount ?? detail.value?.memberCount
  ?? props.conversation?.memberCount ?? members.value.length)
const avatarUrls = computed(() => (members.value.length
  ? members.value.map((member) => member.avatar)
  : conversation.value?.memberAvatarList || []).filter(Boolean))
const announcement = computed(() =>
  im.groupAnnouncements[groupId.value]?.content ?? detail.value?.announcement ?? conversation.value?.announcementPreview ?? '')

async function refresh() {
  const id = groupId.value
  if (!id) return
  const version = ++generation
  loading.value = true
  loadFailed.value = false
  loadError.value = ''
  const [group, roster] = await Promise.allSettled([fetchImGroup(id), im.loadGroupMembers(id, true)])
  if (version !== generation) return
  if (group.status === 'fulfilled') detail.value = group.value
  if (roster.status === 'rejected') {
    loadFailed.value = true
    loadError.value = operationError(roster.reason)
  }
  loading.value = false
}

watch(groupId, () => {
  detail.value = null
  refresh()
}, { immediate: true })
watch(canEditGroupInfo, (allowed) => {
  if (!allowed) editingName.value = false
})
onBeforeUnmount(() => {
  disposed = true
  ++generation
})

function openGroupView(kind) {
  emit('open', { kind, conversation: conversation.value })
}

function activateMember(member) {
  if (isBotMember(member)) return botProfile.value.show(member)
  if (!canOpenMember(member)) return
  if (member.federationId) {
    if (canMessageFederatedMembers.value) emit('message-federated', member.federationId)
    return
  }
  emit('open', { kind: 'user', userId: member.userId, conversation: conversation.value })
}

function federatedMemberActions(member) {
  return buildGroupMemberActions({
    myRole: role.value, member, currentUserId: props.currentUserId, federation: federation.value
  })
}

function startEdit() {
  if (!canEditGroupInfo.value) return
  name.value = groupName.value
  editingName.value = true
  nextTick(() => nameInput.value?.focus({ preventScroll: true }))
}

async function run(operation, message = '') {
  if (working.value || !groupId.value) return false
  working.value = true
  emit('busy', true)
  try {
    await operation(groupId.value)
    if (!disposed && message) compactFeedback().success(message)
    return !disposed
  } catch (error) {
    if (!disposed) compactFeedback().error(error)
    return false
  } finally {
    working.value = false
    if (!disposed) emit('busy', false)
  }
}

async function updateGroup(id, patch) {
  const updated = await updateImGroup(id, patch)
  const fields = patch.name !== undefined
    ? { groupName: updated?.groupName ?? patch.name }
    : { groupAvatar: updated?.groupAvatar ?? patch.avatar }
  detail.value = { ...detail.value, ...fields }
  im.handleGroupEvent({ groupId: id, action: patch.name !== undefined ? 'renamed' : 'avatar_updated', ...fields })
  await im.loadConversations().catch(() => {})
}

async function saveName() {
  const value = name.value.trim()
  if (!canEditGroupInfo.value || !value) return
  if (value === groupName.value || await run((id) => updateGroup(id, { name: value }), '群名已修改')) {
    editingName.value = false
  }
}

function changeAvatar(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!canEditGroupInfo.value || !file) return
  run(async (id) => updateGroup(id, { avatar: await uploadGroupAvatar(file) }), '群头像已更新')
}

async function exitGroup() {
  if (confirmation.value === 'dissolve' ? !canDissolve.value : !canLeave.value) return
  const action = confirmation.value === 'dissolve' ? dissolveImGroup : leaveImGroup
  const id = groupId.value
  if (await run(async (target) => {
    await action(target)
    await im.loadConversations().catch(() => {})
  }, confirmation.value === 'dissolve' ? '群聊已解散' : '已退出群聊')) emit('left', id)
}
</script>

<style scoped>
.compact-chat-panel__announcement-heading { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.compact-chat-panel__announcement {
  display: -webkit-box;
  margin: 0;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
  color: var(--screen-text-secondary);
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.compact-chat-panel__site-badge {
  display: inline-block;
  margin-left: 4px;
  padding: 0 5px;
  border-radius: 4px;
  font-size: 10.5px;
  font-style: normal;
  font-weight: 700;
  line-height: 1.45;
  vertical-align: middle;
}
.compact-chat-panel__site-badge.is-accent {
  color: var(--screen-color-primary);
  background: color-mix(in srgb, var(--screen-color-primary) 13%, transparent);
}
.compact-chat-panel__site-badge.is-neutral {
  color: var(--screen-text-secondary);
  background: var(--screen-bg-soft);
}
</style>
