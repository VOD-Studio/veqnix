<template>
  <div class="compact-chat-panel__flow">
    <p v-if="loading" class="compact-chat-panel__hint" role="status">正在加载用户资料…</p>
    <p v-if="loadError" class="compact-chat-panel__notice is-error" role="alert">{{ loadError }}</p>
    <button v-if="!loading && !profile" type="button" class="compact-chat-panel__button" @click="loadProfile">重新加载</button>
    <template v-if="profile">
      <div class="compact-chat-panel__identity">
        <button type="button" class="compact-chat-panel__avatar" :disabled="!avatar"
                :aria-label="avatarOpen ? '收起头像原图' : '查看头像原图'" :aria-expanded="avatarOpen"
                @click="avatarOpen = !avatarOpen">
          <AvatarPendant :name="displayName" :src="profile.avatar" :frame="appearance.avatarFrameId"
                         :grayscale="!profile.online" :size="52" />
        </button>
        <div class="compact-chat-panel__identity-copy">
          <strong>{{ displayName }}</strong>
          <ImTitleStrip :titles="appearance.titles" />
          <span class="compact-chat-panel__account">
            <ImPresence v-if="!federatedMember" :online="profile.online" />
            {{ federatedMember ? profile.federationId : `@${profile.userName}` }}
          </span>
        </div>
      </div>
      <img v-if="avatarOpen && avatar" class="compact-chat-panel__avatar-preview" :src="avatar" :alt="`${displayName}的头像`" />
      <dl v-if="profile.email || profile.phonenumber || profile.deptName || (!isSelf && profile.signature)"
          class="compact-chat-panel__facts">
        <template v-if="profile.deptName"><dt>部门</dt><dd>{{ profile.deptName }}</dd></template>
        <template v-if="profile.email"><dt>邮箱</dt><dd>{{ profile.email }}</dd></template>
        <template v-if="profile.phonenumber"><dt>电话</dt><dd>{{ profile.phonenumber }}</dd></template>
        <template v-if="!isSelf && profile.signature"><dt>签名</dt><dd>{{ profile.signature }}</dd></template>
      </dl>

      <FederationProfile v-if="isSelf" />
      <form v-if="isSelf" class="compact-chat-panel__flow" @submit.prevent="saveDetails">
        <label class="compact-chat-panel__field">
          <span>个人签名</span>
          <textarea v-model="signature" maxlength="200" rows="2" :disabled="working"></textarea>
        </label>
        <label class="compact-chat-panel__field">
          <span>拍一拍用语</span>
          <input v-model="patSuffix" maxlength="50" :disabled="working" placeholder="留空使用默认用语" />
        </label>
        <div class="compact-chat-panel__actions">
          <button type="submit" class="compact-chat-panel__button is-primary" :disabled="working">保存资料</button>
          <label class="compact-chat-panel__button compact-chat-panel__button--file">
            更换头像
            <input type="file" accept="image/jpeg,image/png,image/webp" aria-label="更换头像"
                   :disabled="working" @change="changeAvatar" />
          </label>
        </div>
      </form>
      <div v-else class="compact-chat-panel__flow">
        <section v-if="!federatedMember" class="compact-chat-panel__flow">
          <button type="button" class="compact-chat-panel__button" :disabled="finding" @click="findCommon">
            {{ finding ? '正在查询…' : '共同群聊' }}{{ commonOpen ? ' · ' + common.length : '' }}
          </button>
          <template v-if="commonOpen">
            <button v-for="group in common" :key="group.groupId" type="button" class="compact-chat-panel__button"
                    @click="emit('message-group', group.groupId)">{{ group.groupName }} ›</button>
            <p v-if="incomplete" role="status">部分群聊加载失败，请重试</p>
            <p v-else-if="!finding && !common.length">还没有共同群聊</p>
          </template>
        </section>
        <form v-if="!federatedMember" class="compact-chat-panel__flow" @submit.prevent="saveRemark(remark)">
          <label class="compact-chat-panel__field">
            <span>好友备注</span>
            <input v-model="remark" maxlength="50" :placeholder="originalName" :disabled="working" />
          </label>
          <div class="compact-chat-panel__actions">
            <button type="submit" class="compact-chat-panel__button" :disabled="working">保存备注</button>
            <button v-if="profile.remark" type="button" class="compact-chat-panel__button" :disabled="working"
                    @click="saveRemark('')">恢复昵称</button>
          </div>
        </form>
        <p v-if="federatedMember && federatedDirectError" class="compact-chat-panel__notice is-error" role="alert">
          {{ federatedDirectError }}
        </p>
        <button v-if="!federatedMember || canMessageFederatedMember" type="button"
                class="compact-chat-panel__button is-primary" :disabled="working || Boolean(federatedMember && federatedDirectPending)"
                @click="openConversation">{{ federatedMember ? (federatedDirectPending ? '打开中…' : '跨站私聊') : '发消息' }}</button>
      </div>

      <section v-if="actions.length" class="compact-chat-panel__flow" aria-label="群成员管理">
        <h3 class="compact-chat-panel__section-label">群成员管理</h3>
        <div v-if="confirmRemove" class="compact-chat-panel__confirmation">
          <p>将 {{ displayName }} 移出当前群聊？</p>
          <div class="compact-chat-panel__actions">
            <button type="button" class="compact-chat-panel__button" :disabled="working"
                    @click="confirmRemove = false">取消</button>
            <button type="button" class="compact-chat-panel__button is-danger" :disabled="working"
                    @click="runMemberAction('remove')">确认移出</button>
          </div>
        </div>
        <div v-else class="compact-chat-panel__actions">
          <button v-for="action in actions" :key="action.key" type="button" class="compact-chat-panel__button"
                  :class="{ 'is-danger': action.danger }" :disabled="working"
                  @click="action.key === 'remove' ? confirmRemove = true : runMemberAction(action.key)">
            {{ action.label }}
          </button>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup>
