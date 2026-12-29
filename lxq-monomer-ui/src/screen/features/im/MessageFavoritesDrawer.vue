<template>
  <AppModal :fullscreen="inApp" :model-value="visible" :container="container" placement="drawer" drawer-icon="bookmark" width="440px"
            :title="total === null ? '消息收藏' : `消息收藏 · ${total} 条`"
            :dismissible="!deleting" @update:model-value="requestClose" @closed="onClosed">
    <div v-show="!preview" class="message-favorites">
      <div class="message-favorites__tools" :inert="Boolean(removal)">
        <label class="message-favorites__search" data-search-field>
          <AppIcon name="search" :size="17" aria-hidden="true" />
          <input ref="searchInput" v-model="keyword" type="search" maxlength="50" aria-label="搜索收藏"
                 placeholder="搜索消息、发送者或会话" />
        </label>
        <div class="message-favorites__filters" role="group" aria-label="收藏来源">
          <button v-for="filter in filters" :key="filter.label" type="button"
                  :aria-pressed="sourceType === filter.value" @click="sourceType = filter.value">
            {{ filter.label }}
          </button>
        </div>
        <p v-if="loading === 'replace' || (loading && !entries.length)"
           class="message-favorites__status tech-loading tech-loading--inline" role="status">正在加载收藏…</p>
        <p v-if="jumpPending" class="message-favorites__status tech-loading tech-loading--inline" role="status">正在定位原消息…</p>
        <p v-if="jumpError" class="message-favorites__notice" role="alert">{{ jumpError }}</p>
      </div>

      <div ref="listArea" class="message-favorites__list-area" :aria-busy="Boolean(loading)" :inert="Boolean(removal)">
        <div v-if="loadError" class="message-favorites__load-error">
          <p class="message-favorites__notice" role="alert">{{ loadError.message }}</p>
          <AppButton class="message-favorites__action" type="plain" @click="retryLoad">重试</AppButton>
        </div>
        <div v-if="!entries.length && !loading && !loadError" class="message-favorites__empty">
          <span aria-hidden="true"><AppIcon name="bookmark" :size="26" :stroke-width="1.6" /></span>
          <strong>还没有收藏消息</strong>
          <p>{{ keyword.trim() || sourceType ? '没有符合当前搜索或筛选条件的收藏' : '在聊天消息上右键/长按，选择「收藏」' }}</p>
        </div>
        <ul v-if="entries.length" class="message-favorites__list" aria-label="收藏消息">
          <li v-for="entry in entries" :key="entry.id" class="message-favorites__item"
              :class="{ 'has-thumbnail': entry.thumbnail }" @click="jump(entry.favorite)">
            <button type="button" class="message-favorites__jump" :aria-disabled="jumpPending"
                    @click.stop="jump(entry.favorite)">
              <AppAvatar :name="entry.sender" :src="entry.favorite.senderAvatar" :size="36" />
              <span class="message-favorites__copy">
                <span class="message-favorites__meta">
                  <strong :title="entry.sender">{{ entry.sender }}</strong>
                  <time :datetime="entry.dateTime" :title="entry.favorite.sendTime">{{ entry.time }}</time>
                </span>
                <span class="message-favorites__source">{{ sourceLabel(entry.favorite) }}</span>
                <span v-if="entry.file" class="message-favorites__file">
                  <AppIcon name="file" :size="14" aria-hidden="true" />
                  <span :title="entry.file.name">{{ entry.file.name }}</span>
                  <small>{{ entry.fileSize }}</small>
                </span>
                <span v-else class="message-favorites__excerpt">{{ entry.text }}</span>
              </span>
            </button>
            <button v-if="entry.thumbnail" type="button" class="message-favorites__thumbnail"
                    :aria-label="entry.media.kind === 'video' ? '预览视频' : '预览图片'" @click.stop="openPreview(entry.media, $event)">
              <template v-if="entry.media.kind === 'image'">
                <AppIcon name="image" :size="18" aria-hidden="true" />
                <img :src="entry.thumbnail" alt="" loading="lazy" @error="$event.currentTarget.hidden = true" />
              </template>
              <template v-else>
                <video :src="entry.thumbnail" aria-hidden="true" muted playsinline preload="metadata"></video>
                <span aria-hidden="true"><AppIcon name="play" :size="12" /></span>
              </template>
            </button>
            <button type="button" class="message-favorites__delete"
                    aria-label="删除收藏" title="删除收藏" :aria-disabled="Boolean(loading) || jumpPending"
                    @click.stop="requestDelete(entry, $event)">
              <AppIcon name="trash" :size="17" aria-hidden="true" />
            </button>
          </li>
        </ul>
        <div v-if="hasMore && !loadError" class="message-favorites__more">
          <AppButton class="message-favorites__action" type="plain" :disabled="Boolean(loading) || deleting"
                     :class="{ 'tech-loading tech-loading--inline': loading === 'append' }" @click="loadMore">
            {{ loading === 'append' ? '加载中…' : '加载更多' }}
          </AppButton>
        </div>
      </div>

      <div v-if="removal" class="message-favorites__confirm-cover" @click.self="cancelRemoval">
        <section ref="removalCard" class="message-favorites__confirm" role="group" tabindex="-1"
                 :aria-labelledby="removalTitle" :aria-describedby="removalDescription">
          <span class="message-favorites__confirm-icon" aria-hidden="true"><AppIcon name="trash" :size="21" /></span>
          <h3 :id="removalTitle">删除这条收藏？</h3>
          <p :id="removalDescription">仅移除此条收藏，原聊天消息不受影响。</p>
          <div class="message-favorites__confirm-context">
            <AppAvatar :name="removal.sender" :src="removal.favorite.senderAvatar" :size="30" />
            <div>
              <strong>{{ removal.sender }}</strong>
              <span>{{ removal.file?.name || removal.text }}</span>
            </div>
          </div>
          <div class="message-favorites__confirm-actions">
            <AppButton ref="cancelButton" type="plain" :disabled="deleting" @click="cancelRemoval">取消</AppButton>
            <AppButton type="danger" :loading="deleting" @click="confirmDelete">删除收藏</AppButton>
          </div>
        </section>
      </div>
    </div>

    <!-- 预览仍在这个对话框的焦点范围内，支持桌面原生模态和 PiP。 -->
    <section v-if="preview" class="message-favorites__preview" :aria-label="previewLabel" @keydown.esc.stop.prevent="closePreview">
      <button ref="previewBack" type="button" class="message-favorites__back" aria-label="返回收藏列表" @click="closePreview">
        <AppIcon name="arrow-left" :size="17" aria-hidden="true" /> 返回收藏列表
      </button>
      <div class="message-favorites__preview-media">
        <p v-if="previewFailed" class="message-favorites__notice" role="alert">{{ previewLabel }}加载失败</p>
        <img v-else-if="preview.kind === 'image'" :src="preview.url" alt="收藏的图片" @error="previewFailed = true" />
        <video v-else :src="preview.url" aria-label="收藏的视频" controls playsinline preload="metadata"
               controlslist="nodownload nofullscreen noremoteplayback" disablepictureinpicture
               @error="previewFailed = true"></video>
      </div>
    </section>
  </AppModal>
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import { chatPreview as imageVariant } from '@/screen/entities/im/media'
import { feedbackFor } from '@/utils/feedback'
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, useId, watch } from 'vue'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { deleteImFavorite, fetchImFavorites } from '@/screen/entities/im/api'
import { formatAttachmentSize } from '@/screen/entities/im/attachmentFiles'
import { mediaPreviewText, normalizeMediaUrl, parseAttachmentContent, parseMediaContent, resolveMediaUrl } from '@/screen/entities/im/media'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  container: { type: Object, default: null },
  jumpPending: { type: Boolean, default: false },
  jumpError: { type: String, default: '' }
})
const emit = defineEmits(['close', 'closed', 'jump'])

