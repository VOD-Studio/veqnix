<template>
  <div class="app-container im-grouplog">
    <!-- 群聊审计独立页（2026-09-11 自聊天记录拆分）：群卡片 → 抽屉直看全部历史，不带入群水位 -->
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="群聊">
        <el-input v-model="queryParams.keyword" placeholder="群名称/群主昵称" clearable style="width: 220px"
                  @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <!-- 群聊卡片 -->
    <el-row :gutter="16" v-loading="loading" class="admin-sliding-card-list" v-sliding-highlight="{ items: '.user-card' }">
      <el-col v-for="g in groupList" :key="g.groupId" :xs="24" :sm="12" :md="8" :lg="6">
        <div class="user-card" role="button" tabindex="0" :style="{ '--card-accent': accentOf(g.groupId) }"
             @click="openGroupDetail(g)" @keydown.enter.prevent="openGroupDetail(g)"
             @keydown.space.prevent @keyup.space.prevent="openGroupDetail(g)">
          <div class="card-strip"></div>
          <div class="card-head">
            <GroupAvatar :name="g.groupName" :src="g.groupAvatar" :members="g.memberAvatarList"
                         :accent="accentOf(g.groupId)" :size="46" />
            <div class="title">
              <div class="nick">
                {{ g.groupName }}
                <el-tag v-if="g.status === '1'" type="danger" size="small" effect="plain" class="dissolved-tag">已解散</el-tag>
              </div>
              <div class="uid">群主 {{ g.ownerNickName }} · 编号 {{ g.groupId }}</div>
            </div>
          </div>
          <div class="card-stats">
            <div class="stat">
              <span class="num c1">{{ g.memberCount }}</span>
              <span class="label">成员</span>
            </div>
            <div class="stat">
              <span class="num c2">{{ g.messageCount }}</span>
              <span class="label">消息</span>
            </div>
            <div class="stat">
              <span class="num c3">{{ formatCount(g.messageCount + g.memberCount) }}</span>
              <span class="label">活跃度</span>
            </div>
          </div>
          <div class="active-time">
            <el-icon><Clock /></el-icon>
            {{ g.lastMessageTime ? '最后活跃 ' + parseTime(g.lastMessageTime, '{m}-{d} {h}:{i}') : '暂无消息' }}
          </div>
        </div>
      </el-col>
      <el-empty v-if="!loading && !groupList.length" description="暂无群聊" style="width:100%" />
    </el-row>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <!-- 群消息抽屉：直进气泡面板（管理员视角全量历史，解散群留痕可查） -->
    <el-drawer v-model="drawerVisible" :direction="isMobile ? 'btt' : 'rtl'"
               :size="isMobile ? '100%' : '680px'" class="chat-log-drawer">
      <template #header>
        <div class="drawer-head">
          <GroupAvatar :name="currentGroup.groupName" :src="currentGroup.groupAvatar"
                       :members="currentGroup.memberAvatarList" :accent="accentOf(currentGroup.groupId)" :size="40" />
          <div class="head-info">
            <div class="head-title">
              群「{{ currentGroup.groupName }}」的聊天记录
              <el-tag v-if="currentGroup.status === '1'" type="danger" size="small" effect="plain" class="dissolved-tag">已解散</el-tag>
            </div>
            <div class="head-sub">群主 {{ currentGroup.ownerNickName }} · 成员 {{ currentGroup.memberCount }} 人 · 共 {{ currentGroup.messageCount }} 条消息</div>
          </div>
        </div>
      </template>

      <div ref="chatBodyRef" class="chat-body chat-scope" v-loading="msgLoading">
        <div v-if="msgHasMore" class="load-earlier">
          <el-button link type="primary" :loading="msgLoading" @click="loadEarlier">加载更早消息</el-button>
        </div>
        <div v-else-if="msgList.length > 0" class="no-more">没有更早的消息了</div>

        <el-empty v-if="!msgLoading && msgList.length === 0" description="暂无消息" />

        <template v-for="msg in renderList" :key="msg.msgId">
          <div v-if="msg.divider" class="time-divider"><span>{{ msg.dividerText }}</span></div>
          <!-- 群聊视角无"右侧为某用户"语义，一律左对齐 -->
          <div class="msg-row left">
            <el-avatar :size="34" :src="senderAvatarOf(msg)">
              <span class="avatar-initial">{{ (senderOf(msg).senderNickName || '?').slice(0, 1) }}</span>
            </el-avatar>
            <div class="msg-main">
              <div class="msg-name">{{ msg.senderNickName }} · {{ parseTime(msg.sendTime, '{m}-{d} {h}:{i}') }}</div>
              <div class="msg-bubble">
                <!-- 1 文字（群聊 @提及 分段高亮） -->
                <template v-if="msg.msgType === 1 && mentionSegmentsOf(msg).length">
                  <template v-for="(seg, i) in mentionSegmentsOf(msg)" :key="i">
                    <span v-if="seg.mention" class="msg-mention">{{ seg.text }}</span>
                    <span v-else class="msg-text">{{ seg.text }}</span>
                  </template>
                </template>
                <span v-else-if="msg.msgType === 1" class="msg-text">{{ msg.content }}</span>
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
                <!-- 8 拍一拍系统消息（群聊无游戏邀请卡片，仅单聊） -->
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

