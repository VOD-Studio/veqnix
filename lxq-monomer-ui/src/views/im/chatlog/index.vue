<template>
  <div class="app-container im-chatlog">
    <!-- 复合搜索：账号/昵称 -->
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="用户">
        <el-input v-model="queryParams.keyword" placeholder="用户名/昵称" clearable style="width: 220px"
                  @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <!-- 用户卡片 -->
    <el-row :gutter="16" v-loading="loading" class="admin-sliding-card-list" v-sliding-highlight="{ items: '.user-card' }">
      <el-col v-for="u in userList" :key="u.userId" :xs="24" :sm="12" :md="8" :lg="6">
        <div class="user-card" role="button" tabindex="0" :style="{ '--card-accent': accentOf(u.userId) }"
             @click="openUserDetail(u)" @keydown.enter.prevent="openUserDetail(u)"
             @keydown.space.prevent @keyup.space.prevent="openUserDetail(u)">
          <div class="card-strip"></div>
          <div class="card-head">
            <img v-if="avatarOf(u)" :src="avatarOf(u)" class="avatar-img" alt="" @error="onAvatarError($event, u)" />
            <div v-else class="avatar-fallback">{{ (u.nickName || u.userName || '?').slice(0, 1) }}</div>
            <div class="title">
              <div class="nick">{{ u.nickName }}</div>
              <div class="uid">{{ u.userName }} · 编号 {{ u.userId }}</div>
            </div>
            <el-tooltip :content="u.online ? '当前在线' : '离线'" placement="top">
              <div class="active-dot" :class="{ online: u.online }"></div>
            </el-tooltip>
          </div>
          <div class="card-stats">
            <div class="stat">
              <span class="num c1">{{ u.conversationCount }}</span>
              <span class="label">聊天对象</span>
            </div>
            <div class="stat">
              <span class="num c2">{{ u.messageCount }}</span>
              <span class="label">发送消息</span>
            </div>
            <div class="stat">
              <span class="num c3">{{ formatCount(u.messageCount + u.conversationCount) }}</span>
              <span class="label">活跃度</span>
            </div>
          </div>
          <div class="active-time">
            <el-icon><Clock /></el-icon>
            {{ u.lastActiveTime ? '最后活跃 ' + parseTime(u.lastActiveTime, '{m}-{d} {h}:{i}') : '从未聊天' }}
          </div>
        </div>
      </el-col>
      <el-empty v-if="!loading && !userList.length" description="暂无用户" style="width:100%" />
    </el-row>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <!-- 用户聊天详情抽屉：会话列表 <-> 对话气泡 两级；群聊审计已拆分至 im/grouplog 独立菜单 -->
    <el-drawer v-model="drawerVisible" :direction="isMobile ? 'btt' : 'rtl'"
               :size="isMobile ? '100%' : '680px'" class="chat-log-drawer">
      <template #header>
        <!-- 会话列表头 -->
        <div v-if="viewMode === 'convs'" class="drawer-head">
          <img v-if="avatarOf(currentUser)" :src="avatarOf(currentUser)" class="head-avatar" alt="" />
          <div v-else class="head-avatar head-fallback">{{ (currentUser.nickName || '?').slice(0, 1) }}</div>
          <div class="head-info">
            <div class="head-title">{{ currentUser.nickName }} 的聊天</div>
            <div class="head-sub">{{ currentUser.userName }} · 共 {{ convTotal }} 个会话</div>
          </div>
        </div>
        <!-- 对话头 -->
        <div v-else class="drawer-head">
          <el-button link icon="ArrowLeft" class="back-btn" @click="viewMode = 'convs'">返回</el-button>
          <div class="head-info">
            <div class="head-title">与 {{ peer.nickName }} 的对话</div>
            <div class="head-sub">共 {{ currentConv.messageCount }} 条消息 · 右侧为 {{ currentUser.nickName }}</div>
          </div>
        </div>
      </template>

      <!-- 面板一：该用户的会话列表 -->
      <div v-if="viewMode === 'convs'" class="conv-list" v-loading="convLoading"
           v-sliding-highlight="{ items: '.conv-item' }">
        <div v-for="row in convList" :key="row.conversationId" class="conv-item" role="button" tabindex="0"
             @click="openConversation(row)" @keydown.enter.prevent="openConversation(row)"
             @keydown.space.prevent @keyup.space.prevent="openConversation(row)">
          <img v-if="avatarOf(peerOf(row))" :src="avatarOf(peerOf(row))" class="conv-avatar" alt="" />
          <div v-else class="conv-avatar conv-fallback" :style="{ '--card-accent': accentOf(peerOf(row).userId) }">
            {{ (peerOf(row).nickName || '?').slice(0, 1) }}
          </div>
          <div class="conv-main">
            <div class="conv-top">
              <span class="peer-name">{{ peerOf(row).nickName }}</span>
              <span class="conv-time">{{ parseTime(row.lastMessageTime, '{m}-{d} {h}:{i}') || '—' }}</span>
            </div>
            <div class="conv-bottom">
              <span class="conv-preview">{{ row.lastMessageContent || '暂无消息' }}</span>
              <span class="conv-count">{{ row.messageCount }} 条</span>
            </div>
          </div>
        </div>
        <div v-if="convHasMore" class="load-more">
          <el-button link type="primary" :loading="convLoading" @click="loadMoreConvs">加载更多会话</el-button>
        </div>
        <el-empty v-if="!convLoading && !convList.length" description="该用户暂无聊天会话" />
      </div>

      <!-- 面板二：对话气泡 -->
      <div v-else ref="chatBodyRef" class="chat-body chat-scope" v-loading="msgLoading">
        <div v-if="msgHasMore" class="load-earlier">
          <el-button link type="primary" :loading="msgLoading" @click="loadEarlier">加载更早消息</el-button>
        </div>
        <div v-else-if="msgList.length > 0" class="no-more">没有更早的消息了</div>

        <el-empty v-if="!msgLoading && msgList.length === 0" description="暂无消息" />

        <template v-for="msg in renderList" :key="msg.msgId">
          <div v-if="msg.divider" class="time-divider"><span>{{ msg.dividerText }}</span></div>
          <div class="msg-row" :class="msg.senderId === currentUser.userId ? 'right' : 'left'">
            <el-avatar :size="34" :src="avatarOf(senderOf(msg))">
              <span class="avatar-initial">{{ (senderOf(msg).nickName || '?').slice(0, 1) }}</span>
            </el-avatar>
            <div class="msg-main">
              <div class="msg-name">{{ msg.senderNickName }} · {{ parseTime(msg.sendTime, '{m}-{d} {h}:{i}') }}</div>
              <div class="msg-bubble">
                <!-- 1 文字 -->
                <span v-if="msg.msgType === 1" class="msg-text">{{ msg.content }}</span>
                <!-- 2 图片 -->
                <el-image v-else-if="msg.msgType === 2 && parseMedia(msg.content).url"
                          :src="adminPreview(parseMedia(msg.content).url)" loading="lazy"
                          :preview-src-list="[adminOriginal(parseMedia(msg.content).url)]" preview-teleported fit="cover"
                          hide-on-click-modal class="msg-image" />
                <!-- 3 语音 -->
                <div v-else-if="msg.msgType === 3 && mediaUrl(msg.content)" class="msg-voice">
                  <span class="voice-duration">{{ mediaDuration(msg.content) }}″</span>
                  <audio controls preload="none" :src="mediaUrl(msg.content)" />
                </div>
                <!-- 6 视频 -->
                <VideoPlayer v-else-if="msg.msgType === 6 && mediaUrl(msg.content)" class="msg-video"
                       :src="mediaUrl(msg.content)" />
                <!-- 4 已撤回 -->
                <span v-else-if="msg.msgType === 4" class="msg-text muted">[已撤回]</span>
                <!-- 5 引用回复 -->
                <span v-else-if="msg.msgType === 5 && quoteOf(msg.content)" class="msg-text">
                  <em class="msg-quote">「{{ quoteOf(msg.content).quoteSender }}：{{ quoteOf(msg.content).quoteText }}」</em>{{ quoteOf(msg.content).text }}
                </span>
                <!-- 7 游戏对局邀请卡片（系统消息） -->
                <span v-else-if="msg.msgType === 7" class="msg-text muted">[游戏邀请] {{ gameInviteOf(msg.content) }}</span>
                <!-- 8 拍一拍系统消息 -->
                <span v-else-if="msg.msgType === 8" class="msg-text muted">[拍一拍] {{ patOf(msg.content) }}</span>
                <span v-else-if="msg.msgType === 9" class="msg-text">{{ mediaPreviewText(msg.msgType, msg.content) }}</span>
                <!-- 兜底：内容异常 -->
                <span v-else class="msg-text muted">[不支持的消息]</span>
              </div>
            </div>
          </div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="ImChatlog">
