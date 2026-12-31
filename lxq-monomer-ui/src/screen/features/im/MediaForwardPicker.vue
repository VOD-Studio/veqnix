<template>
  <Teleport to="body">
    <dialog ref="panel" class="media-forward" aria-label="选择聊天" @cancel.prevent="back" @keydown.esc.stop.prevent="back">
      <div class="picker">
        <header>
          <button @click="back">取消</button>
          <strong>选择聊天</strong>
          <button @click="toggleMode">{{ multi ? '单选' : '多选' }}</button>
        </header>
        <label class="search" :class="{ empty: !query }">
          <AppIcon name="search" :size="17" />
          <input v-model="query" type="search" aria-label="搜索聊天" placeholder="搜索" autocomplete="off" />
        </label>
        <main ref="list">
          <section v-if="!term && recent.length" class="recent">
            <h3>最近转发</h3>
            <div class="strip">
              <button v-for="entry in recent" :key="entry.id" :aria-pressed="multi ? selected.has(entry.id) : undefined"
                :disabled="!!entry.blocked" @click="choose(entry)">
                <GroupAvatar :name="entry.name" :src="entry.avatar" :members="entry.members" :size="56" />
                <span class="name">{{ entry.name }}</span>
                <i v-if="selected.has(entry.id)"><AppIcon name="check" :size="14" /></i>
              </button>
            </div>
          </section>
          <section v-for="section in sections" :key="section.title" class="chats">
            <h3>{{ section.title }}</h3>
            <button v-for="entry in section.rows" :key="entry.id" class="chat"
              :aria-pressed="multi ? selected.has(entry.id) : undefined" :disabled="!!entry.blocked" @click="choose(entry)">
              <i v-if="multi"><AppIcon v-if="selected.has(entry.id)" name="check" :size="16" /></i>
              <GroupAvatar :name="entry.name" :src="entry.avatar" :members="entry.members" :size="40" />
              <span class="name">{{ entry.name }}</span>
              <small v-if="entry.count">({{ entry.count }})</small>
              <small v-if="entry.blocked" class="hint">{{ entry.blocked }}</small>
              <small v-else-if="entry.current" class="hint">当前聊天</small>
            </button>
          </section>
          <p v-if="!sections.length" class="empty-text">{{ term ? '没有找到匹配的聊天' : '暂无可转发的会话' }}</p>
        </main>
        <footer v-if="multi">
          <div class="strip">
            <button v-for="entry in chosen" :key="entry.id" :aria-label="'移除' + entry.name" @click="choose(entry)">
              <GroupAvatar :name="entry.name" :src="entry.avatar" :members="entry.members" :size="32" />
            </button>
          </div>
          <button class="primary" :disabled="!chosen.length" @click="review(chosen)">下一步{{ chosen.length ? ' (' + chosen.length + ')' : '' }}</button>
        </footer>
      </div>
      <dialog ref="confirmation" class="confirm" aria-label="确认转发" @cancel.stop.prevent="back" @click.self="back">
        <div>
          <strong>发送给</strong>
          <div class="targets">
            <div v-for="entry in targets" :key="entry.id">
              <GroupAvatar :name="entry.name" :src="entry.avatar" :members="entry.members" :size="32" />
              <span class="name">{{ entry.name }}</span>
            </div>
          </div>
          <div class="preview">
            <VideoCover v-if="item.kind === 'video'" :src="item.url" />
            <img v-else :src="chatPreview(item.url)" alt="待转发的图片" />
          </div>
          <p v-if="error" role="alert">{{ error }}</p>
          <div class="buttons">
            <button :disabled="sending" @click="back">取消</button>
            <button class="primary" :disabled="sending" @click="send">
              {{ sending ? '发送中…' : '确认发送' + (item.kind === 'video' ? '视频' : '图片') }}
            </button>
          </div>
        </div>
      </dialog>
    </dialog>
  </Teleport>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { newClientMsgId, useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { isFederatedDirectConversation } from '@/screen/entities/im/federation'
import { chatPreview } from '@/screen/entities/im/media'
import { getToken } from '@/screen/shared/api/token'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import VideoCover from '@/screen/shared/ui/VideoCover.vue'
import GroupAvatar from './GroupAvatar.vue'
import { mediaFile } from './chatMedia'

const props = defineProps({ item: Object, currentId: [String, Number] })
const emit = defineEmits(['close', 'sent'])
const im = useImStore()
const remarks = useRemarkStore()
const token = getToken()
const owner = im.socketUserId ?? useAuthStore().userInfo?.userId
const historyKey = owner ? 'im-media-forward:v1:' + owner : null
const panel = ref(null)
const confirmation = ref(null)
const list = ref(null)
const query = ref('')
const term = computed(() => query.value.trim().toLowerCase())
const multi = ref(false)
const selected = ref(new Map())
const chosen = computed(() => [...selected.value.values()])
const targets = ref([])
const sending = ref(false)
const error = ref('')
const controller = new AbortController()
const current = () => !controller.signal.aborted && token === getToken()

function readHistory() {
  if (!historyKey) return []
  try {
    const ids = JSON.parse(localStorage.getItem(historyKey))
    return Array.isArray(ids) ? ids.slice(0, 10) : []
  } catch { return [] }
}
const history = ref(readHistory())
const chats = computed(() => im.orderedConversations.map(chat => {
  const direct = isFederatedDirectConversation(chat)
  const group = chat.chatType === 'group'
  const name = direct ? remarks.displayNameOf(chat.directPeerUserId, chat.groupName || '联系人')
    : group ? chat.groupName || '群聊' : remarks.peerNameOf(chat)
  return {
    id: String(chat.conversationId), name, avatar: group ? chat.groupAvatar : chat.peerAvatar,
    members: group && !direct ? chat.memberAvatarList : undefined,
    count: group && !direct ? chat.memberCount : null,
    current: String(props.currentId) === String(chat.conversationId),
    blocked: chat.federation?.archived ? '已归档' : group && chat.muted ? '已禁言' : '',
    keywords: [name, chat.peerUserName, chat.peerUsername, chat.peerNickName, chat.groupName].join(' ').toLowerCase()
  }
}))
const recent = computed(() => history.value.map(id => chats.value.find(c => c.id === id)).filter(Boolean))
const sections = computed(() => {
  const rows = chats.value.filter(entry => entry.keywords.includes(term.value))
  const result = rows.length ? [{ title: term.value ? '聊天' : '最近聊天', rows }] : []
  if (term.value) {
    const peers = new Set(im.conversations.map(c => String(c.peerUserId)))
    const contacts = im.orderedUsers.filter(user => !peers.has(String(user.userId)) && String(user.userId) !== String(owner))
      .map(user => ({
        id: 'user:' + user.userId, userId: user.userId, name: remarks.contactNameOf(user), avatar: user.avatar,
        keywords: [remarks.contactNameOf(user), user.nickName, user.userName].join(' ').toLowerCase()
      })).filter(entry => entry.keywords.includes(term.value))
    if (contacts.length) result.push({ title: '联系人', rows: contacts })
  }
  return result
})
watch(term, () => { list.value.scrollTop = 0 })
function toggleMode() {
  selected.value.clear()
  multi.value = !multi.value
}
function choose(entry) {
  if (!multi.value) return review([entry])
  if (!selected.value.delete(entry.id)) selected.value.set(entry.id, entry)
}
function review(entries) {
  error.value = ''
  targets.value = entries
  confirmation.value.showModal()
}
function back() {
  if (sending.value) return
  if (confirmation.value.open) confirmation.value.close()
  else emit('close')
}
defineExpose({ back })
onMounted(() => panel.value.showModal())
onBeforeUnmount(() => {
  controller.abort()
  confirmation.value.close()
  panel.value.close()
})

// Reuse the pending bubble and its idempotency key on a retry. A socket write
// alone is not a delivery receipt. The IM store resolves pending on ACK or timeout.
const attempts = new Map()
async function deliver(file, chat) {
  const id = String(chat.conversationId)
  if (!attempts.has(id)) attempts.set(id, newClientMsgId())
  const clientId = attempts.get(id)
  const find = () => im.messagesByConversation[id]?.find(m => m.clientMsgId === clientId && String(m.senderId) === String(owner))
  const previous = find()
  if (previous?.failed) await im.retryOutgoingMessage(clientId)
  else if (!previous) {
    if (props.item.kind === 'video') await im.sendVideoMessage(file, clientId, chat)
    else await im.sendImageMessage(file, clientId, null, chat)
  }
  if (!current()) return
  if (find()?.pending) {
    await new Promise(resolve => {
      const finish = () => {
        stop()
        controller.signal.removeEventListener('abort', finish)
        resolve()
      }
      const stop = watch(() => find()?.pending, pending => { if (!pending) finish() })
      controller.signal.addEventListener('abort', finish, { once: true })
    })
  }
  const result = find()
  if (!result?.msgId) throw new Error(result?.retryError || '未收到发送确认，请重试')
}

// Download the original once. A retry must never include a recipient that already succeeded.
async function send() {
  if (sending.value) return
  if (!current()) return emit('close')
  sending.value = true
  error.value = ''
  const failed = []
  const sent = []
  try {
    const file = await mediaFile(props.item, null, controller.signal)
    for (const entry of targets.value) {
      if (!current()) return
      try {
        const chat = entry.userId
          ? im.conversations.find(c => String(c.peerUserId) === String(entry.userId)) || await im.startConversation(entry.userId)
          : im.conversations.find(c => String(c.conversationId) === entry.id)
        if (!current()) return
        if (!chat || (chat.chatType === 'group' && chat.muted) || chat.federation?.archived) throw new Error('该聊天暂时无法发送')
        await deliver(file, chat)
        sent.push(String(chat.conversationId))
        selected.value.delete(entry.id)
      } catch (e) {
        const created = entry.userId && im.conversations.find(c => String(c.peerUserId) === String(entry.userId))
        const retry = created && chats.value.find(c => c.id === String(created.conversationId)) || entry
        if (selected.value.delete(entry.id)) selected.value.set(retry.id, retry)
        failed.push(retry)
        error.value = e.message || '发送失败，请重试'
      }
    }
    if (!current()) return
    if (sent.length && historyKey) {
      history.value = [...new Set([...sent, ...readHistory()])].slice(0, 10)
      try { localStorage.setItem(historyKey, JSON.stringify(history.value)) } catch { /* private browsing */ }
    }
    if (!failed.length) emit('sent', sent.length === 1 ? '已转发' : '已转发至 ' + sent.length + ' 个聊天')
    else {
      targets.value = failed
      if (sent.length) error.value = '已发送 ' + sent.length + ' 个聊天，仅重试上方未发送的聊天'
    }
  } catch (e) {
    error.value = e.message || '无法读取媒体，请重试'
  } finally {
    sending.value = false
  }
}
</script>

<style scoped>
.media-forward, .confirm {
  --paper: var(--card, #fff);
  --canvas: color-mix(in srgb, var(--bg, #eef1f7) 83%, var(--paper));
  box-sizing: border-box; position: fixed; inset: 0; margin: auto; padding: 0;
  border: none; color: var(--ink, #15171b); background: var(--canvas);
  font: 16px/1.4 var(--vx-font, sans-serif); overflow: hidden; overscroll-behavior: contain;
}
.media-forward { width: 100%; max-width: none; height: 100%; max-height: none; }
.media-forward::backdrop { background: #000; }
.media-forward *, .media-forward *::before { box-sizing: border-box; }
button, input {
  font: inherit; color: inherit; background: none; border: 0; padding: 0; min-width: 0;
  -webkit-tap-highlight-color: transparent;
}
button { cursor: pointer; touch-action: manipulation; }
button:disabled { opacity: .48; }
button:active:not(:disabled) { opacity: .65; }
button:focus-visible { outline: 2px solid var(--on); outline-offset: -2px; }
.picker {
  display: flex; flex-direction: column; max-width: 680px; margin: auto; height: 100%;
  padding: var(--vx-safe-top, env(safe-area-inset-top)) env(safe-area-inset-right) 0 env(safe-area-inset-left);
}
header { display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; height: 54px; flex: none; }
header strong { font-size: 18px; font-weight: 600; }
header button { padding: 0 16px; min-height: 44px; justify-self: start; }
header button:last-child { justify-self: end; }
.search {
  margin: 8px 16px 14px; border-radius: 12px; padding: 0 12px; background: var(--paper);
  display: flex; align-items: center; gap: 5px; height: 38px; flex: none; color: var(--sub);
}
.search:focus-within { box-shadow: 0 0 0 1.5px var(--on); }
.search input { width: 100%; height: 100%; outline: none; color: var(--ink); }
.search input::placeholder { color: var(--sub); }
.search.empty:not(:focus-within) { justify-content: center; }
.search.empty:not(:focus-within) input { width: 2.3em; }
.search.empty input::-webkit-search-cancel-button { display: none; }
main { display: flex; flex-direction: column; flex: 1; min-height: 0; overflow-y: auto; overscroll-behavior: contain; padding-bottom: var(--vx-safe-bottom, 0); }
h3 { font-size: 14px; font-weight: 600; margin: 0; padding: 14px 16px 10px; }
.strip { display: flex; min-width: 0; overflow-x: auto; overscroll-behavior-inline: contain; scrollbar-width: none; }
.strip button { flex: none; display: grid; place-items: center; position: relative; }
.recent { flex: none; }
.recent .strip { padding: 2px 8px 20px; gap: 8px; }
.recent button { width: 76px; gap: 6px; font-size: 13px; color: var(--sub); }
.name { display: block; min-width: 0; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.chats { background: var(--paper); flex: none; }
.chats:last-child { flex: 1 0 auto; }
.chat {
  display: flex; align-items: center; width: 100%; text-align: left; gap: 12px;
  min-height: 58px; padding: 8px 16px; font-size: 16px;
}
.chat:active:not(:disabled), .chat[aria-pressed=true] { background: var(--btn); }
.chat small { color: var(--sub); flex: none; font-size: 13px; }
.chat .hint { margin-left: auto; }
i { display: grid; place-items: center; flex: none; width: 21px; height: 21px; border-radius: 50%; border: 1.5px solid var(--sub); }
[aria-pressed=true] i { background: var(--solid); color: var(--solidT); border: none; }
.recent i { position: absolute; top: 38px; right: 8px; box-shadow: 0 0 0 2px var(--canvas); }
.media-forward :deep(.group-avatar), .media-forward :deep(.app-avatar) { border-radius: 50%; flex: none; overflow: hidden; }
.empty-text { text-align: center; margin: 40px 0; color: var(--sub); }
footer {
  display: flex; align-items: center; justify-content: space-between; gap: 10px;
  padding: 8px 16px calc(8px + var(--vx-safe-bottom, 0px)); border-top: 1px solid var(--line); background: var(--paper);
}
footer .strip button { width: 44px; height: 44px; }
.primary { background: var(--solid); color: var(--solidT); border-radius: 12px; padding: 0 15px; min-height: 44px; flex: none; font-weight: 600; }
.confirm { width: min(310px, 88%); background: var(--paper); border-radius: 20px; max-height: 92%; overflow-y: auto; }
.confirm::backdrop { background: #0007; }
.confirm > div { padding: 20px; }
.targets { max-height: 23dvh; overflow-y: auto; margin: 10px 0; }
.targets > div, .buttons { display: flex; align-items: center; gap: 10px; }
.targets > div { padding: 4px 0; }
.preview { display: grid; place-items: center; background: var(--fill); border-radius: 10px; overflow: hidden; margin: 12px 0 16px; }
.preview > * { width: 100%; height: min(155px, 24dvh); object-fit: contain; }
.confirm p { font-size: 14px; color: var(--err); }
.buttons button { flex: 1; min-height: 44px; white-space: nowrap; }
.buttons button:first-child { background: var(--fill); border-radius: 12px; }
</style>
