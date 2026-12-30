<template>
  <Teleport to="body">
    <section
      v-if="visible"
      class="im-overlay group-profile-card fx-idle-glow-breathe"
      :style="cardStyle"
      role="dialog"
      aria-modal="false"
      aria-label="群资料"
      @click.stop
    >
      <div v-if="inApp" class="app-page-bar">
        <button type="button" aria-label="关闭群资料" @click="emit('close')"><AppIcon name="arrow-left" :size="22" /></button>
        群资料
      </div>
      <header class="group-profile-card__head" :class="{ 'has-cover': inApp && canManage }">
        <GroupAvatar
          :name="groupName"
          :src="groupAvatar"
          :members="avatarUrls"
          :size="64"
        />
        <div class="group-profile-card__title">
          <strong>{{ groupName }}</strong>
          <small v-if="inApp">{{ memberCount }} 人 · 我是{{ roleText }}</small>
          <small>群号 {{ groupId || '—' }}</small>
        </div>
        <button v-if="!inApp" type="button" class="group-profile-card__close" aria-label="关闭群资料" @click="$emit('close')">
          <AppIcon name="close" :size="15" />
        </button>
      </header>

      <div class="group-profile-card__body">
        <p v-if="loading" class="group-profile-card__sync tech-loading" role="status">群资料同步中…</p>

        <div v-if="!inApp" class="group-profile-card__summary">
          <span><b>{{ memberCount }}</b><small>群成员</small></span>
          <span><b>{{ roleText }}</b><small>我的角色</small></span>
        </div>

        <section class="group-profile-card__section">
          <div class="group-profile-card__label">
            <strong>群成员</strong>
            <button v-if="inApp" type="button" class="group-profile-card__all" @click="emit('manage', groupId, 'members')">
              全部 {{ memberCount }} 人 <AppIcon name="chevron-right" :size="14" />
            </button>
            <small v-else>展示前 {{ Math.min(memberCount, 9) }} 位</small>
          </div>
          <div class="group-profile-card__members" :aria-label="`${memberCount} 位群成员`">
            <component :is="isBotMember(member) ? 'button' : 'span'" v-for="(member, index) in visibleMembers"
                  :type="isBotMember(member) ? 'button' : undefined"
                  @click="isBotMember(member) && botProfile.show(member)" :key="member.userId || `${member.avatar}-${index}`"
                  class="group-profile-card__member" :title="memberName(member)">
              <AvatarPendant :name="memberName(member)" :src="member.avatar" :size="34"
                             :frame="imAppearance.appearanceFor(member.userId)?.avatarFrameId" />
              <em v-if="Number(member.role) === 1">群主</em>
              <em v-else-if="isBotMember(member)">AI</em>
            </component>
            <span v-if="memberCount > visibleMembers.length" class="group-profile-card__more">
              +{{ memberCount - visibleMembers.length }}
            </span>
          </div>
        </section>

        <dl class="group-profile-card__rows">
          <div>
            <dt>群主</dt>
            <dd>{{ ownerName }}</dd>
          </div>
          <div>
            <dt>群公告</dt>
            <dd>
              <button type="button" class="group-profile-card__announcement" :disabled="groupId == null"
                      aria-label="查看群公告" @click="emit('announcement', groupId)">
                <span>{{ announcement || '该群还没有公告' }}</span>
                <AppIcon name="chevron-down" :size="14" />
              </button>
            </dd>
          </div>
        </dl>
        <div v-if="inApp && groupId" class="group-profile-card__section group-profile-card__shortcuts">
          <button v-if="!canManage && !isArchivedFederationMirror(conversation?.federation)" type="button"
                  @click="emit('manage', groupId, 'nickname')">
            我的群昵称 <small>{{ myNickname || '使用原昵称' }} 〉</small>
          </button>
          <button type="button" @click="emit('manage', groupId, 'pins')">
            群置顶 <small>{{ im.groupPins[groupId]?.length ?? 0 }} 条 〉</small>
          </button>
        </div>
        <GroupCollaboration v-if="inApp && groupId" :can-federate="conversation?.federation?.role === 'owner' && !conversation?.federation?.archived" :key="groupId" :group-id="groupId"
          :account-id="currentUserId" :read-only="isArchivedFederationMirror(conversation?.federation)" />
        <button v-if="inApp && groupId" type="button" class="group-profile-card__section group-profile-card__search"
                @click="emit('search-history', groupId)">查找聊天记录 <AppIcon name="arrow-right" :size="16" /></button>
        <template v-if="inApp && groupId && !canManage">
          <GroupHeaderSettings :key="groupId" class="group-profile-card__section" :conversation="liveConversation || conversation" />
          <button v-if="activeMembers.some(isBotMember) && conversation?.federation?.role !== 'mirror' && conversation?.federation?.kind !== 'direct'"
                  type="button" class="group-profile-card__section group-profile-card__search" @click="emit('manage', groupId, 'bot')">
            我的回复偏好 <AppIcon name="arrow-right" :size="16" />
          </button>
          <button type="button" class="group-profile-card__section group-profile-card__exit"
                  @click="emit('manage', groupId, 'leave')">退出群聊</button>
        </template>
      </div>

      <footer class="group-profile-card__actions">
        <button type="button" class="is-primary" @click="$emit('message', groupId)">
          <AppIcon name="message" :size="14" />
          发消息
        </button>
        <button v-if="canManage || inApp" type="button" @click="$emit('manage', groupId)">
          <AppIcon name="users" :size="14" />
          {{ canManage ? '群管理' : '群设置' }}
        </button>
      </footer>
    </section>
  </Teleport>
  <BotProfile ref="botProfile" />
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import { isArchivedFederationMirror } from '@/screen/entities/im/federation'
import GroupHeaderSettings from './GroupHeaderSettings.vue'
import GroupCollaboration from './GroupCollaboration.vue'
import BotProfile from '@/screen/features/im/BotProfile.vue'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
const botProfile = ref(null)
import { fetchImGroup } from '@/screen/entities/im/api'
import { useImStore } from '@/screen/app/store/im'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { useRemarkStore } from '@/screen/app/store/remark'
import { groupMemberName, isBotMember } from '@/screen/entities/im/mentions'
import AvatarPendant from '@/screen/features/im/AvatarPendant.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import GroupAvatar from '@/screen/features/im/GroupAvatar.vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  conversation: { type: Object, default: null },
  currentUserId: { type: [Number, String], default: null },
  x: { type: Number, default: 0 },
  y: { type: Number, default: 0 }
})