import VideoPlayer from '@/screen/shared/ui/VideoPlayer.vue'
import { listUsers, listConversations, listMessages } from '@/api/im/chatlog'
import { adminAvatar, adminPreview, adminOriginal } from '@/utils/adminImage'
import { useDevice } from '@/composables/useDevice'
import { parseTime } from '@/utils/lxq'
import { mediaPreviewText } from '@/screen/entities/im/media'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const { isMobile } = useDevice()

const loading = ref(false)
const userList = ref([])
const total = ref(0)
const queryParams = reactive({ pageNum: 1, pageSize: 12, keyword: undefined })
const brokenAvatars = ref(new Set())

const drawerVisible = ref(false)
const viewMode = ref('convs') // convs=会话列表 chat=对话气泡
const currentUser = ref({})
const convLoading = ref(false)
const convList = ref([])
const convTotal = ref(0)
const convPageNum = ref(1)
const convHasMore = ref(false)
const currentConv = ref({})
const peer = ref({})
const msgLoading = ref(false)
const msgList = ref([])
const msgPageNum = ref(1)
const msgHasMore = ref(false)
const chatBodyRef = ref(null)

const CONV_PAGE_SIZE = 20
const MSG_PAGE_SIZE = 50
const baseAPI = import.meta.env.VITE_APP_BASE_API
const ACCENTS = ['var(--admin-accent)', 'var(--el-color-info)', 'var(--el-color-success)', 'var(--el-color-warning)']