const PAGE_SIZE = 20
const STATIC_PREFIX = '/file/statics/'
const API_BASE = resolveMediaUrl('/').slice(0, -1)
const filters = [
  { label: '全部', value: undefined },
  { label: '单聊', value: 1 },
  { label: '群聊', value: 2 }
]
const im = useImStore()
const remarks = useRemarkStore()
const searchInput = ref(null)
const listArea = ref(null)
const keyword = ref('')
const sourceType = ref(undefined)
const entries = shallowRef([])
const total = ref(null)
const hasMore = ref(false)
const loading = ref('')
const loadError = ref(null)
const removal = shallowRef(null)
const removalTitle = useId()
const removalDescription = useId()
const removalCard = ref(null)
const cancelButton = ref(null)
const deleting = ref(false)
const preview = shallowRef(null)
const previewFailed = ref(false)
const previewBack = ref(null)
const previewLabel = computed(() => preview.value?.kind === 'video' ? '视频预览' : '图片预览')

let coveredRows = 0
let requestSeq = 0
let searchTimer
let deleteTrigger
let deleteTask
let previewTrigger

function sourceLabel(favorite) {
  return Number(favorite.sourceType) === 2
    ? `群聊 · ${favorite.conversationName || '未命名群聊'}`
    : `单聊 · ${remarks.displayNameOf(favorite.peerUserId, favorite.conversationName || '未知联系人')}`
}

