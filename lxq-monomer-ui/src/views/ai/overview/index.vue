<template>
  <div class="app-container ai-overview">
    <!-- 搜索 -->
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="用户名">
        <el-input v-model="queryParams.userName" placeholder="用户名/昵称" clearable
                  style="width: 200px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="用户ID">
        <el-input v-model="queryParams.userId" placeholder="用户ID" clearable
                  style="width: 140px" @keyup.enter="handleQuery" />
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
              <div class="nick">{{ u.nickName || u.userName }}</div>
              <div class="uid">编号 {{ u.userId }}</div>
            </div>
            <div class="active-dot" :class="{ online: isActive(u) }" :title="isActive(u) ? '近期活跃' : '不活跃'"></div>
          </div>
          <div class="card-stats">
            <div class="stat">
              <span class="num c1">{{ u.sessionCount }}</span>
              <span class="label">会话数</span>
            </div>
            <div class="stat">
              <span class="num c2">{{ u.callCount }}</span>
              <span class="label">调用次数</span>
            </div>
            <div class="stat">
              <span class="num c3">{{ formatTokens(u.totalTokens) }}</span>
              <span class="label">词元数</span>
            </div>
          </div>
          <div class="active-time">
            <el-icon><Clock /></el-icon>
            {{ u.lastActiveTime ? parseTime(u.lastActiveTime) : '从未使用' }}
          </div>
        </div>
      </el-col>
      <el-empty v-if="!loading && !userList.length" description="暂无数据" style="width:100%" />
    </el-row>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <!-- 用户会话抽屉 -->
    <el-drawer v-model="drawerVisible" :title="`${currentUser.nickName || currentUser.userName} 的会话`"
               :direction="isMobile ? 'btt' : 'rtl'" :size="isMobile ? '84dvh' : 'min(600px, 92%)'">
      <el-menu class="session-menu admin-sliding-menu" v-sliding-highlight="adminMenuHighlight">
        <el-menu-item v-for="s in userSessions" :key="s.id" :index="String(s.id)" @click="openSessionMessages(s)">
          <span class="s-name">{{ s.sessionName }}</span>
          <span v-if="s.delFlag === '2'" class="s-deleted">用户已移除</span>
          <span class="s-time">{{ parseTime(s.updateTime) }}</span>
        </el-menu-item>
      </el-menu>
      <el-empty v-if="!userSessions.length" description="该用户暂无会话" />
    </el-drawer>

    <!-- 会话消息对话框（只读回放：会话名 + 消息数，聊天式时间线） -->
    <el-dialog v-model="msgVisible" width="min(880px, 94%)" top="5vh"
               class="msg-dialog" destroy-on-close>
      <template #header>
        <div class="dialog-head">
          <div class="dialog-head__main">
            <span class="dialog-head__name">{{ currentSession.sessionName || '对话记录' }}</span>
            <span class="dialog-head__sub">
              {{ currentUser.nickName || currentUser.userName }} · {{ sessionMessages.length }} 条消息 · 只读回放
              <template v-if="currentSession.delFlag === '2'"> · 用户已移除</template>
            </span>
          </div>
          <span class="dialog-head__badge">
            <svg viewBox="0 0 24 24" width="15" height="15" fill="none">
              <rect x="4" y="8" width="16" height="11" rx="3.5" fill="currentColor" opacity=".9"/>
              <path d="M12 8V4.5" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
              <circle cx="12" cy="3.2" r="1.7" fill="currentColor"/>
            </svg>
          </span>
        </div>
      </template>
      <div v-loading="msgLoading" class="msg-panel">
        <transition-group name="msg">
          <div v-for="m in sessionMessages" :key="m.id" class="msg" :class="m.role">
            <div v-if="m.role !== 'user'" class="avatar ai-avatar">
              <svg viewBox="0 0 24 24" width="18" height="18" fill="none">
                <rect x="4" y="8" width="16" height="11" rx="3.5" fill="var(--badge-foreground, #fff)" opacity=".95"/>
                <path d="M12 8V4.5" stroke="var(--badge-foreground, #fff)" stroke-width="2" stroke-linecap="round"/>
                <circle cx="12" cy="3.2" r="1.7" fill="var(--badge-foreground, #fff)"/>
                <circle cx="9" cy="12.5" r="1.5" fill="var(--badge-detail, #6a5cff)"/>
                <circle cx="15" cy="12.5" r="1.5" fill="var(--badge-detail, #6a5cff)"/>
                <path d="M9.2 16h5.6" stroke="var(--badge-detail, #6a5cff)" stroke-width="1.6" stroke-linecap="round"/>
                <path d="M2 11.5v4M22 11.5v4" stroke="var(--badge-foreground, #fff)" stroke-width="2" stroke-linecap="round"/>
              </svg>
            </div>
            <img v-else-if="avatarOf(currentUser)" :src="avatarOf(currentUser)" class="avatar user-avatar-img" alt="" />
            <div v-else class="avatar user-fallback">{{ (currentUser.nickName || currentUser.userName || '?').slice(0, 1) }}</div>
            <div class="bubble-wrap">
              <div v-if="m.content || m.role === 'user'" class="bubble" :class="m.role === 'user' ? 'user-bubble' : 'ai-bubble'">
                <template v-if="m.role === 'user'">
                  <AttachmentStrip v-if="m.attachments && m.attachments.length" :attachments="m.attachments" />
                  <div class="plain-text">{{ m.content }}</div>
                </template>
                <MarkdownContent v-else :content="m.content" />
              </div>
              <!-- Agent 两阶段操作卡片（只读回放：含等待确认/已执行/取消/超时/失败） -->
              <AgentActionCard v-if="m.action" :action="m.action" />
              <div v-if="m.content || m.role === 'user'" class="meta">
                {{ parseTime(m.createTime) }}<span v-if="m.tokenUsage"> · {{ formatTokens(m.tokenUsage) }} 个词元</span>
              </div>
            </div>
          </div>
        </transition-group>
        <el-empty v-if="!msgLoading && !sessionMessages.length" description="暂无消息" />
      </div>
    </el-dialog>
  </div>
