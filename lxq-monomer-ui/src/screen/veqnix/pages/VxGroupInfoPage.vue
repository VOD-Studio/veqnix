<template>
  <div class="vx-page is-photo-hero vx-ginfo">
    <VxTopBar
      :title="edgeFade > 0.35 ? groupTitle : ''"
      back-label="返回群聊"
      :edge-fade="edgeFade"
      @back="goBack(`/chat?groupId=${groupId}`)"
    >
      <template #right>
        <VxGlass tag="button" type="button" class="vx-top-circle vx-tap" :radius="23" aria-label="更多操作" @click="moreOpen = true">
          <VxIcon name="ellipsis" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 顶部封面渐变头图（1:1 复刻 AppGroupInfo） -->
    <div class="vx-gi-cover">
      <img v-if="coverUrl" :src="coverUrl" alt="" />
      <div v-else class="vx-gi-cover-art"></div>
      <div class="vx-gi-cover-fade"></div>
    </div>

    <div class="vx-gi-body">
      <h1 class="vx-title vx-gi-title">{{ groupTitle }}</h1>
      <p class="vx-callout vx-gi-announce" @click="announceOpen = true">
        {{ announcementText || '还没有群公告，点这里写一条' }}
      </p>

      <!-- 群投票（实时可投/改票，400ms 动画条） -->
      <section v-for="vote in activeVotes" :key="vote.voteId" class="vx-card vx-gi-card">
        <div class="vx-gi-card-head">
          <VxGlassIcon name="poll" :size="38" />
          <div class="vx-gi-card-copy">
            <div class="vx-section">{{ vote.title }}</div>
            <div class="vx-caption">{{ vote.totalVoters || 0 }} 人投了，点一下就能投</div>
          </div>
        </div>
        <div class="vx-poll-opts">
          <button
            v-for="opt in vote.options || []"
            :key="opt.optionId || opt.id"
            type="button"
            class="vx-poll-opt vx-tap"
            :class="{ 'is-picked': (vote.myOptionIds || []).includes(opt.optionId || opt.id) }"
            @click="castVote(vote, opt.optionId || opt.id)"
          >
            <span class="vx-poll-fill mv" :style="{ width: pollPercent(vote, opt) }"></span>
            <span class="vx-poll-text">{{ opt.text || opt.label }}</span>
            <span class="vx-poll-num">{{ opt.count || opt.voteCount || 0 }} 票</span>
          </button>
        </div>
      </section>

      <!-- 群任务（对接新合入的 feat/im-task-items 清单！） -->
      <section v-for="task in activeTasks" :key="task.taskId" class="vx-card vx-gi-card">
        <div class="vx-gi-card-head">
          <VxGlassIcon name="task" :size="38" />
          <div class="vx-gi-card-copy">
            <div class="vx-section">{{ task.title }}</div>
            <div class="vx-caption">{{ taskSummary(task) }}</div>
          </div>
          <button
            v-if="!task.confirmedByMe && !(task.items && task.items.length)"
            type="button"
            class="vx-btn-soft sm"
            @click="confirmTask(task)"
          >
            确认
          </button>
        </div>
        <div v-if="task.items && task.items.length" class="vx-task-items">
          <button
            v-for="it in task.items"
            :key="it.itemId || it.id"
            type="button"
            class="vx-task-row vx-tap"
            @click="toggleTaskItem(task, it)"
          >
            <span class="vx-check-dot" :class="{ 'is-checked': it.done }">
              <VxIcon v-if="it.done" name="check" :size="15" />
            </span>
            <span class="vx-body" :class="{ 'is-done': it.done }">{{ it.title || it.content }}</span>
          </button>
        </div>
      </section>

      <!-- 成员 -->
      <section class="vx-card vx-gi-card">
        <div class="vx-gi-sec-row">
          <h2 class="vx-section">{{ membersSubtitle }}</h2>
          <button type="button" class="vx-btn-text" @click="inviteOpen = true">邀请</button>
        </div>
        <div class="vx-member-grid">
          <button
            v-for="m in members.slice(0, 12)"
            :key="m.userId"
            type="button"
            class="vx-member-cell vx-tap"
            @click="isBotMember(m) ? botProfile.show(m) : router.push(`/moments/${m.userId}`)"
          >
            <VxAvatar :src="m.avatar" :name="memberLabel(m)" :size="52" :online="Boolean(m.online)" />
            <span class="vx-caption vx-member-name">{{ memberLabel(m) }}</span>
          </button>
        </div>
      </section>

      <!-- 聊天记录入口 -->
      <div class="vx-group-card vx-gi-menu">
        <button type="button" class="vx-gi-row vx-tap" @click="router.push({ path: '/chat', query: { groupId: String(groupId), panel: 'log' } })">
          <VxGlassIcon name="photo" :size="36" />
          <span class="vx-row-title" style="flex: 1;">聊天记录</span>
          <span class="vx-caption">照片、文件、链接、群动态</span>
          <VxIcon name="chevron-right" :size="18" style="color: var(--sub);" />
        </button>
        <button type="button" class="vx-gi-row vx-tap" @click="voteCreateOpen = true">
          <VxGlassIcon name="poll" :size="36" />
          <span class="vx-row-title" style="flex: 1;">发起群投票</span>
          <VxIcon name="chevron-right" :size="18" style="color: var(--sub);" />
        </button>
        <button type="button" class="vx-gi-row vx-tap" @click="taskCreateOpen = true">
          <VxGlassIcon name="task" :size="36" />
          <span class="vx-row-title" style="flex: 1;">发起群任务</span>
          <VxIcon name="chevron-right" :size="18" style="color: var(--sub);" />
        </button>
      </div>

      <!-- 群设置开关：群机器人、消息免打扰、置顶 -->
      <div class="vx-group-card vx-gi-menu">
        <div class="vx-gi-row">
          <VxGlassIcon name="bot" :size="36" />
          <div style="flex: 1; cursor: pointer;" @click="openGlobalBotChat">
            <div class="vx-row-title">{{ botName || '云小助' }}（全局机器人）</div>
            <div class="vx-caption">在群里 @它 即可协作，点此可发起 1v1 私聊</div>
          </div>
          <VxSwitch :model-value="botEnabled" label="群机器人" @update:model-value="toggleBot" />
        </div>
        <div class="vx-gi-row">
          <VxGlassIcon name="bell" :size="36" />
          <div style="flex: 1;">
            <div class="vx-row-title">消息免打扰</div>
            <div class="vx-caption">收到新消息不响铃，只记小红点</div>
          </div>
          <VxSwitch :model-value="muted" label="消息免打扰" @update:model-value="toggleMute" />
        </div>
        <div class="vx-gi-row">
          <VxGlassIcon name="horn" :size="36" />
          <div style="flex: 1;">
            <div class="vx-row-title">置顶这个群</div>
            <div class="vx-caption">一直排在消息列表最前面</div>
          </div>
          <VxSwitch :model-value="pinned" label="置顶群聊" @update:model-value="togglePin" />
        </div>
      </div>

      <button type="button" class="vx-btn-danger vx-gi-leave" @click="leaveGroup">
        退出这个群
      </button>
    </div>

    <!-- 群公告编辑面板 -->
    <VxSheet :open="announceOpen" title="群公告" @close="announceOpen = false">
      <div class="vx-field" style="align-items: flex-start; padding: 14px 16px;">
        <textarea v-model="announceDraft" rows="4" placeholder="写给群里所有人的公告" style="resize: none;"></textarea>
      </div>
      <button type="button" class="vx-btn-solid" style="width: 100%; margin-top: 14px;" @click="saveAnnouncement">发布公告</button>
    </VxSheet>

    <!-- 发起投票面板 -->
    <VxSheet :open="voteCreateOpen" title="发起群投票" @close="voteCreateOpen = false">
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <div class="vx-field"><input v-model.trim="voteDraft.title" type="text" placeholder="投票问题，比如：下山吃什么？" /></div>
        <div v-for="(_, i) in voteDraft.options" :key="i" class="vx-field">
          <input v-model.trim="voteDraft.options[i]" type="text" :placeholder="`选项 ${i + 1}`" />
        </div>
        <button type="button" class="vx-btn-soft" @click="voteDraft.options.push('')">加一个选项</button>
        <button type="button" class="vx-btn-solid" @click="submitVote">发布投票</button>
      </div>
    </VxSheet>

    <!-- 发起任务面板（支持清单项） -->
    <VxSheet :open="taskCreateOpen" title="发起群任务" @close="taskCreateOpen = false">
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <div class="vx-field"><input v-model.trim="taskDraft.title" type="text" placeholder="任务名称，比如：出发前要带齐" /></div>
        <div class="vx-field"><input v-model.trim="taskDraft.description" type="text" placeholder="补充说明（选填）" /></div>
        <div v-for="(_, i) in taskDraft.items" :key="i" class="vx-field">
          <input v-model.trim="taskDraft.items[i]" type="text" :placeholder="`清单项 ${i + 1}（选填）`" />
        </div>
        <button type="button" class="vx-btn-soft" @click="taskDraft.items.push('')">加一条清单</button>
        <button type="button" class="vx-btn-solid" @click="submitTask">发布任务</button>
      </div>
    </VxSheet>

    <!-- 邀请成员面板 -->
    <VxSheet :open="inviteOpen" title="邀请好友入群" @close="inviteOpen = false">
      <div class="vx-field" style="margin-bottom: 12px;">
        <VxIcon name="search" :size="18" style="color: var(--sub);" />
        <input v-model.trim="inviteKw" type="search" placeholder="搜索好友" />
      </div>
      <div style="display: flex; flex-direction: column; gap: 8px; max-height: 300px; overflow-y: auto;">
        <button v-for="u in inviteCandidates" :key="u.userId" type="button" class="vx-gi-row" @click="inviteOne(u.userId)">
          <VxAvatar :src="u.avatar" :name="memberLabel(u)" :size="40" />
          <span class="vx-row-title" style="flex: 1;">{{ memberLabel(u) }}</span>
          <span class="vx-btn-soft sm">邀请</span>
        </button>
      </div>
    </VxSheet>

    <!-- 更多操作面板 -->
    <VxSheet :open="moreOpen" title="群设置" @close="moreOpen = false">
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <div class="vx-field"><input v-model.trim="renameDraft" type="text" placeholder="修改群名称" /></div>
        <button type="button" class="vx-btn-solid" @click="saveGroupName">保存群名称</button>
      </div>
    </VxSheet>
    <BotProfile ref="botProfile" />
  </div>