const emit = defineEmits(['close', 'message', 'manage', 'announcement', 'search-history'])

const im = useImStore()
const imAppearance = useImAppearanceStore()
const remarks = useRemarkStore()
const detail = ref(null)
const loading = ref(false)
let loadVersion = 0

const groupId = computed(() => props.conversation?.groupId)
const liveConversation = computed(() => {
  const sameGroup = (item) => item.chatType === 'group' && String(item.groupId) === String(groupId.value)
  return im.conversations.find(sameGroup) || im.groupContacts.find(sameGroup)
})
const members = computed(() => im.groupMembers[groupId.value] || [])
const groupName = computed(() => liveConversation.value?.groupName || detail.value?.groupName || props.conversation?.groupName || '群聊')
const groupAvatar = computed(() => liveConversation.value?.groupAvatar ?? detail.value?.groupAvatar ?? props.conversation?.groupAvatar ?? '')
const memberCount = computed(() => Number(liveConversation.value?.memberCount ?? detail.value?.memberCount
  ?? props.conversation?.memberCount ?? members.value.length))
const role = computed(() => Number(
  members.value.find((item) => String(item.userId) === String(props.currentUserId))?.role
  ?? liveConversation.value?.myRole ?? detail.value?.myRole ?? props.conversation?.myRole ?? 3
))
const myNickname = computed(() => members.value.find(item =>
  String(item.userId) === String(props.currentUserId))?.groupNickname)
const roleText = computed(() => ({ 1: '群主', 2: '管理员', 3: '成员' })[role.value] || '成员')
const canManage = computed(() => [1, 2].includes(role.value))
const activeMembers = computed(() => members.value.filter((item) => String(item.status ?? '0') === '0'))
const ownerName = computed(() => {
  const owner = activeMembers.value.find((item) => Number(item.role) === 1)
  return memberName(owner) || props.conversation?.ownerNickName || '群主'
})
const announcement = computed(() =>
  im.groupAnnouncements[groupId.value]?.content ?? detail.value?.announcement ?? props.conversation?.announcementPreview ?? '')