onMounted(getList)

async function getList() {
  loading.value = true
  try {
    const res = await listUsers(queryParams)
    userList.value = res.data.records || []
    total.value = res.data.total || 0
  } finally {
    loading.value = false
  }
}

function handleQuery() {
  queryParams.pageNum = 1
  getList()
}

function resetQuery() {
  queryParams.keyword = undefined
  handleQuery()
}

/** 打开用户聊天详情：加载其会话列表 */
async function openUserDetail(u) {
  currentUser.value = u
  viewMode.value = 'convs'
  convList.value = []
  convPageNum.value = 1
  convHasMore.value = false
  drawerVisible.value = true
  await loadConvs()
}

async function loadConvs() {
  convLoading.value = true
  try {
    const res = await listConversations({
      userId: currentUser.value.userId,
      pageNum: convPageNum.value,
      pageSize: CONV_PAGE_SIZE
    })
    convList.value = convPageNum.value === 1 ? (res.data.records || []) : [...convList.value, ...(res.data.records || [])]
    convTotal.value = res.data.total || 0
    convHasMore.value = !!res.data.hasMore
  } finally {
    convLoading.value = false
  }
}

function loadMoreConvs() {
  convPageNum.value++
  loadConvs()
}

/** 会话行取对方信息（当前用户视角） */
function peerOf(row) {
  return row.userAId === currentUser.value.userId
    ? { userId: row.userBId, userName: row.userBUserName, nickName: row.userBNickName, avatar: row.userBAvatar }
    : { userId: row.userAId, userName: row.userAUserName, nickName: row.userANickName, avatar: row.userAAvatar }
}