function snapshotMedia(favorite) {
  const media = parseMediaContent(favorite)
  if (!media?.url) return media
  // 解析器返回浏览器地址，先取回消息路径；预览只允许站内文件服务的静态资源。
  const path = API_BASE && media.url.startsWith(`${API_BASE}/`) ? media.url.slice(API_BASE.length) : media.url
  const normalized = normalizeMediaUrl(path)
  media.url = ''
  if (!normalized.startsWith(STATIC_PREFIX)) return media
  const { pathname } = new URL(normalized, window.location.origin)
  // 拒绝规范化后越出静态目录的路径、编码的路径分隔符与二次编码。
  if (pathname.startsWith(STATIC_PREFIX) && !/%(?:2f|5c|25)/i.test(pathname)) {
    media.url = resolveMediaUrl(pathname)
  }
  return media
}

function snapshotEntry(favorite, id) {
  const media = snapshotMedia(favorite)
  const file = parseAttachmentContent(favorite)
  const dateTime = favorite.sendTime?.replace(' ', 'T')
  let thumbnail = ''
  if (media?.url && media.kind === 'image') {
    thumbnail = imageVariant(media.url, 's')
  } else if (media?.url && media.kind === 'video') {
    thumbnail = `${media.url}#t=0.1`
  }
  let text = mediaPreviewText(favorite.msgType, favorite.content)
  if (Number(favorite.msgType) === 7) text = text.replace(/，点击(?:接受邀请|查看对局)$/, '')
  if (media?.kind === 'voice' && media.duration > 0) text += ` ${media.duration} 秒`
  return {
    id, favorite, media, file, thumbnail, dateTime, text,
    get sender() {
      const fallback = favorite.senderName || '未知发送者'
      return Number(favorite.sourceType) === 2
        ? im.groupDisplayName(favorite.groupId, favorite.senderId, fallback) : fallback
    },
    fileSize: file ? formatAttachmentSize(file.size) : '',
    time: dateTime?.slice(0, 16).replace('T', ' ')
  }
}

function isCurrent(seq) {
  return props.visible && seq === requestSeq
}

async function requestPage(pageNum, replace, seq) {
  // 避免 DELETE 与分页查询交错读到移动前的偏移量。
  if (deleteTask) await deleteTask
  if (!isCurrent(seq)) return
  try {
    const result = await fetchImFavorites({ pageNum, pageSize: PAGE_SIZE, keyword: keyword.value.trim(), sourceType: sourceType.value })
    if (!isCurrent(seq)) return
    const seen = new Set()
    if (!replace) for (const entry of entries.value) seen.add(entry.id)
    const incoming = []
    for (const favorite of result.records) {
      const id = String(favorite.id)
      if (seen.has(id)) continue
      seen.add(id)
      incoming.push(snapshotEntry(favorite, id))
    }
    // 只加载仍在会话列表中的群，已退出群保留收藏时的快照。
    const groups = new Set(incoming.filter(entry => Number(entry.favorite.sourceType) === 2)
      .map(entry => String(entry.favorite.groupId)))
    for (const groupId of groups) {
      if (im.conversations.some(item => String(item.groupId) === groupId)) im.loadGroupMembers(groupId).catch(() => {})
    }
    if (replace) {
      entries.value = incoming
      if (listArea.value) listArea.value.scrollTop = 0
    } else if (incoming.length) entries.value = entries.value.concat(incoming)
    coveredRows = (result.pageNum - 1) * result.pageSize + result.records.length
    total.value = result.total
    hasMore.value = result.hasMore
  } catch (error) {
    if (isCurrent(seq)) loadError.value = { replace, message: error?.message || '收藏加载失败，请重试' }
  } finally {
    if (isCurrent(seq)) loading.value = ''
  }
}