const immediateMembers = computed(() => (liveConversation.value?.memberAvatarList ?? props.conversation?.memberAvatarList ?? []).filter(Boolean).map((item, index) => (
  typeof item === 'string' ? { userId: `preview-${index}`, avatar: item, nickName: '群成员' } : item
)))
const visibleMembers = computed(() => (activeMembers.value.length ? activeMembers.value : immediateMembers.value).slice(0, 9))
const avatarUrls = computed(() => visibleMembers.value.map((item) => item.avatar).filter(Boolean))
const visibleMemberIds = computed(() => visibleMembers.value.map(({ userId }) => userId).filter((id) => /^[1-9]\d*$/.test(String(id))))

watch([() => props.visible, () => visibleMemberIds.value.join(',')], ([visible]) => {
  if (visible && visibleMemberIds.value.length) imAppearance.loadPeers(visibleMemberIds.value)
}, { immediate: true })

function memberName(member) {
  return member ? groupMemberName(member, remarks) : ''
}

const cardStyle = computed(() => {
  const cardWidth = 320
  let left = props.x + 14
  let top = Math.max(12, props.y - 24)
  if (left + cardWidth > window.innerWidth - 12) left = Math.max(12, window.innerWidth - cardWidth - 12)
  if (top + 480 > window.innerHeight - 12) top = Math.max(12, window.innerHeight - 492)
  return { left: `${left}px`, top: `${top}px` }
})

