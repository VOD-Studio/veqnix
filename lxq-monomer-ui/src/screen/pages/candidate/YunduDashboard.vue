<template>
  <div class="yd-home">
    <section class="yd-hero" aria-labelledby="home-title">
      <div class="yd-hero__land" aria-hidden="true"></div>
      <div class="yd-hero__mist" aria-hidden="true"></div>
      <div :key="replay" class="yd-hero__water" :class="{ 'is-replay': replay }" aria-hidden="true"><i></i><i></i><i></i></div>
      <button v-if="!theme.ambientPaused && theme.decoration !== 'off' && reduce !== 'reduce'" class="yd-hero__cat" type="button" aria-label="白猫望舟，轻点泛起涟漪" @click="replay++"></button>
      <div class="yd-greeting">
        <h1 id="home-title" aria-label="云门户"></h1>
        <div class="yd-hello" v-if="auth.isLoggedIn">
          <router-link to="/me">
            <AppAvatar :name="auth.displayName" :src="auth.userInfo?.avatar || ''" :size="36" />
            <span>{{ greeting }}，{{ auth.displayName || '朋友' }}</span>
          </router-link>
          <router-link :to="unreadTo">
            <template v-if="im.unreadTotal"><b>{{ im.unreadTotal }}</b> 条未读消息</template>
            <template v-else>查看会话</template>
            <AppIcon name="chevron-right" :size="16" />
          </router-link>
        </div>
        <div v-else class="yd-hello yd-guest">
          <router-link to="/login">{{ greeting }}，欢迎来访</router-link>
          <router-link to="/login">登录云门户 <AppIcon name="chevron-right" :size="16" /></router-link>
        </div>
        <nav class="yd-quick" aria-label="常用服务" id="services">
          <router-link v-for="path in selected" :key="path" :to="path">
            <AppAvatar v-if="path === '/me' && auth.isLoggedIn" :name="auth.displayName" :src="auth.userInfo?.avatar || ''" :size="40" />
            <YunduArt v-else :mark="catalog[path].mark" />
            <span>{{ catalog[path].title }}</span>
          </router-link>
          <button type="button" aria-label="编辑常用服务" @click="openEditor"><AppIcon name="sliders" :size="18" /><span>编辑</span></button>
        </nav>
      </div>
    </section>
    <div class="yd-stream">
      <section class="yd-reads">
        <header>
          <h2>论坛精选</h2>
          <router-link to="/forum?compose=1" class="yd-write"><AppIcon name="feather" :size="17" />发新帖</router-link>
          <router-link to="/forum">全部 <AppIcon name="arrow-right" :size="16" /></router-link>
        </header>
        <button v-if="postError" class="yd-quiet" @click="loadPosts">论坛暂时无法加载，点此重试</button>
        <router-link v-else-if="!posts.length" class="yd-quiet" to="/forum">
          <YunduArt scene="willow" /><span>{{ loading ? '正在读取帖子…' : '到论坛看看大家在聊什么' }}</span>
        </router-link>
        <router-link v-for="(post, n) in posts" :key="post.postId" class="yd-read" :to="'/forum/' + post.postId">
          <img v-if="post.cover" :src="post.cover" alt="" loading="lazy" @error="post.cover = ''">
          <YunduArt v-else :scene="['willow','plum','tea'][n]" />
          <div><strong>{{ post.title }}</strong>
            <small><AppAvatar :name="post.name" :src="post.avatar || post.authorAvatar || ''" :size="24" />
              <span>{{ post.name }}</span><time>{{ shortTime(post.createTime) }}</time>
            </small>
          </div>
          <span class="yd-stats"><AppIcon name="heart" :size="16" />{{ post.likeCount || 0 }}<AppIcon name="message" :size="16" />{{ post.commentCount || 0 }}</span>
        </router-link>
      </section>
      <section class="yd-inbox">
        <header><h2>最近消息</h2><router-link to="/chat">全部 <AppIcon name="arrow-right" :size="16" /></router-link></header>
        <button v-if="auth.isLoggedIn && im.conversationError" class="yd-quiet" @click="loadConversations">消息暂时无法加载，点此重试</button>
        <router-link v-else-if="!chats.length" to="/chat" class="yd-quiet"><YunduArt scene="boats" />
          <span>{{ !auth.isLoggedIn ? '登录后查看好友消息' : im.loadingConversations ? '正在同步会话…' : '和朋友打个招呼' }}</span>
        </router-link>
        <router-link v-for="item in chats" :key="item.conversationId" class="yd-thread" :to="item.to">
          <GroupAvatar v-if="item.chatType === 'group' && !isFederatedDirectConversation(item)"
                       :name="item.name" :src="item.groupAvatar" :members="item.memberAvatarList" :size="46" />
          <AppAvatar v-else :name="item.name" :src="item.groupAvatar || item.peerAvatar || ''" :size="46" />
          <div><strong>{{ item.name }}</strong><small>{{ item.preview }}</small></div>
          <span><time>{{ shortTime(item.lastMessageTime) }}</time><b v-if="item.unreadCount" :class="{ muted:item.notifyMuted }">{{ item.unreadCount > 99 ? '99+' : item.unreadCount }}</b></span>
        </router-link>
      </section>
    </div>
    <nav class="yd-continue" aria-label="发现更多">
      <router-link :to="session ? { name:'AiAssistant', query:{sessionId:String(session.id)} } : '/assistant'">
        <YunduArt scene="books" /><div><strong>{{ session ? '继续问答' : '智能助手' }}</strong><small>{{ session?.sessionName || '向小云提问' }}</small></div><AppIcon name="arrow-right" />
      </router-link>
      <router-link to="/music"><YunduArt scene="guqin" /><div><strong>云音乐</strong><small>歌单与播放队列</small></div><AppIcon name="play" /></router-link>
      <router-link to="/game"><YunduArt scene="chess" /><div><strong>游戏中心</strong><small>约好友下盘五子棋</small></div><AppIcon name="gamepad" /></router-link>
    </nav>
    <AppModal v-model="editing" title="编辑常用服务" width="min(530px,94vw)">
      <div class="yd-editor">
        <p aria-live="polite">{{ draft.length === 4 ? '移除一个入口后即可换入其他服务' : '还可添加 ' + (4 - draft.length) + ' 项服务' }}</p>
        <div class="yd-picked">
          <div v-for="(path,index) in draft" :key="path">
            <button :aria-label="'移除' + catalog[path].title" @click="draft.splice(index,1)">
              <YunduArt :mark="catalog[path].mark" />{{ catalog[path].title }}<AppIcon name="close" :size="14" />
            </button>
            <div>
              <button v-if="index" :aria-label="'左移' + catalog[path].title" @click="move(index,-1)"><AppIcon name="chevron-left" :size="15" /></button>
              <button v-if="index < draft.length-1" :aria-label="'右移' + catalog[path].title" @click="move(index,1)"><AppIcon name="chevron-right" :size="15" /></button>
            </div>
          </div>
        </div>
        <div class="yd-available">
          <button v-for="path in available" :key="path" :disabled="draft.length === 4" @click="draft.push(path)">
            <YunduArt :mark="catalog[path].mark" />{{ catalog[path].title }}
          </button>
        </div>
        <div class="yd-save"><button @click="draft = [...defaults]">恢复默认</button><AppButton :disabled="draft.length !== 4" @click="save">保存</AppButton></div>
      </div>
    </AppModal>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useNow, usePreferredReducedMotion } from '@vueuse/core'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useThemeStore } from '@/screen/app/store/theme'