function reload(delay = 0) {
  const seq = ++requestSeq
  clearTimeout(searchTimer)
  clearRemoval()
  loading.value = 'replace'
  loadError.value = null
  if (delay) searchTimer = setTimeout(() => requestPage(1, true, seq), delay)
  else requestPage(1, true, seq)
}

function loadMore() {
  if (loading.value || !hasMore.value || deleting.value) return
  loading.value = 'append'
  loadError.value = null
  // 删除后前面页尾会补进一项；从覆盖到的偏移量重读边界页，并按 ID 去重。
  requestPage(Math.floor(coveredRows / PAGE_SIZE) + 1, false, ++requestSeq)
}

function retryLoad() {
  if (loadError.value?.replace) reload()
  else loadMore()
}

function clearRemoval() {
  removal.value = null
  deleteTrigger = null
}

function requestDelete(entry, event) {
  if (!props.visible || loading.value || props.jumpPending || removal.value) return
  deleteTrigger = event.currentTarget
  removal.value = entry
  nextTick(() => cancelButton.value?.$el.focus({ preventScroll: true }))
}

function cancelRemoval() {
  if (deleting.value) return
  const trigger = deleteTrigger
  clearRemoval()
  nextTick(() => {
    if (props.visible && trigger?.isConnected) trigger.focus({ preventScroll: true })
  })
}

async function deleteEntry(entry) {
  try {
    await deleteImFavorite(entry.favorite.id)
    const index = entries.value.indexOf(entry)
    if (index >= 0) {
      const remaining = entries.value.slice()
      remaining.splice(index, 1)
      entries.value = remaining
      total.value = Math.max(0, total.value - 1)
      coveredRows = Math.max(0, coveredRows - 1)
    }
    return true
  } catch (error) {
    if (props.visible && removal.value === entry) {
      feedbackFor(props.container?.ownerDocument).error(error?.message || '删除收藏失败，请重试')
    }
    return false
  }
}

async function confirmDelete() {
  const entry = removal.value
  if (!entry || deleting.value) return
  deleting.value = true
  nextTick(() => removalCard.value?.focus({ preventScroll: true }))
  deleteTask = deleteEntry(entry)
  const deleted = await deleteTask
  deleteTask = undefined
  deleting.value = false
  if (!props.visible || removal.value !== entry) return
  if (!deleted) {
    nextTick(() => cancelButton.value?.$el.focus({ preventScroll: true }))
    return
  }
  feedbackFor(props.container?.ownerDocument).success('已移除收藏')
  clearRemoval()
  nextTick(() => { if (props.visible) searchInput.value?.focus({ preventScroll: true }) })
  if (!entries.value.length && !loadError.value?.replace) loadMore()
}

function jump(favorite) {
  if (props.visible && !props.jumpPending) emit('jump', favorite)
}

function openPreview(media, event) {
  previewTrigger = event.currentTarget
  previewFailed.value = false
  preview.value = media
  nextTick(() => previewBack.value?.focus({ preventScroll: true }))
}

function closePreview() {
  const trigger = previewTrigger
  previewTrigger = null
  preview.value = null
  nextTick(() => {
    if (props.visible) (trigger?.isConnected ? trigger : searchInput.value)?.focus({ preventScroll: true })
  })
}

function requestClose() {
  if (removal.value) cancelRemoval()
  else if (preview.value) closePreview()
  else emit('close')
}

function onClosed() {
  if (!props.visible) {
    entries.value = []
    total.value = null
    hasMore.value = false
    coveredRows = 0
    keyword.value = ''
    sourceType.value = undefined
    preview.value = null
    previewTrigger = null
    loadError.value = null
    clearRemoval()
  }
  emit('closed')
}

watch(keyword, () => { if (props.visible) reload(250) }, { flush: 'sync' })
watch(sourceType, () => { if (props.visible) reload() }, { flush: 'sync' })
watch(() => props.visible, (open) => {
  if (open) reload()
  else {
    requestSeq++
    clearTimeout(searchTimer)
  }
}, { immediate: true })
onBeforeUnmount(() => {
  requestSeq++
  clearTimeout(searchTimer)
})
</script>