import FederationProfile from '../FederationProfile.vue'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { updateImFriendRemark, updateImUserProfile } from '@/screen/entities/im/api'
import { uploadAvatar } from '@/screen/entities/user/api'
import { useImStore } from '@/screen/app/store/im'
import { groupMemberName } from '@/screen/entities/im/mentions'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'
import { squareCropAvatar } from '@/screen/shared/media/avatarCrop'
import AvatarPendant from '../AvatarPendant.vue'
import ImPresence from '../ImPresence.vue'
import ImTitleStrip from '../ImTitleStrip.vue'
import { useLiveImProfiles } from '../useLiveImProfiles.js'
import { buildGroupMemberActions, executeGroupMemberAction } from '../groupMemberActions.js'
import { activeGroupMember, compactFeedback, operationError } from './compactChat.js'

const props = defineProps({
  userId: { type: [String, Number], required: true },
  currentUserId: { type: [String, Number], default: null },
  conversation: { type: Object, default: null },
  federatedMember: { type: Object, default: null },
  federatedDirectPending: { type: String, default: '' },
  federatedDirectError: { type: String, default: '' }
})
const emit = defineEmits(['busy', 'message', 'message-group', 'message-federated', 'saved'])
const auth = useAuthStore()
const im = useImStore()
const imAppearance = useImAppearanceStore()
const liveProfile = useLiveImProfiles(() => props.federatedMember ? [] : [props.userId])
const loadedProfile = ref(null)
const profile = computed(() => props.federatedMember ? groupMember.value ?? props.federatedMember
  : im.unavailableProfiles[props.userId] ? null : liveProfile(loadedProfile.value))
const loading = ref(false)
const working = ref(false)
const loadError = ref('')
const avatarOpen = ref(false)
const confirmRemove = ref(false)
const signature = ref('')
const patSuffix = ref('')
const remark = ref('')
let disposed = false

const commonOpen = ref(false)
const finding = ref(false)
const incomplete = ref(false)
const common = computed(() => im.groupContacts.filter(group =>
  im.groupMembers[group.groupId]?.some(member =>
    String(member.userId) === String(props.userId) && activeGroupMember(member))))
async function findCommon() {
  if (commonOpen.value && !incomplete.value) {
    commonOpen.value = false
    return
  }
  commonOpen.value = true
  finding.value = true
  incomplete.value = false
  try {
    await im.loadGroupContacts()
    if (im.groupContactsError) incomplete.value = true
    const groups = im.groupContacts.slice()
    for (let i = 0; i < groups.length; i += 3) {
      const result = await Promise.allSettled(groups.slice(i, i + 3).map(group => im.loadGroupMembers(group.groupId)))
      if (result.some(entry => entry.status === 'rejected')) incomplete.value = true
    }
  } catch {
    incomplete.value = true
  } finally {
    finding.value = false
  }
}

const isSelf = computed(() => props.currentUserId != null && String(props.userId) === String(props.currentUserId))
const appearance = computed(() => imAppearance.appearanceFor(props.userId))
watch([() => props.userId, isSelf], ([userId, mine]) => {
  if (props.federatedMember) return
  if (mine) imAppearance.loadMine().catch(() => {})
  else imAppearance.loadPeers([userId])
}, { immediate: true })
const originalName = computed(() => profile.value?.nickName || profile.value?.userName || '联系人')
const remarks = useRemarkStore()
const displayName = computed(() => groupMember.value ? groupMemberName(groupMember.value, remarks)
  : isSelf.value ? originalName.value : profile.value?.remark || originalName.value)