/** 消息发送者展示信息：优先用当前会话双方资料，回退消息自带字段 */
function senderOf(msg) {
  if (msg.senderId === currentUser.value.userId) {
    return currentUser.value
  }
  if (msg.senderId === peer.value.userId) {
    return peer.value
  }
  return { userId: msg.senderId, nickName: msg.senderNickName, avatar: msg.senderAvatar }
}

/** 打开某个会话的对话气泡 */
function openConversation(row) {
  currentConv.value = row
  peer.value = peerOf(row)
  viewMode.value = 'chat'
  msgList.value = []
  msgPageNum.value = 1
  msgHasMore.value = false
  loadMessages(true)
}

async function loadMessages(scrollBottom) {
  msgLoading.value = true
  try {
    const res = await listMessages({
      conversationId: currentConv.value.conversationId,
      pageNum: msgPageNum.value,
      pageSize: MSG_PAGE_SIZE
    })
    // 后端按时间 DESC 返回（第1页为最新一页），反转后按时间正序渲染
    const records = (res.data.records || []).slice().reverse()
    if (msgPageNum.value === 1) {
      msgList.value = records
    } else {
      msgList.value = [...records, ...msgList.value]
    }
    msgHasMore.value = !!res.data.hasMore
    if (scrollBottom) {
      nextTick(() => scrollToBottom())
    }
  } finally {
    msgLoading.value = false
  }
}

async function loadEarlier() {
  const body = chatBodyRef.value
  const prevHeight = body ? body.scrollHeight : 0
  msgPageNum.value++
  await loadMessages(false)
  // 前插更早消息后保持视觉位置不跳动
  nextTick(() => {
    if (body) {
      body.scrollTop = body.scrollHeight - prevHeight + body.scrollTop
    }
  })
}

function scrollToBottom() {
  if (chatBodyRef.value) {
    chatBodyRef.value.scrollTop = chatBodyRef.value.scrollHeight
  }
}

function avatarOf(u) {
  if (!u || !u.avatar || brokenAvatars.value.has(u.userId)) return undefined
  return adminAvatar(u.avatar)
}

function onAvatarError(e, u) {
  brokenAvatars.value = new Set([...brokenAvatars.value, u.userId])
}

function accentOf(userId) {
  return ACCENTS[Number(userId || 0) % ACCENTS.length]
}

function formatCount(n) {
  n = Number(n || 0)
  if (n >= 10000) return (n / 10000).toFixed(1) + 'w'
  if (n >= 1000) return (n / 1000).toFixed(1) + 'k'
  return n
}

function parseMedia(content) {
  try {
    const media = JSON.parse(content)
    return media && typeof media === 'object' ? media : {}
  } catch (e) {
    return {}
  }
}

function mediaUrl(content) {
  const url = parseMedia(content).url
  return url ? baseAPI + url : ''
}

function mediaDuration(content) {
  const duration = parseMedia(content).duration
  return duration != null ? duration : '0'
}

// 引用消息（msgType=5）：content 为 {quoteId,quoteText,quoteSender,text}，异常返回 null
function quoteOf(content) {
  try {
    const data = JSON.parse(content)
    if (data && typeof data.text === 'string') {
      return { quoteText: String(data.quoteText || ''), quoteSender: String(data.quoteSender || ''), text: data.text }
    }
  } catch { /* 兜底走"不支持的消息" */ }
  return null
}

// 游戏邀请卡片（msgType=7）：content 为 {gameName,roomNo,status}
function gameInviteOf(content) {
  try {
    const data = JSON.parse(content)
    const labels = { PENDING: '待响应', ACCEPTED: '已接受', REJECTED: '已拒绝', CANCELED: '已取消', EXPIRED: '已过期' }
    return `${data.gameName || '对战'} · 房间 ${data.roomNo || ''} · ${labels[data.status] || data.status || ''}`
  } catch { return '' }
}