<style scoped>
.message-favorites,
.message-favorites__preview {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  min-width: 0;
  box-sizing: border-box;
  padding: 10px clamp(12px, 4vw, 24px) 0;
}

.message-favorites { position:relative; padding-top:16px; }
.message-favorites__tools .message-favorites__search { border-radius:12px; }
.message-favorites__tools .message-favorites__search:focus-within { border-color:var(--portal-accent); box-shadow:0 0 0 3px var(--portal-accent-soft); }

.message-favorites__tools {
  display: grid;
  flex: none;
  gap: 8px;
  padding-bottom: 10px;
}

.message-favorites__search {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 10px;
  border: 1px solid var(--screen-border-hairline);
  border-radius: 8px;
  background: var(--portal-soft, var(--screen-bg-soft));
  color: var(--screen-text-secondary);
}

.message-favorites__search:focus-within { border-color: var(--screen-border-focus); }

.message-favorites__search input {
  flex: 1;
  width: 100%;
  min-width: 0;
  min-height: 42px;
  border: 0;
  background: transparent;
  color: var(--screen-text-primary);
  font: inherit;
}

.message-favorites__search input::placeholder { color: var(--screen-text-secondary); }

.message-favorites__filters {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 4px;
  padding: 3px;
  border: 1px solid var(--screen-border-hairline);
  border-radius: 9px;
  background: var(--portal-soft, var(--screen-bg-soft));
}

.message-favorites__filters button,
.message-favorites__action {
  min-height: 40px;
  font-size: var(--screen-font-sm);
}

.message-favorites__filters button {
  border-radius: 6px;
  color: var(--screen-text-secondary);
}

.message-favorites__filters button:hover { color: var(--screen-text-primary); }
.message-favorites__filters button[aria-pressed='true'] {
  background: var(--portal-surface);
  color: var(--portal-ember);
  box-shadow: 0 2px 5px #18103412;
  font-weight: 650;
}

.message-favorites__list-area {
  flex: 1;
  min-height: 0;
  min-width: 0;
  overflow: auto;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
}

.message-favorites__list {
  margin: 0;
  padding: 0;
  list-style: none;
  border-top: 1px solid var(--screen-border-hairline);
}

.message-favorites__item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 44px;
  gap: 6px;
  align-items: center;
  padding: 7px 3px;
  border-bottom: 1px solid var(--screen-border-hairline);
  cursor: pointer;
}

.message-favorites__item.has-thumbnail { grid-template-columns: minmax(0, 1fr) 44px 44px; }
.message-favorites__item:hover,
.message-favorites__item:focus-within { background: var(--portal-soft, var(--screen-bg-soft)); }

.message-favorites__jump {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  align-items: start;
  gap: 10px;
  min-width: 0;
  min-height: 44px;
  padding: 5px 3px;
  border-radius: 5px;
  text-align: left;
}