</template>

<script setup>
import BotProfile from '@/screen/features/im/BotProfile.vue'
import { groupMemberName, isBotMember } from '@/screen/entities/im/mentions'
import { computed, inject, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import {
  fetchImGroup,
  fetchImGroupAnnouncement,
  fetchImGroupBot,
  fetchImUsers,
  inviteImGroupMembers,
  leaveImGroup,
  updateImGroup,
  updateImGroupAnnouncement,
  updateImGroupBot
} from '@/screen/entities/im/api'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSwitch from '../components/VxSwitch.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const goBack = inject('vx-go-back', () => {})
const route = useRoute()
const router = useRouter()
const botProfile = ref(null)
const im = useImStore()
const remarks = useRemarkStore()

const groupId = computed(() => Number(route.query.groupId || 0))
const groupKey = computed(() => `g${groupId.value}`)
const group = ref(null)
const members = ref([])
const announcementText = ref('')
const announceDraft = ref('')
const botEnabled = ref(false)
const botName = ref('云小助')
const globalBotUserId = ref(null)
const muted = ref(false)
const pinned = ref(false)

const announceOpen = ref(false)
const voteCreateOpen = ref(false)
const taskCreateOpen = ref(false)
const inviteOpen = ref(false)
const moreOpen = ref(false)
const renameDraft = ref('')
const inviteKw = ref('')
const invitePool = ref([])

const voteDraft = reactive({ title: '', options: ['', ''] })
const taskDraft = reactive({ title: '', description: '', items: [''] })

const groupTitle = computed(() => group.value?.name || group.value?.groupName || '群资料')
const coverUrl = computed(() => resolveAvatarUrl(group.value?.avatar || group.value?.groupAvatar || ''))

const membersSubtitle = computed(() => {
  const total = members.value.length || group.value?.memberCount || 0
  const fed = members.value.filter((m) => m.federationId || m.remoteDomain).length
  return fed ? `${total} 个人，${fed} 位来自跨站` : `${total} 个人`
})

const activeVotes = computed(() => {
  const gid = String(groupId.value)
  return Object.values(im.collabVotes || {}).filter((v) => String(v?.groupId) === gid && v?.status === 0)
})

const activeTasks = computed(() => {
  const gid = String(groupId.value)
  return Object.values(im.collabTasks || {}).filter((t) => String(t?.groupId) === gid && t?.status === 0)
})

const inviteCandidates = computed(() => {
  const inGroup = new Set(members.value.map((m) => String(m.userId)))
  return invitePool.value.filter((u) => !u.bot && !inGroup.has(String(u.userId)))
})

function openGlobalBotChat() {
  if (!globalBotUserId.value) return
  router.push({ path: '/chat', query: { user: String(globalBotUserId.value) } })
}

function memberLabel(m) {
  return groupMemberName(m, remarks) || '成员'
}

function pollPercent(vote, opt) {
  const total = Math.max(1, (vote.options || []).reduce((s, o) => s + Number(o.count || o.voteCount || 0), 0))
  const c = Number(opt.count || opt.voteCount || 0)
  return `${Math.round((c / total) * 100)}%`
}

function taskSummary(task) {
  if (task.items?.length) {
    const done = task.items.filter((i) => i.done).length
    return `${task.items.length} 件备好 ${done} 件`
  }
  return `${task.confirmedCount || 0} 个人确认了`
}

async function castVote(vote, optionId) {
  try {
    await im.castGroupVote(vote.voteId, [optionId], groupId.value)
  } catch (err) {
    feedback.error(err?.message || '投票失败')
  }
}

async function confirmTask(task) {
  try {
    await im.confirmGroupTask(task.taskId, groupId.value)
  } catch (err) {
    feedback.error(err?.message || '确认失败')
  }
}

async function toggleTaskItem(task, item) {
  try {
    await im.updateGroupTaskItem(task.taskId, item.itemId || item.id, !item.done, groupId.value)
  } catch (err) {
    feedback.error(err?.message || '更新失败')
  }
}

async function toggleBot(val) {
  botEnabled.value = val
  try {
    await updateImGroupBot(groupId.value, { enabled: val })
  } catch (err) {
    botEnabled.value = !val
    feedback.error(err?.message || '只有群主或管理员可以改群机器人')
  }
}

async function toggleMute(val) {
  muted.value = val
  try {
    await im.setConversationMuted(groupKey.value, val)
  } catch (err) {
    muted.value = !val
    feedback.error(err?.message || '设置失败')
  }
}

async function togglePin(val) {
  pinned.value = val
  try {
    await im.setConversationPinned(groupKey.value, val)
  } catch (err) {
    pinned.value = !val
    feedback.error(err?.message || '设置失败')
  }
}

async function saveAnnouncement() {
  try {
    await updateImGroupAnnouncement(groupId.value, announceDraft.value)
    announcementText.value = announceDraft.value
    announceOpen.value = false
    feedback.success('群公告已更新')
  } catch (err) {
    feedback.error(err?.message || '发布失败')
  }
}

async function submitVote() {
  const opts = voteDraft.options.map((x) => x.trim()).filter(Boolean)
  if (!voteDraft.title || opts.length < 2) { feedback.warning('填好问题和至少两个选项'); return }
  try {
    await im.createGroupVote(groupId.value, { title: voteDraft.title, mode: 1, options: opts })
    voteCreateOpen.value = false
    voteDraft.title = ''
    voteDraft.options = ['', '']
    feedback.success('投票发到群里了')
  } catch (err) {
    feedback.error(err?.message || '发起失败')
  }
}

async function submitTask() {
  if (!taskDraft.title) { feedback.warning('先写任务名称'); return }
  const items = taskDraft.items.map((x) => x.trim()).filter(Boolean)
  try {
    await im.createGroupTask(groupId.value, {
      title: taskDraft.title,
      description: taskDraft.description || undefined,
      items: items.length ? items : undefined
    })
    taskCreateOpen.value = false
    taskDraft.title = ''
    taskDraft.description = ''
    taskDraft.items = ['']
    feedback.success('任务发到群里了')
  } catch (err) {
    feedback.error(err?.message || '发起失败')
  }
}

async function inviteOne(userId) {
  try {
    await inviteImGroupMembers(groupId.value, [userId])
    members.value = await im.loadGroupMembers(groupId.value, true)
    feedback.success('已邀请入群')
  } catch (err) {
    feedback.error(err?.message || '邀请失败')
  }
}

async function saveGroupName() {
  if (!renameDraft.value) return
  try {
    await updateImGroup(groupId.value, { name: renameDraft.value })
    if (group.value) group.value.name = renameDraft.value
    moreOpen.value = false
    feedback.success('群名改好了')
  } catch (err) {
    feedback.error(err?.message || '修改失败')
  }
}

async function leaveGroup() {
  try {
    await leaveImGroup(groupId.value)
    im.removeGroup(groupId.value)
    feedback.success('已退出群聊')
    await router.replace('/chat')
  } catch (err) {
    feedback.error(err?.message || '退群失败')
  }
}

watch(inviteOpen, async (open) => {
  if (!open) return
  const res = await fetchImUsers({ keyword: inviteKw.value || undefined, pageSize: 20 }).catch(() => [])
  invitePool.value = Array.isArray(res) ? res : (res?.records || res?.rows || [])
})

watch(inviteKw, async (kw) => {
  if (!inviteOpen.value) return
  const res = await fetchImUsers({ keyword: kw || undefined, pageSize: 20 }).catch(() => [])
  invitePool.value = Array.isArray(res) ? res : (res?.records || res?.rows || [])
})

onMounted(async () => {
  if (!groupId.value) return
  const conv = (im.conversations || []).find((c) => String(c.groupId) === String(groupId.value))
  muted.value = Boolean(conv?.muted || conv?.notifyMuted)
  pinned.value = Boolean(conv?.pinned)
  const [info, mems, ann, bot] = await Promise.all([
    fetchImGroup(groupId.value).catch(() => null),
    im.loadGroupMembers(groupId.value, true).catch(() => []),
    fetchImGroupAnnouncement(groupId.value).catch(() => null),
    fetchImGroupBot(groupId.value).catch(() => null)
  ])
  group.value = info || conv
  renameDraft.value = groupTitle.value
  members.value = Array.isArray(mems) ? mems : []
  announcementText.value = ann?.content || conv?.announcementPreview || ''
  announceDraft.value = announcementText.value
  botEnabled.value = Boolean(bot?.enabled)
  if (bot?.botName) botName.value = bot.botName
  if (bot?.globalBotUserId) globalBotUserId.value = bot.globalBotUserId
})
</script>

<style scoped>
.vx-top-circle {
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-gi-cover {
  position: relative;
  width: 100%;
  height: 248px;
  overflow: hidden;
}

.vx-gi-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-gi-cover-art {
  width: 100%;
  height: 100%;
  background: linear-gradient(155deg, var(--a1), var(--own));
}

.vx-gi-cover-fade {
  position: absolute;
  inset: auto 0 0;
  height: 110px;
  background: linear-gradient(rgba(var(--bg0), 0), var(--bg));
}

.vx-gi-body {
  position: relative;
  margin-top: -36px;
  padding: 0 20px;
  max-width: 560px;
  margin-left: auto;
  margin-right: auto;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.vx-gi-title { margin: 0; }
.vx-gi-announce { margin: -8px 0 4px; color: var(--sub); cursor: pointer; }

.vx-gi-card {
  padding: 18px;
}

.vx-gi-card-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.vx-gi-card-copy {
  flex: 1;
  min-width: 0;
}

.vx-poll-opts {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-poll-opt {
  position: relative;
  width: 100%;
  height: 46px;
  padding: 0 16px;
  border-radius: 16px;
  background: var(--fill);
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.vx-poll-fill {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  border-radius: 16px;
  background: var(--btn);
  transition: width .4s var(--vx-ease-poll);
}

.vx-poll-text,
.vx-poll-num {
  position: relative;
  z-index: 1;
  font-size: 15px;
  font-weight: 500;
  color: var(--ink);
}

.vx-poll-opt.is-picked .vx-poll-text,
.vx-poll-opt.is-picked .vx-poll-num {
  color: var(--btnT);
  font-weight: 600;
}

.vx-task-items {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-task-row {
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-task-row .is-done {
  text-decoration: line-through;
  color: var(--sub);
}

.vx-gi-sec-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}

.vx-member-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 14px 8px;
}

.vx-member-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.vx-member-name {
  max-width: 68px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-gi-menu {
  padding: 4px 0;
}

.vx-gi-row {
  width: 100%;
  min-height: 60px;
  padding: 10px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-gi-leave {
  width: 100%;
  margin-top: 4px;
}
</style>