import { readStorage, writeStorage } from '@/screen/shared/theme/appearance'
import { fetchHotForumPosts } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { imageVariant } from '@/utils/imageVariant'
import { isFederatedDirectConversation } from '@/screen/entities/im/federation'
import { mediaPreviewText } from '@/screen/entities/im/media'
import { groupPreviewText } from '@/screen/entities/im/mentions'
import GroupAvatar from '@/screen/features/im/GroupAvatar.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

defineProps({ session: Object })
const theme = useThemeStore()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const now = useNow({ interval:60000 })
const reduce = usePreferredReducedMotion()
const replay = ref(0)
const greeting = computed(() => now.value.getHours() < 12 ? '上午好' : now.value.getHours() < 18 ? '下午好' : '晚上好')
const catalog = {
  '/music': { title:'云音乐', mark:'music' }, '/game': { title:'游戏中心', mark:'game' },
  '/subscribe': { title:'生活订阅', mark:'letter' }, '/assistant': { title:'智能助手', mark:'brush' },
  '/forum': { title:'论坛', mark:'talk' }, '/chat': { title:'消息', mark:'boat' },
  '/me': { title:'个人空间', mark:'cat' }, '/download': { title:'下载应用', mark:'download' },
  '/forum?compose=1': { title:'发新帖', mark:'scroll' }
}
const defaults = ['/music','/game','/subscribe','/assistant']
const selected = ref(defaults)
const editing = ref(false)
const draft = ref([])
const storageKey = computed(() => 'portal.yundu.shortcuts.' + (auth.userInfo?.userId || 'guest'))
const available = computed(() => Object.keys(catalog).filter(path => !draft.value.includes(path)))
watch(storageKey, key => {
  selected.value = defaults
  editing.value = false
  try {
    const items = JSON.parse(readStorage(key))
    if (Array.isArray(items) && items.length === 4 && new Set(items).size === 4 && items.every(path => Object.hasOwn(catalog, path))) selected.value = items
  } catch { /* Corrupt preferences fall back to the four defaults. */ }
}, { immediate:true })
function openEditor() {
  draft.value = [...selected.value]
  editing.value = true
}
function move(index, delta) {
  const items = draft.value
  items.splice(index + delta, 0, ...items.splice(index, 1))
}
function save() {
  if (draft.value.length !== 4) return
  selected.value = [...draft.value]
  writeStorage(storageKey.value, JSON.stringify(selected.value))
  editing.value = false
}
const posts = ref([])
const loading = ref(false)
const postError = ref(false)
async function loadPosts() {
  postError.value = false
  loading.value = true
  try {
    const data = await fetchHotForumPosts()
    posts.value = data.filter(p => !/求职|招聘|职位|投递|简历|面试|岗位/.test([p.boardName,p.title].join(''))).slice(0,3).map(post => {
      const raw = post.attachments?.find(a => a.kind === 'image' && a.url)?.url
      const url = raw && resolveMediaUrl(raw)
      return { ...post, cover: url && (imageVariant(url,'s') || url),
        name: remarks.displayNameOf(post.userId ?? post.authorId, post.nickName || post.authorNickName || post.userName || '站友') }
    })
  } catch { postError.value = true }
  finally { loading.value = false }
}
onMounted(loadPosts)
function shortTime(value) {
  if (!value) return ''
  const date = new Date(String(value).replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return ''
  return date.toDateString() === new Date().toDateString()
    ? date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })
    : date.toLocaleDateString('zh-CN', { month: 'numeric', day: 'numeric' })
}

