<template>
  <div class="cloud-home">
    <div class="home-column">
      <section class="welcome" aria-labelledby="home-title">
        <span class="today"><CloudGlyph name="calendar" :size="20" />{{ date }}</span>
        <h1 id="home-title">{{ auth.isLoggedIn ? greeting + '，' + auth.displayName : '欢迎来到云门户' }}<span>！</span></h1>
        <template v-if="auth.isLoggedIn">
          <p class="summary">
            <router-link to="/chat">你有 <b>{{ im.unreadTotal || 0 }}</b> 条未读消息</router-link><span>，</span><wbr>
            <router-link to="/progress">{{ flowError ? '查看投递进度' : '' }}<template v-if="!flowError"><b>{{ tasks.length }}</b> 项投递待跟进</template></router-link>
          </p>
          <router-link to="/chat" class="primary"><AppIcon name="message" :size="18" />查看消息<AppIcon name="arrow-right" :size="16" /></router-link>
        </template>
        <template v-else>
          <p class="summary">聊聊近况，分享日常。</p>
          <div class="guest">
            <router-link class="primary" to="/login">登录云门户<AppIcon name="arrow-right" :size="16" /></router-link>
            <router-link to="/register">创建账号</router-link>
          </div>
        </template>
      </section>

      <section id="services" class="panel services">
        <div class="hd">
          <h2 id="home-services"><CloudGlyph name="star" :size="32" /><span>常用服务</span></h2>
          <button type="button" @click="$emit('edit')"><CloudGlyph name="pencil" :size="18" />编辑</button>
        </div>
        <nav aria-label="常用服务" :class="{ 'is-full': shortcuts.length > 5 }">
          <router-link v-for="item in shortcuts" :key="item.path" :to="item.path">
            <CloudGlyph class="tile" :name="item.name || item.icon" :size="62" />
            {{ item.path === '/game' ? '游戏中心' : item.title }}
          </router-link>
          <button type="button" @click="$emit('more', $event.currentTarget)">
            <CloudGlyph class="tile" name="grid" :size="62" />全部服务
          </button>
        </nav>
      </section>

      <section class="panel reads">
        <div class="hd">
          <h2><CloudGlyph name="forum" :size="32" /><span>论坛精选</span></h2>
          <router-link to="/forum">进入论坛<AppIcon name="chevron-right" :size="15" /></router-link>
        </div>
        <button v-if="postError" class="empty" @click="$emit('retry-posts')">论坛暂时无法加载，重新加载</button>
        <p v-else-if="!featuredPosts.length" class="empty">{{ loadingPosts ? '加载中…' : '还没有精选帖子' }}</p>
        <router-link v-for="post in featuredPosts" :key="post.postId" class="item" :to="'/forum/' + post.postId">
          <img v-if="post.cover" class="cover" :src="post.cover" alt="" loading="lazy">
          <span v-else class="cover fallback"><CloudGlyph name="forum" :size="36" /></span>
          <div class="copy">
            <strong>{{ post.title }}</strong>
            <small class="author">
              <AppAvatar :name="post.name" :src="post.avatar" :size="22" />
              <span>{{ post.name }}</span>
              <time v-if="post.time">·　{{ post.time }}</time>
            </small>
          </div>
          <small class="stats"><CloudGlyph name="heart" :size="18" />{{ post.likeCount || 0 }}<CloudGlyph name="chat" :size="18" />{{ post.commentCount || 0 }}</small>
        </router-link>
      </section>
    </div>

    <div class="home-column">
      <section v-if="auth.isLoggedIn" class="panel messages">
        <div class="hd">
          <h2><CloudGlyph name="chat" :size="32" /><span>最近消息</span></h2>
          <router-link to="/chat">全部<AppIcon name="chevron-right" :size="15" /></router-link>
        </div>
        <button v-if="im.conversationError" class="empty" @click="loadConversations">会话加载失败，重新加载</button>
        <router-link v-else-if="!chats.length" class="empty" to="/chat">{{ im.loadingConversations ? '会话同步中…' : '暂无消息，去聊天' }}</router-link>
        <router-link v-for="chat in chats" :key="chat.conversationId" class="item" :to="chat.to">
          <AppAvatar :name="chat.name" :src="chat.groupAvatar || chat.peerAvatar" :size="43" />
          <div class="copy"><strong>{{ chat.name }}</strong><small>{{ chat.preview }}</small></div>
          <div class="info">
            <time>{{ chat.time }}</time>
            <b v-if="chat.unreadCount" :class="{ muted: chat.notifyMuted }">{{ chat.unreadCount > 99 ? '99+' : chat.unreadCount }}</b>
          </div>
        </router-link>
      </section>

      <section v-if="tasks.length || session || flowError" class="panel actions">
        <div class="hd">
          <h2 id="home-continue"><CloudGlyph name="clock" :size="31" /><span>{{ tasks.length ? '待处理' : '继续上次' }}</span></h2>
          <button v-if="tasks.length > 2" @click="expanded = !expanded">{{ expanded ? '收起' : '全部待办' }}</button>
        </div>
        <button v-if="flowError" class="empty" @click="$emit('retry-flows')">进度加载失败，点击重试</button>
        <router-link v-for="task in expanded ? tasks : tasks.slice(0, 2)" :key="task.key" class="item" :to="task.to">
          <CloudGlyph name="book" :size="28" /><div class="copy"><strong>{{ task.title }}</strong><small>{{ task.sub }}</small></div>
          <span class="action">{{ task.cta }}<AppIcon name="chevron-right" :size="15" /></span>
        </router-link>
        <router-link v-if="session" class="item" :to="{ name: 'AiAssistant', query: { sessionId: String(session.id) } }">
          <CloudGlyph name="ai" :size="28" /><div class="copy"><strong>智能助手</strong><small>{{ session.sessionName || '未命名会话' }}</small></div>
          <span class="action">继续<AppIcon name="chevron-right" :size="15" /></span>
        </router-link>
      </section>
      <CloudMusic />
      <section class="panel jobs">
        <div class="hd">
          <h2 id="home-jobs"><CloudGlyph name="jobs" :size="32" /><span>近期机会</span></h2>
          <router-link to="/jobs">全部职位<AppIcon name="chevron-right" :size="15" /></router-link>
        </div>
        <button v-if="error" class="empty" @click="$emit('retry')">职位暂时无法加载，重新加载</button>
        <p v-else-if="!positions.length" class="empty">{{ loading ? '加载中…' : '暂无开放职位' }}</p>
        <router-link v-for="job in positions" :key="job.id" :data-job-id="job.id" class="item" :to="'/job/' + job.id">
          <div class="copy">
            <strong>{{ job.name }}</strong>
            <small>{{ [job.city, job.company, job.minWorkYears ? job.minWorkYears + ' 年以上' : '经验不限'].filter(Boolean).join(' · ') }}</small>
          </div>
          <b>{{ job.salaryRange }}</b>
        </router-link>
      </section>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { isFederatedDirectConversation } from '@/screen/entities/im/federation'