</template>

<script setup name="AiOverview">
import { listUserOverview, listSessionsOfUser, listSessionMessages, listSessionActions } from '@/api/ai/overview'
import MarkdownContent from '../components/MarkdownContent.vue'
import AgentActionCard from '../components/AgentActionCard.vue'
import AttachmentStrip from '../chat/AttachmentStrip.vue'
import { parseAttachments } from '../chat/attachment'
import { attachActionsToMessages } from '@/shared/ai/agentHistory'
import { adminAvatar } from '@/utils/adminImage'
import { useDevice } from '@/composables/useDevice'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { adminMenuHighlight } from '@/layout/components/adminMenuHighlight'

const { isMobile } = useDevice()
const loading = ref(false)
const userList = ref([])
const total = ref(0)
const drawerVisible = ref(false)
const msgVisible = ref(false)
const msgLoading = ref(false)
const currentUser = ref({})
const currentSession = ref({})
const userSessions = ref([])
const sessionMessages = ref([])
const brokenAvatars = ref(new Set())

const ACCENTS = ['var(--admin-accent)', 'var(--el-color-info)', 'var(--el-color-success)', 'var(--el-color-warning)']

const queryParams = reactive({ pageNum: 1, pageSize: 12, userName: undefined, userId: undefined })

onMounted(getList)

