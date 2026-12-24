<template>
  <form class="compact-chat-panel__flow" @submit.prevent="submit">
    <template v-if="create">
      <label class="compact-chat-panel__field">
        <span>群名称</span>
        <input v-model="name" required maxlength="30" placeholder="给群聊起个名字" />
      </label>
      <div class="compact-chat-panel__identity">
        <GroupAvatar :name="name || '群聊'" :src="avatar" :size="36" />
        <label class="compact-chat-panel__button compact-chat-panel__button--file">
          {{ uploading ? '上传中…' : '设置群头像' }}
          <input type="file" accept="image/png,image/jpeg,image/gif,image/webp"
                 :disabled="uploading || sending" aria-label="设置群头像" @change="pickAvatar" />
        </label>
      </div>
    </template>

    <div class="compact-chat-panel__selection">
      <label class="compact-chat-panel__field">
        <span>搜索联系人</span>
        <input v-model="keyword" type="search" maxlength="30" placeholder="搜索昵称或账号" />
      </label>
      <div v-if="selected.length" class="compact-chat-panel__chips" aria-label="已选择的成员">
        <button v-for="user in displayedSelection" :key="user.userId" type="button"
                :aria-label="`移除 ${personName(user)}`" :disabled="sending" @click="toggle(user)">
          {{ personName(user) }} <AppIcon name="close" :size="12" />
        </button>
      </div>
    </div>

    <p v-if="notice" class="compact-chat-panel__notice is-error" role="alert">{{ notice }}</p>
    <fieldset v-sliding-highlight="{ items: '.compact-chat-panel__person' }" class="compact-chat-panel__choices" :disabled="sending">
      <legend class="compact-chat-panel__section-label">选择成员</legend>
      <label v-for="user in displayedUsers" :key="user.userId" class="compact-chat-panel__person">
        <input type="checkbox" :checked="selectedIds.has(String(user.userId))"
               :disabled="excludedIds.has(String(user.userId))" @change="toggle(user, $event)" />
        <AvatarPendant :name="personName(user)" :src="user.avatar" :size="32"
                       :frame="imAppearance.appearanceFor(user.userId)?.avatarFrameId" />
        <span class="compact-chat-panel__person-name">{{ personName(user) }}</span>
        <small v-if="excludedIds.has(String(user.userId))">已在群中</small>
      </label>
      <p v-if="loading" class="compact-chat-panel__hint" role="status">正在加载联系人…</p>
      <p v-else-if="!users.length && !notice" class="compact-chat-panel__hint">
        {{ keyword.trim() ? '没有找到匹配的联系人' : '暂无可邀请的联系人' }}
      </p>
      <button v-if="hasMore && !loading" type="button" class="compact-chat-panel__button" @click="search(page + 1)">
        加载更多
      </button>
    </fieldset>
    <footer class="compact-chat-panel__footer">
      <span class="compact-chat-panel__hint">已选择 {{ selected.length }} 人</span>
      <button type="submit" class="compact-chat-panel__button is-primary" :disabled="!canSubmit">
        {{ sending ? '提交中…' : create ? '创建群聊' : '邀请入群' }}
      </button>
    </footer>
  </form>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { fetchImUsers, inviteImGroupMembers } from '@/screen/entities/im/api'
import { useImStore } from '@/screen/app/store/im'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useLiveImProfiles } from '@/screen/features/im/useLiveImProfiles'
import AvatarPendant from '../AvatarPendant.vue'
import GroupAvatar from '../GroupAvatar.vue'
import { compactFeedback, uploadGroupAvatar, operationError } from './compactChat.js'

