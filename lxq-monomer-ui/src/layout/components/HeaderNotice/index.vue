<template>
  <div>
    <el-popover placement="bottom-end" :width="320" trigger="click" :trigger-keys="[]" role="group"
                v-model:visible="noticeVisible" :persistent="false"
                popper-class="notice-popover" @before-enter="focusNotice">
      <section ref="noticeContent" role="dialog" aria-label="通知公告" tabindex="-1" @keydown.esc.stop.prevent="closeNotice">
        <div class="notice-header">
          <span class="notice-title">通知公告</span>
          <button type="button" class="notice-mark-all" :disabled="!unreadCount || markingRead" @click="markAllRead">全部已读</button>
        </div>
        <div v-if="noticeLoading" class="notice-loading">
          <el-icon class="is-loading"><Loading /></el-icon> 加载中...
        </div>
        <div v-else-if="noticeList.length === 0" class="notice-empty">
          <el-icon style="font-size:24px;display:block;margin-bottom:6px;"><Postcard /></el-icon>
          暂无公告
        </div>
        <div v-else class="notice-list" v-sliding-highlight="{ items: '.notice-item' }">
          <button v-for="item in noticeList" :key="item.noticeId" type="button" class="notice-item" :class="{ 'is-read': item.isRead }" @click="previewNotice(item)">
            <el-tag size="small" :type="item.noticeType === '1' ? 'warning' : 'success'" class="notice-tag">
              {{ item.noticeType === '1' ? '通知' : '公告' }}
            </el-tag>
            <span class="notice-item-title">{{ item.noticeTitle }}</span>
            <span class="notice-item-date">{{ item.createTime }}</span>
          </button>
        </div>
      </section>

      <!-- 触发器 -->
      <template #reference>
        <button ref="noticeTrigger" type="button" class="notice-trigger" title="消息通知" aria-label="消息通知" aria-haspopup="dialog"
                :aria-expanded="noticeVisible" @click="noticeKeyboard = $event.detail === 0"
                @keydown.esc.stop.prevent="closeNotice" @keydown.tab="enterOpenNotice">
          <svg-icon icon-class="bell" aria-hidden="true" />
          <span v-if="unreadCount > 0" class="notice-badge" aria-hidden="true">{{ unreadCount }}</span>
        </button>
      </template>
    </el-popover>

    <!-- 预览弹窗 -->
    <notice-detail-view ref="noticeViewRef" @closed="restoreNoticeFocus" />
  </div>
</template>

<script setup>
import feedback from '@/utils/feedback'
import NoticeDetailView from './DetailView'
import { listNoticeTop, markNoticeRead, markNoticeReadAll } from '@/api/system/notice'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const noticeTrigger = ref(null)
const noticeContent = ref(null)
const noticeViewRef = ref(null)
const noticeList = ref([])
const unreadCount = ref(0)
const markingRead = ref(false)
const noticeLoading = ref(false)
const noticeVisible = ref(false)
let noticeKeyboard = false

// 加载顶部公告列表
function loadNoticeTop() {
  noticeLoading.value = true
  listNoticeTop().then(res => {
    noticeList.value = res.data || []
    unreadCount.value = res.unreadCount !== undefined ? res.unreadCount : noticeList.value.filter(n => !n.isRead).length
  }).catch(() => {}).finally(() => {
    noticeLoading.value = false
  })
}

onMounted(() => loadNoticeTop())

async function focusNotice() {
  await nextTick()
  if (noticeKeyboard && noticeVisible.value) noticeContent.value?.focus({ preventScroll: true })
}

function enterOpenNotice(event) {
  if (event.shiftKey || !noticeVisible.value || !noticeContent.value) return
  event.preventDefault()
  noticeContent.value.focus({ preventScroll: true })
}

function restoreNoticeFocus() {
  noticeTrigger.value?.focus({ preventScroll: true })
}

function closeNotice() {
  if (!noticeVisible.value) return
  restoreNoticeFocus()
  noticeVisible.value = false
}

// 预览公告详情
function previewNotice(item) {
  if (!item.isRead) {
    markNoticeRead(item.noticeId).catch(() => {})
    const idx = noticeList.value.indexOf(item)
    if (idx !== -1) noticeList.value[idx] = { ...item, isRead: true }
    unreadCount.value = Math.max(0, unreadCount.value - 1)
  }
  closeNotice()
  noticeViewRef.value?.open(item.noticeId)
}

// 全部已读
async function markAllRead() {
  const ids = noticeList.value.map(n => n.noticeId).join(',')
  if (!ids || markingRead.value) return
  markingRead.value = true
  try {
    await markNoticeReadAll(ids)
    noticeList.value = noticeList.value.map(n => ({ ...n, isRead: true }))
    unreadCount.value = 0
    feedback.success('公告已全部标为已读')
  } catch {
    // 失败由请求拦截器提示，保留原未读状态。
  } finally {
    markingRead.value = false
  }
}
</script>

<style lang="scss" scoped>
.notice-trigger {
  position: relative;
  display: grid;
  place-items: center;
  width: 36px;
  height: 100%;
  padding: 0;
  border: 0;
  color: inherit;
  background: transparent;
  cursor: pointer;
  .svg-icon { width: 1.2em; height: 1.2em; vertical-align: -0.2em; }
  .notice-badge {
    position: absolute;
    top: 7px;
    right: 0;
    background: var(--admin-selected);
    color: var(--admin-accent);
    border-radius: 10px;
    font-size: 10px;
    height: 16px;
    line-height: 16px;
    padding: 0 4px;
    min-width: 16px;
    text-align: center;
    white-space: nowrap;
    pointer-events: none;
  }
}
.notice-popover .notice-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 14px;
  background: var(--el-fill-color-light, #f7f9fb);
  border-bottom: 1px solid var(--el-border-color-lighter, #eee);
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary, #333);
}
.notice-popover .notice-mark-all {
  border: 0;
  background: transparent;
  font-size: 12px;
  color: var(--el-color-primary);
  font-weight: normal;
  cursor: pointer;
}
.notice-popover .notice-mark-all:disabled { color: var(--admin-muted); cursor: default; }
.notice-popover .notice-mark-all:hover { text-decoration: underline; }
.notice-popover .notice-loading,
.notice-popover .notice-empty {
  padding: 24px;
  text-align: center;
  color: var(--el-text-color-placeholder, #bbb);
  font-size: 12px;
  line-height: 1.8;
}
.notice-popover .notice-item {
  display: flex;
  width: 100%;
  border: 0;
  background: transparent;
  align-items: center;
  gap: 8px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--el-border-color-lighter, #f5f5f5);
  cursor: pointer;
  transition: background 0.15s;
}
.notice-popover .notice-item:last-child { border-bottom: none; }
.notice-popover .notice-list {
  --sliding-highlight-background: var(--admin-hover);
  --sliding-highlight-radius: 6px;
}
.notice-popover .notice-item.is-read .notice-tag,
.notice-popover .notice-item.is-read .notice-item-title,
.notice-popover .notice-item.is-read .notice-item-date { color: var(--admin-muted); }
.notice-popover .notice-tag { flex-shrink: 0; }
.notice-popover .notice-item-title {
  flex: 1;
  font-size: 12px;
  color: var(--el-text-color-primary, #333);
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.notice-popover .notice-item-date {
  flex-shrink: 0;
  font-size: 11px;
  color: var(--el-text-color-placeholder, #bbb);
}
</style>