// 拍一拍（msgType=8）：content 为 {actorNickName,targetNickName,suffix}
function patOf(content) {
  try {
    const data = JSON.parse(content)
    return `${data.actorNickName || ''}拍了拍${data.targetNickName || ''}${data.suffix || ''}`
  } catch { return '' }
}

// 渲染列表：相邻消息间隔超过 10 分钟时插入时间分割线
const renderList = computed(() => {
  const list = []
  msgList.value.forEach((msg, index) => {
    const prev = index > 0 ? msgList.value[index - 1] : null
    let divider = false
    if (!prev) {
      divider = true
    } else {
      const gap = new Date(msg.sendTime).getTime() - new Date(prev.sendTime).getTime()
      divider = gap > 10 * 60 * 1000
    }
    list.push({ ...msg, divider, dividerText: divider ? parseTime(msg.sendTime, '{y}-{m}-{d} {h}:{i}') : '' })
  })
  return list
})
</script>

<style scoped lang="scss">
/* .chat-scope：抽屉 teleport 到 body 下，不继承 .im-chatlog 的变量，需独立挂一份 */
.im-chatlog,
.chat-scope {
  --im-bubble-left: var(--admin-surface);
  --im-bubble-right: var(--admin-selected);
  --im-bubble-border: var(--admin-divider);
  --im-bubble-text: var(--el-text-color-primary);
  --im-time-text: var(--el-text-color-secondary);
  --im-divider-bg: var(--el-fill-color-light);
}