const props = defineProps({
  conversation: { type: Object, default: null },
  currentUserId: { type: [String, Number], default: null },
  create: Boolean
})
const emit = defineEmits(['busy', 'created', 'invited'])
const im = useImStore()
const imAppearance = useImAppearanceStore()
const name = ref('')
const keyword = ref('')
const selected = ref([])
const users = ref([])
const liveProfile = useLiveImProfiles(() => [...users.value, ...selected.value].map(({ userId }) => userId))
const displayedUsers = computed(() => users.value.map(liveProfile))
const displayedSelection = computed(() => selected.value.map(liveProfile))
const page = ref(1)
const hasMore = ref(false)
const loading = ref(false)
const sending = ref(false)
const uploading = ref(false)
const notice = ref('')
const avatar = ref('')
watch(users, (results) => {
  if (results.length) imAppearance.loadPeers(results.map(({ userId }) => userId))
})
let version = 0
let searchTimer
let disposed = false

const groupId = computed(() => props.conversation?.groupId)
const personName = user => im.groupDisplayName(props.create ? null : groupId.value, user.userId,
  user.remark || user.nickName || user.userName || '联系人')
const excludedIds = computed(() => new Set([
  String(props.currentUserId),
  ...(im.groupMembers[groupId.value] || []).filter((member) => String(member.status ?? '0') === '0')
    .map((member) => String(member.userId))
]))
const selectedIds = computed(() => new Set(selected.value.map((user) => String(user.userId))))
const canSubmit = computed(() => !sending.value && !uploading.value
  && selected.value.some((user) => !excludedIds.value.has(String(user.userId)))
  && Boolean(props.create ? name.value.trim() : groupId.value))

function toggle(user, event) {
  const id = String(user.userId)
  if (selectedIds.value.has(id)) selected.value = selected.value.filter((item) => String(item.userId) !== id)
  else if (!excludedIds.value.has(id)) {
    const limit = props.create ? 199 : 50
    if (selected.value.length >= limit) {
      if (event) event.target.checked = false
      notice.value = `最多选择 ${limit} 名成员`
      return
    }
    selected.value.push(user)
  }
  notice.value = ''
}

async function search(nextPage = 1) {
  const request = ++version
  loading.value = true
  try {
    const result = await fetchImUsers({ keyword: keyword.value.trim() || undefined, pageNum: nextPage, pageSize: 30 })
    if (request !== version) return
    const records = result?.records || []
    const items = nextPage === 1 ? records : [...users.value, ...records]
    users.value = [...new Map(items.map((user) => [String(user.userId), user])).values()]
    page.value = Number(result?.pageNum || nextPage)
    hasMore.value = Boolean(result?.hasMore)
  } catch (error) {
    if (request === version) notice.value = operationError(error)
  } finally {
    if (request === version) loading.value = false
  }
}

watch(keyword, () => {
  ++version
  window.clearTimeout(searchTimer)
  loading.value = true
  users.value = []
  notice.value = ''
  searchTimer = window.setTimeout(() => search(), 260)
})
search()
onBeforeUnmount(() => {
  disposed = true
  ++version
  window.clearTimeout(searchTimer)
})

async function pickAvatar(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  uploading.value = true
  emit('busy', true)
  notice.value = ''
  try {
    avatar.value = await uploadGroupAvatar(file)
  } catch (error) {
    if (!disposed) compactFeedback().error(error)
  } finally {
    uploading.value = false
    if (!disposed) emit('busy', false)
  }
}

async function submit() {
  if (!canSubmit.value) return
  const memberIds = selected.value.filter((user) => !excludedIds.value.has(String(user.userId))).map((user) => user.userId)
  if (!memberIds.length) return
  sending.value = true
  emit('busy', true)
  notice.value = ''
  let conversation
  let invited = false
  try {
    if (props.create) {
      conversation = await im.startGroup({
        name: name.value.trim(), memberIds, ...(avatar.value ? { avatar: avatar.value } : {})
      })
    } else {
      await inviteImGroupMembers(groupId.value, memberIds)
      await Promise.allSettled([im.loadGroupMembers(groupId.value, true), im.loadConversations()])
      invited = true
    }
  } catch (error) {
    if (!disposed) compactFeedback().error(error)
  } finally {
    sending.value = false
    if (!disposed) emit('busy', false)
  }
  if (disposed) return
  if (conversation) emit('created', conversation)
  if (invited) {
    compactFeedback().success('已邀请入群')
    emit('invited')
  }
}
</script>