function loadConversations() {
  if (auth.isLoggedIn && !im.loadingConversations) im.loadConversations().catch(() => {})
}
watch(() => auth.token, loadConversations, { immediate: true })

const chats = computed(() => !auth.isLoggedIn ? [] : im.orderedConversations.slice(0, 4).map(item => {
  const direct = isFederatedDirectConversation(item)
  const name = item.chatType !== 'group'
    ? remarks.peerNameOf(item)
    : direct && item.directPeerUserId ? remarks.displayNameOf(item.directPeerUserId, item.groupName) : item.groupName
  const query = item.groupId ? { groupId: String(item.groupId) } : { conversationId: String(item.conversationId) }
  let preview = mediaPreviewText(item.lastMessageType, item.lastMessageContent || '暂无消息')
  if (item.chatType === 'group' && !direct) {
    preview = groupPreviewText(preview, item.lastMessageType, item.lastMessageMentionList, im.groupMembers[item.groupId], remarks)
    if (item.lastMessageContent && ![4, 8, 12].includes(Number(item.lastMessageType))) {
      const sender = im.groupDisplayName(item.groupId, item.lastSenderId, item.lastSenderNickName)
      if (sender) preview = sender + '：' + preview
    }
  }
  return { ...item, name: name || item.peerNickName || item.peerUserName || item.groupName || '会话', preview, to: { path: '/chat', query } }
}))
const unreadTo = computed(() => {
  const item = auth.isLoggedIn && im.orderedConversations.find(c => c.unreadCount)
  if (!item) return '/chat'
  return { path: '/chat', query: item.groupId ? { groupId: String(item.groupId) } : { conversationId: String(item.conversationId) } }
})
</script>