async function getList() {
  loading.value = true
  try {
    const res = await listUserOverview(queryParams)
    userList.value = res.rows
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function handleQuery() { queryParams.pageNum = 1; getList() }
function resetQuery() { queryParams.userName = undefined; queryParams.userId = undefined; handleQuery() }

function avatarOf(u) {
  if (!u.avatar || brokenAvatars.value.has(u.userId)) return ''
  return adminAvatar(u.avatar)
}

function onAvatarError(e, u) {
  brokenAvatars.value = new Set([...brokenAvatars.value, u.userId])
}

function accentOf(userId) {
  return ACCENTS[Number(userId || 0) % ACCENTS.length]
}

/** 7 天内活跃视为在线 */
function isActive(u) {
  if (!u.lastActiveTime) return false
  return Date.now() - new Date(u.lastActiveTime).getTime() < 7 * 24 * 3600 * 1000
}

function formatTokens(n) {
  n = Number(n || 0)
  if (n >= 10000) return (n / 10000).toFixed(1) + 'w'
  if (n >= 1000) return (n / 1000).toFixed(1) + 'k'
  return n
}

async function openUserDetail(u) {
  currentUser.value = u
  drawerVisible.value = true
  const res = await listSessionsOfUser(u.userId)
  userSessions.value = res.data || []
}

async function openSessionMessages(session) {
  // 对话记录连同该会话全部 Agent 操作卡片一起回放（含已执行/取消/超时/失败终态，只读）；
  // 用户消息的图片/文件附件一并回显（attachments JSON → 缩略图/文件卡片，可预览下载）
  currentSession.value = session
  msgVisible.value = true
  msgLoading.value = true
  sessionMessages.value = []
  try {
    const [res, actRes] = await Promise.all([
      listSessionMessages(session.id),
      listSessionActions(session.id).catch(() => null)
    ])
    const list = (res.data || []).map(m => ({
      id: m.id,
      role: m.role,
      content: m.content,
      attachments: m.role === 'user' ? parseAttachments(m.attachments) : [],
      createTime: m.createTime
    }))
    attachActionsToMessages(list, actRes?.data || [])
    sessionMessages.value = list
  } finally {
    msgLoading.value = false
  }
}
</script>

<style scoped>
.user-card {
  position: relative;
  margin-bottom: 16px;
  padding: 18px 18px 14px;
  border-radius: 14px;
  background: var(--el-bg-color, #fff);
  border: 1px solid var(--el-border-color-lighter, rgba(120, 130, 160, .12));
  box-shadow: 0 4px 14px rgba(60, 80, 140, .06);
  cursor: pointer;
  overflow: hidden;
}
.card-strip {
  position: absolute; top: 0; left: 0; right: 0; height: 4px;
  background: linear-gradient(90deg, var(--card-accent, var(--admin-accent)), transparent 85%);
}
.card-head { display: flex; align-items: center; gap: 12px; margin-bottom: 14px; }
.avatar-img {
  width: 46px; height: 46px; border-radius: 50%; object-fit: cover;
  border: 2px solid var(--el-bg-color, #fff);
  box-shadow: 0 0 0 2px var(--card-accent, var(--admin-accent)), 0 4px 10px rgba(60, 80, 140, .18);
}
.avatar-fallback {
  width: 46px; height: 46px; border-radius: 50%; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  font-size: 18px; font-weight: 700; color: var(--portal-on-primary);
  background: var(--portal-primary);
  box-shadow: 0 4px 10px rgba(60, 80, 140, .18);
}
.title { min-width: 0; }
.title .nick { font-weight: 700; color: var(--el-text-color-primary, #2b3350); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.title .uid { font-size: 12px; color: var(--el-text-color-secondary, #98a2bd); margin-top: 2px; }
.active-dot { margin-left: auto; width: 9px; height: 9px; border-radius: 50%; background: var(--el-text-color-placeholder); flex-shrink: 0; }
.active-dot.online { background: var(--el-color-success); box-shadow: 0 0 0 4px rgba(82, 196, 26, .18); }

.card-stats {
  display: flex; justify-content: space-between;
  padding: 10px 4px; margin-bottom: 10px;
  background: var(--admin-hover);
  border-radius: 10px;
}
.stat { text-align: center; flex: 1; }
.stat .num { display: block; font-size: 18px; font-weight: 700; }
.stat .num.c1 { color: var(--admin-accent); }
.stat .num.c2 { color: var(--el-color-success); }
.stat .num.c3 { color: var(--el-color-warning); }
.stat .label { font-size: 12px; color: var(--el-text-color-secondary, #98a2bd); }
.active-time { font-size: 12px; color: var(--el-text-color-secondary, #98a2bd); display: flex; align-items: center; gap: 5px; }

.session-menu { border-right: none; }
.session-menu :deep(.el-menu-item) { height: 48px; line-height: normal; display: flex; align-items: center; gap: 8px; border-radius: 8px; margin: 2px 0; }
.s-name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.s-deleted { flex-shrink: 0; margin-inline: 8px; font-size: 11.5px; color: var(--el-text-color-secondary); }
.s-time { margin-left: auto; font-size: 11.5px; color: var(--el-text-color-secondary); flex-shrink: 0; }

/* ===== 对话记录弹窗（聊天式时间线，精修视觉） ===== */
.dialog-head { display: flex; align-items: center; gap: 12px; padding-right: 24px; }
.dialog-head__main { min-width: 0; display: flex; flex-direction: column; }
.dialog-head__name {
  font-size: 15.5px; font-weight: 700; color: var(--el-text-color-primary, #2b3350);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.dialog-head__sub { margin-top: 3px; font-size: 11.5px; color: var(--el-text-color-secondary, #98a2bd); letter-spacing: .2px; }
.dialog-head__badge {
  flex-shrink: 0; display: grid; place-items: center; width: 34px; height: 34px;
  color: var(--portal-on-primary); border-radius: 10px;
  background: var(--portal-primary);
  box-shadow: 0 5px 14px rgba(106, 92, 255, .32);
}
.msg-dialog :deep(.el-dialog__header) { margin-right: 0; padding-bottom: 12px; border-bottom: 1px solid var(--el-border-color-lighter, rgba(120, 130, 160, .14)); }
.msg-dialog :deep(.el-dialog__body) { padding-top: 14px; }

.msg-panel {
  max-height: 66vh; overflow-y: auto; padding: 18px 16px 14px;
  background:
    radial-gradient(640px 180px at 88% -4%, rgba(106, 92, 255, .06), transparent 62%),
    var(--el-fill-color-light, rgba(120, 130, 160, .06));
  border-radius: 14px;
}
.msg-panel::-webkit-scrollbar { width: 5px; }
.msg-panel::-webkit-scrollbar-thumb { background: var(--el-border-color); border-radius: 4px; }
.msg { display: flex; align-items: flex-start; margin-bottom: 22px; }
.msg.user { flex-direction: row-reverse; }
.msg:last-child { margin-bottom: 6px; }
.msg-enter-active {
  transition: opacity var(--motion-duration-300ms) var(--motion-ease-standard),
              transform var(--motion-duration-300ms) var(--motion-ease-standard);
}
.msg-enter-from { opacity: 0; transform: translateY(12px); }
.avatar { width: 34px; height: 34px; border-radius: 50%; flex-shrink: 0; margin-top: 2px; }
.ai-avatar {
  background: var(--portal-primary);
  display: flex; align-items: center; justify-content: center;
  box-shadow: 0 4px 12px rgba(106, 92, 255, .28);
}
.user-avatar-img { object-fit: cover; box-shadow: 0 3px 10px rgba(60, 80, 140, .16); }
.user-fallback {
  background: var(--portal-primary);
  display: flex; align-items: center; justify-content: center;
  color: var(--portal-on-primary); font-weight: 700; font-size: 14px;
  box-shadow: 0 3px 10px rgba(60, 80, 140, .16);
}
.bubble-wrap { max-width: 80%; margin: 0 12px; min-width: 0; }
.bubble { padding: 12px 16px; border-radius: 14px; word-break: break-word; }
.ai-bubble {
  background: var(--el-bg-color, #fff);
  border: 1px solid var(--el-border-color-lighter, rgba(120, 130, 160, .14));
  border-top-left-radius: 5px;
  box-shadow: 0 2px 6px rgba(60, 80, 140, .05), 0 10px 24px -14px rgba(60, 80, 140, .18);
}
.user-bubble {
  background: var(--portal-primary);
  color: var(--portal-on-primary);
  border-top-right-radius: 5px;
  box-shadow: 0 3px 8px rgba(106, 92, 255, .22), 0 12px 26px -12px rgba(106, 92, 255, .45);
}
.plain-text { white-space: pre-wrap; font-size: 14px; line-height: 1.7; }
.meta {
  font-size: 10.5px; color: var(--el-text-color-placeholder, #b3bbcf);
  margin-top: 6px; letter-spacing: .3px;
  opacity: .9;
}
.msg.user .meta { text-align: right; }

/* 用户气泡内的附件：细白描边 + 更圆润，融入渐变底 */
.user-bubble :deep(.strip-image-wrap) { border-color: color-mix(in srgb, currentColor 55%, transparent); border-radius: 12px; }
.user-bubble :deep(.strip-file) { background: color-mix(in srgb, currentColor 14%, transparent); border-color: color-mix(in srgb, currentColor 32%, transparent); }

/* AI 气泡内的 Markdown 表格/代码：紧凑精致 */
.ai-bubble :deep(.markdown-body table) { font-size: 12px; margin: 10px 0; border-radius: 8px; overflow: hidden; }
.ai-bubble :deep(.markdown-body th) { background: var(--admin-header); }
.ai-bubble :deep(.markdown-body td) { padding: 6px 9px; }
.ai-bubble :deep(.markdown-body pre) { border-radius: 10px; }

@media screen and (max-width: 991px) {
  .user-card { padding: 14px 14px 12px; }
  .bubble-wrap { max-width: 88%; }
}
</style>