/* ===== 用户卡片（风格对齐 AI 助手-用户总览） ===== */
.user-card {
  position: relative;
  margin-bottom: 16px;
  padding: 18px 18px 14px;
  border-radius: 14px;
  background: var(--el-bg-color, #fff);
  border: 1px solid var(--el-border-color-lighter, rgba(120, 130, 160, .12));
  cursor: pointer;
  overflow: hidden;
}

.card-strip {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 4px;
  background: linear-gradient(90deg, var(--card-accent, var(--admin-accent)), transparent 85%);
}

.card-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.avatar-img {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  object-fit: cover;
  border: 2px solid var(--el-bg-color, #fff);
  box-shadow: 0 0 0 2px var(--card-accent, var(--admin-accent)), 0 4px 10px rgba(60, 80, 140, .18);
}

.avatar-fallback {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  font-weight: 700;
  color: var(--portal-on-primary);
  background: var(--portal-primary);
  box-shadow: 0 4px 10px rgba(60, 80, 140, .18);
}

.title {
  min-width: 0;

  .nick {
    font-weight: 700;
    color: var(--el-text-color-primary, #2b3350);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .uid {
    font-size: 12px;
    color: var(--el-text-color-secondary, #98a2bd);
    margin-top: 2px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.active-dot {
  margin-left: auto;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: var(--el-text-color-placeholder);
  flex-shrink: 0;

  &.online {
    background: var(--el-color-success);
    box-shadow: 0 0 0 3px var(--el-color-success-light-9);
  }
}

.card-stats {
  display: flex;
  justify-content: space-between;
  padding: 10px 4px;
  margin-bottom: 10px;
  background: var(--el-fill-color-extra-light);
  border-radius: 10px;
}

.stat {
  text-align: center;
  flex: 1;

  .num {
    display: block;
    font-size: 18px;
    font-weight: 700;

    &.c1 { color: var(--admin-accent); }
    &.c2 { color: var(--el-color-success); }
    &.c3 { color: var(--el-color-warning); }
  }

  .label {
    font-size: 12px;
    color: var(--el-text-color-secondary, #98a2bd);
  }
}

.active-time {
  font-size: 12px;
  color: var(--el-text-color-secondary, #98a2bd);
  display: flex;
  align-items: center;
  gap: 5px;
}

/* ===== 抽屉头部 ===== */
.drawer-head {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  padding-right: 28px;
}

.head-avatar {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
}

.head-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  color: var(--portal-on-primary);
  background: var(--portal-primary);
}

.head-info {
  min-width: 0;

  .head-title {
    font-weight: 600;
    color: var(--el-text-color-primary);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .head-sub {
    font-size: 12px;
    color: var(--el-text-color-secondary);
    margin-top: 2px;
  }
}

.back-btn {
  flex-shrink: 0;
}

/* ===== 会话列表 ===== */
.conv-list {
  --sliding-highlight-background: var(--admin-hover);
  --sliding-highlight-radius: 10px;
  flex: 1;
  overflow-y: auto;
  padding: 4px 8px;
}

.conv-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 10px;
  border-radius: 10px;
  cursor: pointer;
  & + .conv-item {
    border-top: 1px solid var(--el-border-color-lighter);
    border-radius: 0 0 10px 10px;
  }
}

.conv-avatar {
  width: 42px;
  height: 42px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
}

.conv-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  color: var(--portal-on-primary);
  background: var(--portal-primary);
}

.conv-main {
  flex: 1;
  min-width: 0;
}

.conv-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;

  .peer-name {
    font-weight: 600;
    color: var(--el-text-color-primary);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .conv-time {
    font-size: 12px;
    color: var(--el-text-color-secondary);
    flex-shrink: 0;
  }
}

.conv-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 4px;

  .conv-preview {
    font-size: 13px;
    color: var(--el-text-color-secondary);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .conv-count {
    font-size: 12px;
    color: var(--el-text-color-secondary);
    flex-shrink: 0;
    background: var(--el-fill-color-light);
    border-radius: 8px;
    padding: 1px 8px;
  }
}

.load-more {
  text-align: center;
  padding: 10px 0;
}

/* ===== 对话气泡 ===== */
.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 12px 16px 20px;
}

.load-earlier,
.no-more {
  text-align: center;
  padding: 4px 0 12px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.time-divider {
  text-align: center;
  margin: 12px 0;

  span {
    display: inline-block;
    font-size: 12px;
    color: var(--im-time-text);
    background: var(--im-divider-bg);
    border-radius: 4px;
    padding: 2px 8px;
  }
}

.msg-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 14px;

  &.right {
    flex-direction: row-reverse;

    .msg-main {
      align-items: flex-end;
    }

    .msg-bubble {
      background: var(--im-bubble-right);
      border-radius: 8px 2px 8px 8px;
    }
  }

  .avatar-initial {
    color: var(--portal-on-primary);
  }

  .msg-main {
    display: flex;
    flex-direction: column;
    gap: 4px;
    max-width: 72%;
  }

  .msg-name {
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  .msg-bubble {
    background: var(--im-bubble-left);
    border: 1px solid var(--im-bubble-border);
    border-radius: 2px 8px 8px 8px;
    padding: 8px 12px;
    box-sizing: border-box;
    word-break: break-word;
  }

  .msg-text {
    font-size: 14px;
    line-height: 1.6;
    color: var(--im-bubble-text);
    white-space: pre-wrap;

    &.muted {
      color: var(--el-text-color-secondary);
    }
  }

  // 引用回复里的被引用片段
  .msg-quote {
    display: block;
    margin-bottom: 2px;
    font-size: 12px;
    font-style: normal;
    opacity: .68;
  }

  .msg-image {
    width: 180px;
    max-width: 100%;
    height: auto;
    max-height: 220px;
    border-radius: 6px;
    display: block;
  }

  .msg-video {
    display: block;
    width: 240px;
    max-width: 100%;
    max-height: 320px;
    background: #000;
    border-radius: 6px;
  }

  .msg-voice {
    display: flex;
    align-items: center;
    gap: 8px;

    .voice-duration {
      font-size: 12px;
      color: var(--el-text-color-secondary);
      white-space: nowrap;
    }

    audio {
      height: 32px;
      max-width: 220px;
    }
  }
}

@media (max-width: 991px) {
  .user-card {
    padding: 14px 14px 12px;
  }

  .msg-row .msg-main {
    max-width: 80%;
  }
}
</style>

<style lang="scss">
/* 抽屉壳 teleport 到 body，scoped 选不中，须用全局块（类名够具体，无泄漏风险） */
.chat-log-drawer .el-drawer__body {
  padding: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
</style>