const avatar = computed(() => resolveAvatarUrl(profile.value?.avatar))
const groupId = computed(() => props.conversation?.groupId)
const groupMember = computed(() => (im.groupMembers[groupId.value] || []).find((member) =>
  String(member.userId) === String(props.userId) && activeGroupMember(member)))
const liveConversation = computed(() => im.conversations.find((item) =>
  item.chatType === 'group' && String(item.groupId) === String(groupId.value)) ?? props.conversation)
const canMessageFederatedMember = computed(() => Boolean(groupMember.value
  && liveConversation.value?.federation?.available && !liveConversation.value.federation.archived))
const actions = computed(() => {
  if (!groupMember.value) return []
  const myRole = (im.groupMembers[groupId.value] || []).find((member) =>
    String(member.userId) === String(props.currentUserId) && activeGroupMember(member))?.role
  return buildGroupMemberActions({
    myRole: Number(myRole ?? liveConversation.value?.myRole),
    member: groupMember.value,
    currentUserId: props.currentUserId,
    federation: liveConversation.value?.federation
  })
})

async function loadProfile() {
  if (loading.value || props.federatedMember) return
  loading.value = true
  loadError.value = ''
  if (groupId.value) im.loadGroupMembers(groupId.value).catch(() => {})
  try {
    loadedProfile.value = await im.loadUserProfile(props.userId)
  } catch (error) {
    loadError.value = operationError(error)
  } finally {
    loading.value = false
  }
}

function openConversation() {
  if (props.federatedMember) {
    if (canMessageFederatedMember.value) emit('message-federated', profile.value.federationId)
  } else {
    emit('message', profile.value.userId)
  }
}

watch([() => profile.value?.userId, () => profile.value?.remark || '',
  () => profile.value?.signature || '', () => profile.value?.patSuffix || ''],
([id, nextRemark, nextSignature, nextSuffix], [previousId, previousRemark, previousSignature, previousSuffix] = []) => {
  const switched = id !== previousId
  if (switched || remark.value === previousRemark) remark.value = nextRemark
  if (switched || signature.value === previousSignature) signature.value = nextSignature
  if (switched || patSuffix.value === previousSuffix) patSuffix.value = nextSuffix
}, { immediate: true })

loadProfile()
onBeforeUnmount(() => { disposed = true })

async function run(operation, message) {
  if (working.value || !profile.value) return
  working.value = true
  emit('busy', true)
  try {
    await operation()
    if (!disposed && message) compactFeedback().success(message)
  } catch (error) {
    if (!disposed) compactFeedback().error(error)
  } finally {
    working.value = false
    if (!disposed) emit('busy', false)
  }
}

function apply(updated) {
  loadedProfile.value = { ...profile.value, ...updated }
  if (!disposed) emit('saved', loadedProfile.value)
}

function saveDetails() {
  if (!isSelf.value) return
  run(async () => {
    const changes = { signature: signature.value.trim(), patSuffix: patSuffix.value.trim() }
    apply({ ...changes, ...await updateImUserProfile(changes) })
  }, '资料已保存')
}

function saveRemark(value) {
  if (isSelf.value) return
  const cleaned = value.trim() === originalName.value ? '' : value.trim()
  run(async () => {
    const updated = await updateImFriendRemark(props.userId, cleaned)
    apply({ remark: cleaned, ...updated })
    remark.value = profile.value.remark || ''
  }, cleaned ? '好友备注已保存' : '已恢复好友昵称')
}

function changeAvatar(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!isSelf.value || !file) return
  run(async () => {
    if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) throw new Error('请上传 JPG、PNG 或 WebP 图片')
    if (file.size > 10 * 1024 * 1024) throw new Error('头像大小不能超过 10 MB')
    const result = await uploadAvatar(await squareCropAvatar(file))
    if (!result?.imgUrl) throw new Error('未收到新头像地址，请重试')
    apply({ avatar: result.imgUrl })
    auth.fetchUser().catch(() => {})
  }, '头像已更新')
}

function runMemberAction(key) {
  const action = actions.value.find((item) => item.key === key)
  if (!action) return
  run(async () => {
    await executeGroupMemberAction(groupId.value, groupMember.value, key)
    confirmRemove.value = false
    await Promise.allSettled([im.loadGroupMembers(groupId.value, true), im.loadConversations()])
  }, action.successLabel)
}
</script>