<script setup name="ImGrouplog">
import VideoPlayer from '@/screen/shared/ui/VideoPlayer.vue'
import { listGroups, listGroupMessages } from '@/api/im/chatlog'
import { useDevice } from '@/composables/useDevice'
import { parseTime } from '@/utils/lxq'
import { adminAvatar, adminPreview, adminOriginal } from '@/utils/adminImage'
import { mediaPreviewText } from '@/screen/entities/im/media'
import GroupAvatar from './GroupAvatar.vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const { isMobile } = useDevice()

const loading = ref(false)
const groupList = ref([])
const total = ref(0)
const queryParams = reactive({ pageNum: 1, pageSize: 12, keyword: undefined })

const drawerVisible = ref(false)
const currentGroup = ref({})
const msgLoading = ref(false)
const msgList = ref([])
const msgPageNum = ref(1)
const msgHasMore = ref(false)
const chatBodyRef = ref(null)

const MSG_PAGE_SIZE = 50
const baseAPI = import.meta.env.VITE_APP_BASE_API
const ACCENTS = ['var(--admin-accent)', 'var(--el-color-info)', 'var(--el-color-success)', 'var(--el-color-warning)']

onMounted(getList)

async function getList() {
  loading.value = true
  try {
    const res = await listGroups(queryParams)
    groupList.value = res.data.records || []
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

/** 打开群聊聊天记录：直进气泡面板（管理员视角看全部历史，不带入群水位） */
function openGroupDetail(g) {
  currentGroup.value = g
  msgList.value = []
  msgPageNum.value = 1
  msgHasMore.value = false
  drawerVisible.value = true
  loadMessages(true)
}

async function loadMessages(scrollBottom) {
  msgLoading.value = true
  try {
    const res = await listGroupMessages({
      groupId: currentGroup.value.groupId,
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

/** 发送者展示信息：群消息自带 senderNickName/senderAvatar（管理员审计视角） */
function senderOf(msg) {
  return msg || {}
}

/** 发送者头像：历史绝对地址归一（与单聊审计页同策略），空值给 undefined 走 el-avatar 首字兜底 */
function senderAvatarOf(msg) {
  const url = msg?.senderAvatar ? String(msg.senderAvatar).trim() : ''
  return url ? adminAvatar(url) : undefined
}

function accentOf(groupId) {
  return ACCENTS[Number(groupId || 0) % ACCENTS.length]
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
// 拍一拍（msgType=8）：content 为 {actorNickName,targetNickName,suffix}
function patOf(content) {
  try {
    const data = JSON.parse(content)
    return `${data.actorNickName || ''}拍了拍${data.targetNickName || ''}${data.suffix || ''}`
  } catch { return '' }
}

function quoteOf(content) {
  try {
    const data = JSON.parse(content)
    if (data && typeof data.text === 'string') {
      return { quoteText: String(data.quoteText || ''), quoteSender: String(data.quoteSender || ''), text: data.text }
    }
  } catch { /* 兜底走"不支持的消息" */ }
  return null
}

// @提及分段：按 mentionList 快照把文字切成普通段与提及段（管理员视角统一主题蓝，不区分"提及我"）
function mentionSegmentsOf(msg) {
  const mentions = Array.isArray(msg.mentionList) ? msg.mentionList : []
  const text = String(msg.content || '')
  if (!mentions.length || !text) return []
  const ranges = []
  mentions.forEach((m) => {
    if (!m?.nickName) return
    const needle = '@' + m.nickName
    let idx = text.indexOf(needle)
    while (idx !== -1) {
      ranges.push({ start: idx, end: idx + needle.length })
      idx = text.indexOf(needle, idx + needle.length)
    }
  })
  if (!ranges.length) return []
  ranges.sort((a, b) => a.start - b.start || b.end - a.end)
  const segments = []
  let cursor = 0
  ranges.forEach((r) => {
    if (r.start < cursor) return
    if (r.start > cursor) segments.push({ text: text.slice(cursor, r.start) })
    segments.push({ text: text.slice(r.start, r.end), mention: true })
    cursor = r.end
  })
  if (cursor < text.length) segments.push({ text: text.slice(cursor) })
  return segments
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
/* 与单聊审计页同源的变量/卡片/气泡样式（抽屉 teleport 到 body，需独立挂一份） */
.im-grouplog,
.chat-scope {
  --im-bubble-left: var(--admin-surface);
  --im-bubble-right: var(--admin-selected);
  --im-bubble-border: var(--admin-divider);
  --im-bubble-text: var(--el-text-color-primary);
  --im-time-text: var(--el-text-color-secondary);
  --im-divider-bg: var(--el-fill-color-light);
}

/* ===== 群卡片（风格对齐单聊审计用户卡片） ===== */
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

.title { min-width: 0; flex: 1; }
.nick { overflow: hidden; color: var(--el-text-color-primary); font-size: 14px; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
.uid { overflow: hidden; margin-top: 3px; color: var(--el-text-color-secondary); font-size: 11px; text-overflow: ellipsis; white-space: nowrap; }
.dissolved-tag { margin-left: 6px; vertical-align: 2px; }

.card-stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  padding: 10px 0;
  border-top: 1px dashed var(--el-border-color-lighter, rgba(120, 130, 160, .18));
  border-bottom: 1px dashed var(--el-border-color-lighter, rgba(120, 130, 160, .18));

  .stat { text-align: center; }
  .num { display: block; font-family: var(--admin-mono); font-size: 19px; font-weight: 700; line-height: 1.25; }
  .num.c1 { color: var(--admin-accent); }
  .num.c2 { color: var(--el-color-info); }
  .num.c3 { color: var(--el-color-success); }
  .label { display: block; margin-top: 2px; color: var(--el-text-color-secondary); font-size: 11px; }
}

.active-time {
  display: flex;
  gap: 5px;
  align-items: center;
  margin-top: 10px;
  color: var(--el-text-color-secondary);
  font-size: 11px;
}

/* ===== 抽屉 ===== */
.drawer-head { display: flex; align-items: center; gap: 12px; }
.head-info { min-width: 0; flex: 1; }
.head-title { overflow: hidden; color: var(--el-text-color-primary); font-size: 15px; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
.head-sub { overflow: hidden; margin-top: 3px; color: var(--el-text-color-secondary); font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }

.chat-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
  height: 100%;
  padding: 16px 4px 8px;
  overflow-y: auto;
}

.load-earlier, .no-more { text-align: center; }
.no-more { color: var(--el-text-color-secondary); font-size: 11px; }
.time-divider { text-align: center; }
.time-divider span { padding: 2px 10px; color: var(--im-time-text); background: var(--im-divider-bg); border-radius: 999px; font-size: 11px; }

.msg-row { display: flex; gap: 10px; }
.msg-row.left { justify-content: flex-start; }
.msg-row.right { justify-content: flex-end; }
.msg-row.right .msg-main { align-items: flex-end; }
.msg-main { display: flex; min-width: 0; max-width: 78%; flex-direction: column; gap: 5px; }
.msg-name { color: var(--el-text-color-secondary); font-size: 11px; }
.msg-bubble { padding: 9px 12px; border-radius: 10px; background: var(--im-bubble-left); border: 1px solid var(--im-bubble-border); }
.msg-row.right .msg-bubble { background: var(--im-bubble-right); }
.msg-text { color: var(--im-bubble-text); font-size: 13px; line-height: 1.65; white-space: pre-wrap; word-break: break-word; }
.msg-mention { color: var(--el-color-primary); font-size: 13px; font-weight: 600; line-height: 1.65; white-space: pre-wrap; }
.msg-text.muted { color: var(--el-text-color-secondary); }
.msg-quote { display: block; margin-bottom: 4px; padding: 4px 8px; color: var(--el-text-color-secondary); background: var(--admin-hover); border-left: 2px solid var(--el-border-color); border-radius: 4px; font-size: 11px; font-style: normal; }
.msg-image { max-width: 200px; max-height: 200px; border-radius: 8px; overflow: hidden; }
.msg-video { display: block; max-width: 260px; max-height: 320px; background: #000; border-radius: 8px; }
.msg-voice { display: flex; align-items: center; gap: 10px; }
.msg-voice audio { height: 32px; }
.voice-duration { color: var(--el-text-color-secondary); font-size: 12px; }
.avatar-initial { font-size: 15px; }
</style>