async function load() {
  const id = groupId.value
  if (!id) return
  const version = ++loadVersion
  loading.value = true
  try {
    const [group] = await Promise.all([
      fetchImGroup(id),
      im.loadGroupMembers(id).catch(() => [])
    ])
    if (version !== loadVersion) return
    detail.value = group || null
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

function onDocumentClick(event) {
  if (event.target?.closest?.('.app-modal__dialog')) return
  emit('close')
}

function onKeydown(event) {
  if (event.key !== 'Escape' || event.defaultPrevented || !props.visible) return
  event.preventDefault()
  emit('close')
}

watch(() => [props.visible, props.conversation?.groupId], ([visible]) => {
  loadVersion += 1
  detail.value = null
  document.removeEventListener('click', onDocumentClick)
  document.removeEventListener('keydown', onKeydown)
  if (!visible) return
  load().catch(() => { loading.value = false })
  const version = loadVersion
  setTimeout(() => {
    if (!props.visible || version !== loadVersion) return
    document.addEventListener('click', onDocumentClick)
    document.addEventListener('keydown', onKeydown)
  }, 0)
})

onBeforeUnmount(() => {
  loadVersion += 1
  document.removeEventListener('click', onDocumentClick)
  document.removeEventListener('keydown', onKeydown)
})
</script>

<style scoped>
.group-profile-card { position:fixed;z-index:var(--im-floating-menu-layer, 1110);width:min(320px,calc(100vw - 24px));max-height:calc(100dvh - 24px);min-height:0;overflow:auto;color:var(--screen-text-primary);background-color:var(--screen-bg-solid,var(--screen-bg-card));background-image:var(--screen-paper-noise);border:1px solid var(--screen-border-color);border-radius:14px;box-shadow:var(--screen-shadow-elevated);animation:group-profile-card-in 180ms cubic-bezier(.16,.84,.3,1) both; }
.group-profile-card__head { position:relative;display:flex;min-height:104px;padding:18px;align-items:center;gap:14px;color:var(--screen-text-primary);background:linear-gradient(135deg,var(--screen-bg-soft),var(--screen-bg-solid,var(--screen-bg-card)));border-bottom:1px solid var(--screen-border-color-light); }
.group-profile-card__title { display:grid;min-width:0;gap:4px; }
.group-profile-card__title strong { overflow:hidden;font-size:17px;text-overflow:ellipsis;white-space:nowrap; }
.group-profile-card__title small { color:var(--screen-text-secondary);font-family:var(--screen-font-numeric);font-size:10px; }
.group-profile-card__close { position:absolute;top:10px;right:10px;display:grid;width:30px;height:30px;place-items:center;color:var(--screen-text-secondary);background:var(--screen-bg-soft);border:1px solid transparent;border-radius:8px; }
.group-profile-card__close:hover { border-color:var(--screen-border-hover); }
.group-profile-card__body { padding:14px 18px 8px; }
.group-profile-card__sync { margin:0 0 9px;color:var(--screen-text-secondary);font-size:10px; }
.group-profile-card__summary { display:grid;grid-template-columns:1fr 1fr;gap:8px; }
.group-profile-card__summary span { display:grid;min-height:58px;padding:8px;place-items:center;background:var(--screen-bg-soft);border:1px solid var(--screen-border-color-light);border-radius:9px; }
.group-profile-card__summary b { color:var(--screen-color-primary);font-family:var(--screen-font-numeric);font-size:14px; }
.group-profile-card__summary small { color:var(--screen-text-secondary);font-size:9px; }
.group-profile-card__section { margin-top:14px; }
.group-profile-card__label { display:flex;align-items:center;justify-content:space-between; }
.group-profile-card__label strong { font-size:12px; }
.group-profile-card__label small { color:var(--screen-text-secondary);font-size:9px; }
.group-profile-card__members { display:flex;min-height:46px;margin-top:9px;align-items:center;gap:6px;flex-wrap:wrap; }
.group-profile-card__member { position:relative;display:inline-grid; }
.group-profile-card__member em { position:absolute;right:-4px;bottom:-2px;padding:0 3px;color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-radius:4px;font-size:7px;font-style:normal;line-height:14px; }
.group-profile-card__more { display:grid;width:34px;height:34px;place-items:center;color:var(--screen-text-secondary);background:var(--screen-bg-soft);border:1px solid var(--screen-border-color-light);border-radius:50%;font-size:9px; }
.group-profile-card__rows { margin:12px 0 0; }
.group-profile-card__rows div { display:grid;grid-template-columns:56px minmax(0,1fr);min-height:38px;padding:8px 0;align-items:start;border-top:1px solid var(--screen-border-color-light);font-size:11px; }
.group-profile-card__rows dt { color:var(--screen-text-secondary); }
.group-profile-card__rows dd { margin:0;color:var(--screen-text-regular);line-height:1.6;overflow-wrap:anywhere; }
.group-profile-card__announcement { display:flex;align-items:center;justify-content:space-between;gap:8px;width:100%;min-height:36px;padding:4px 5px;border-radius:5px;text-align:start;cursor:pointer; }
.group-profile-card__announcement span { display:-webkit-box;overflow:hidden;-webkit-box-orient:vertical;-webkit-line-clamp:2;white-space:pre-wrap;overflow-wrap:anywhere; }
.group-profile-card__announcement svg { flex:none;transform:rotate(-90deg); }
.group-profile-card__announcement:hover:not(:disabled) { background:var(--screen-bg-hover); }
.group-profile-card__announcement:focus-visible { outline:2px solid var(--screen-color-primary);outline-offset:-2px; }
@media (max-width:767px) { .group-profile-card__announcement { min-height:40px; } }
.group-profile-card__actions { display:flex;padding:10px 18px 18px;gap:8px; }
.group-profile-card__actions button { display:flex;min-height:38px;flex:1;align-items:center;justify-content:center;gap:6px;color:var(--screen-text-primary);background:var(--screen-bg-soft);border:1px solid var(--screen-border-color);border-radius:9px;font-size:12px;font-weight:650; }
.group-profile-card__actions button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-primary);border-color:var(--screen-color-primary); }
@keyframes group-profile-card-in { from { opacity:0;transform:scale(.96) translate3d(0,6px,0); } to { opacity:1;transform:scale(1) translate3d(0,0,0); } }
@media (max-width:560px) { .group-profile-card { inset:0!important;width:100%;max-height:100dvh;border:0;border-radius:0; } .group-profile-card__head { padding-top:calc(20px + var(--vx-safe-top, env(safe-area-inset-top,0px))); } }
@media (prefers-reduced-motion:reduce) { .group-profile-card { animation:none; } }
.group-profile-card__all, .group-profile-card__shortcuts button {
  display: flex;
  align-items: center;
  justify-content: space-between;
  border: 0;
  color: inherit;
  background: none;
  min-height: 44px;
}
.group-profile-card__all { color: var(--on); font-size: 13px }
.group-profile-card__shortcuts button { width: 100%; gap: 12px; font-size: 15px }
.group-profile-card__shortcuts small { max-width: 58%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--sub) }
.group-profile-card__exit { width: 100%; min-height: 48px; color: var(--err); font-size: 15px }
</style>