import { mediaPreviewText } from '@/screen/entities/im/media'
import { groupPreviewText } from '@/screen/entities/im/mentions'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { imageVariant } from '@/utils/imageVariant'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import CloudGlyph from '@/screen/widgets/CloudGlyph.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import CloudMusic from './CloudMusic.vue'

const props = defineProps({
  date: String, greeting: String, positions: Array, loading: Boolean, error: String, session: Object,
  shortcuts: Array, posts: Array, loadingPosts: Boolean, postError: Boolean, tasks: Array,
  flowError: Boolean
})
defineEmits(['edit', 'more', 'retry', 'retry-posts', 'retry-flows'])
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const expanded = ref(false)

function shortTime(value) {
  if (!value) return ''
  const date = new Date(String(value).replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return ''
  return date.toDateString() === new Date().toDateString()
    ? date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })
    : date.toLocaleDateString('zh-CN', { month: 'numeric', day: 'numeric' })
}

const featuredPosts = computed(() => props.posts.map(post => {
  const raw = post.attachments?.find(a => a.kind === 'image' && a.url)?.url
  const cover = raw ? resolveMediaUrl(raw) : ''
  return {
    ...post,
    name: remarks.displayNameOf(post.userId ?? post.authorId, post.nickName || post.authorNickName || post.userName || '站友'),
    time: shortTime(post.createTime),
    cover: cover && (imageVariant(cover, 's') || cover)
  }
}))

function loadConversations() {
  if (auth.isLoggedIn && !im.loadingConversations) im.loadConversations().catch(() => {})
}
watch(() => auth.token, loadConversations, { immediate: true })

const chats = computed(() => im.orderedConversations.slice(0, 3).map(item => {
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
  return { ...item, name, preview, time: shortTime(item.lastMessageTime), to: { path: '/chat', query } }
}))
</script>

<style scoped src="./cloud-dashboard.css"></style>