.message-favorites__jump:focus-visible,
.message-favorites__delete:focus-visible,
.message-favorites__thumbnail:focus-visible { outline-offset: -2px; }
.message-favorites__jump[aria-disabled='true'] { cursor: progress; }
.message-favorites__copy { display: grid; gap: 2px; min-width: 0; }
.message-favorites__meta strong { color: var(--screen-text-primary); font-size: var(--screen-font-sm); font-weight: 650; }
.message-favorites__meta strong,
.message-favorites__source,
.message-favorites__file > span {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.message-favorites__meta,
.message-favorites__file {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  column-gap: 7px;
  min-width: 0;
}

.message-favorites__meta,
.message-favorites__source {
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
}
.message-favorites__meta time { margin-inline-start: auto; }

.message-favorites__meta time,
.message-favorites__file small { flex-shrink: 0; font-variant-numeric: tabular-nums; }
.message-favorites__file small { color: var(--screen-text-secondary); }
.message-favorites__file { flex-wrap: nowrap; }
.message-favorites__file > svg { flex-shrink: 0; color: var(--portal-accent, var(--screen-color-accent)); }
.message-favorites__excerpt, .message-favorites__file { color: var(--screen-text-regular); font-size: var(--screen-font-sm); }

.message-favorites__excerpt {
  display: -webkit-box;
  overflow: hidden;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.message-favorites__thumbnail {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  overflow: hidden;
  border-radius: 8px;
  background: var(--portal-soft, var(--screen-bg-soft));
  color: var(--portal-accent, var(--screen-color-accent));
}

.message-favorites__thumbnail > * { grid-area: 1 / 1; }
.message-favorites__thumbnail img,
.message-favorites__thumbnail video { width: 100%; height: 100%; object-fit: cover; }
.message-favorites__thumbnail span {
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--portal-surface, var(--screen-bg-card));
}

.message-favorites__delete {
  display: grid;
  place-items: center;
  justify-self: end;
  width: 44px;
  height: 44px;
  border-radius: 8px;
  color: var(--screen-text-secondary);
}

.message-favorites__delete:hover {
  background: var(--screen-color-danger-soft);
  color: var(--screen-color-danger);
}
.message-favorites__delete[aria-disabled='true'] { cursor: default; }

.message-favorites__status,
.message-favorites__notice {
  padding: 7px 9px;
  margin: 0;
  border-radius: 6px;
  overflow-wrap: anywhere;
  font-size: var(--screen-font-xs);
}

.message-favorites__status { color: var(--screen-text-secondary); }
.message-favorites__notice {
  background: var(--screen-color-danger-soft);
  color: var(--screen-color-danger);
}

.message-favorites__confirm-cover {
  position: absolute;
  z-index: 1;
  inset: 0;
  display: grid;
  place-items: safe center;
  padding: 14px;
  overflow: auto;
  overscroll-behavior: contain;
  background: color-mix(in srgb, var(--screen-bg-mask) 72%, transparent);
}

.message-favorites__confirm {
  display: grid;
  gap: 10px;
  box-sizing: border-box;
  width: min(100%, 316px);
  padding: 20px;
  border: 1px solid var(--screen-border-color);
  border-radius: 14px;
  background: var(--portal-surface, var(--screen-bg-card));
  box-shadow: var(--screen-shadow-elevated);
}

.message-favorites__confirm-icon {
  display: grid;
  width: 40px;
  height: 40px;
  place-items: center;
  border-radius: 12px;
  color: var(--screen-color-danger);
  background: var(--screen-color-danger-soft);
}

.message-favorites__confirm h3 { margin: 0; font-size: var(--screen-font-md); font-weight: 700; }
.message-favorites__confirm > p:not(.message-favorites__notice) {
  margin: 0;
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
}

.message-favorites__confirm-context {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  align-items: center;
  gap: 9px;
  padding: 9px 10px;
  border-radius: 8px;
  background: var(--portal-soft, var(--screen-bg-soft));
  font-size: var(--screen-font-xs);
}

.message-favorites__confirm-context strong,
.message-favorites__confirm-context div > span {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.message-favorites__confirm-context div > span { color: var(--screen-text-secondary); }
.message-favorites__confirm-actions { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin-top: 4px; }
.message-favorites__confirm-actions > button { padding-inline: 8px; }

.message-favorites__load-error,
.message-favorites__more {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 10px 3px;
}

.message-favorites__empty {
  display: grid;
  justify-items: center;
  gap: 6px;
  padding: 38px 8px;
  color: var(--screen-text-secondary);
  text-align: center;
}

.message-favorites__empty > span {
  display: grid;
  place-items: center;
  width: 52px;
  height: 52px;
  margin-bottom: 5px;
  border-radius: 50%;
  background: var(--portal-soft, var(--screen-bg-soft));
  color: var(--portal-accent, var(--screen-color-accent));
}

.message-favorites__empty strong { color: var(--screen-text-primary); }
.message-favorites__empty p { margin: 0; }

.message-favorites__preview { gap: 10px; padding-bottom: 10px; }
.message-favorites__back {
  display: inline-flex;
  flex: none;
  align-self: flex-start;
  align-items: center;
  gap: 6px;
  min-height: 40px;
  padding: 0 9px;
  border-radius: 6px;
  color: var(--portal-accent, var(--screen-color-accent));
}
.message-favorites__back:hover { background: var(--portal-soft, var(--screen-bg-soft)); }
.message-favorites__preview-media {
  display: grid;
  flex: 1;
  grid-template: minmax(0, 1fr) / minmax(0, 1fr);
  place-items: center;
  min-height: 0;
  min-width: 0;
  overflow: auto;
  border-radius: 8px;
  background: var(--portal-soft, var(--screen-bg-soft));
}
.message-favorites__preview-media img,
.message-favorites__preview-media video { max-width: 100%; max-height: 100%; object-fit: contain; }
</style>
