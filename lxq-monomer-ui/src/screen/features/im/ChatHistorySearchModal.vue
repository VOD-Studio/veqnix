<template>
  <AppModal :fullscreen="inApp"
    :model-value="visible"
    :title="modalTitle"
    :placement="isMobile ? 'sheet' : 'dialog'"
    width="min(680px, 95vw)"
    @update:model-value="onModalUpdate"
  >
    <div class="chat-search">
      <div class="chat-search__bar" data-search-field>
        <AppIcon name="search" :size="16" class="chat-search__bar-icon" />
        <input
          ref="inputEl"
          v-model="keyword"
          data-search-field
          type="search"
          class="chat-search__input"
          :placeholder="searchPlaceholder"
          aria-label="搜索聊天记录"
          @keydown.enter.prevent="runSearch(true)"
        />
        <button v-if="keyword" type="button" class="chat-search__clear" aria-label="清空关键词" @click="clearKeyword">
          <AppIcon name="close" :size="14" />
        </button>
      </div>

      <nav class="chat-search__tabs" role="tablist" aria-label="按消息类型筛选">
        <button
          v-for="tab in tabs"
          :key="tab.id"
          type="button"
          role="tab"
          :aria-selected="category === tab.id"
          :class="{ 'is-active': category === tab.id }"
          @click="selectCategory(tab.id)"
        >
          <AppIcon :name="tab.icon" :size="14" />
          {{ tab.label }}
        </button>
      </nav>

      <div class="chat-search__body">
        <div v-if="loading && !records.length" class="chat-search__loading" aria-busy="true">
          <SkeletonBlock v-for="n in 5" :key="n" height="58px" />
        </div>

        <p v-else-if="error" class="chat-search__error" role="alert">{{ error }}</p>

        <div v-else-if="!records.length" class="chat-search__empty">
          <strong>{{ keyword.trim() ? '未找到匹配的聊天记录' : '暂无聊天记录' }}</strong>
          <p>{{ keyword.trim() ? '换一个关键词或切换分类试试看。' : '当前分类下还没有历史消息。' }}</p>
        </div>

        <template v-else>
          <div class="chat-search__summary">
            <span>共 <strong>{{ total }}</strong> 条记录</span>
            <span class="chat-search__tip">点击记录可定位到聊天位置</span>
          </div>

          <!-- 图片与视频（无关键词）：微信式按日期分组（今天 / 本周 / 本月 / YYYY年M月） -->
          <div v-if="category === 'media' && !keyword.trim()" class="chat-search__media-groups">
            <section v-for="group in mediaGroups" :key="group.key" class="chat-search__media-section">
              <h4 class="chat-search__media-heading">{{ group.label }}</h4>
              <div class="chat-search__media-grid">
                <button
                  v-for="tile in group.items"
                  :key="tile.tileKey"
                  type="button"
                  class="chat-search__media-tile"
                  :title="`${senderLabel(tile.item)} · ${formatWechatTime(tile.item.sendTime)}`"
                  @click="selectResult(tile.item, tile.mediaIndex)"
                >
                  <template v-if="tile.kind === 'image'">
                    <img
                      v-if="tile.src && !brokenMedia.has(tile.tileKey)"
                      :src="tile.thumbSrc"
                      :alt="tile.alt || '历史图片'"
                      loading="lazy"
                      @error="brokenMedia.add(tile.tileKey)"
                    />
                    <div v-else class="chat-search__media-broken">
                      <AppIcon name="image" :size="20" />
                      <span>图片失效</span>
                    </div>
                  </template>
                  <div v-else class="chat-search__media-video">
                    <video v-if="tile.src" :src="tile.src" muted preload="metadata" playsinline></video>
                    <div class="chat-search__media-video-mask">
                      <span class="chat-search__media-play"><AppIcon name="play" :size="14" /></span>
                      <span v-if="tile.duration" class="chat-search__media-duration">{{ formatDuration(tile.duration) }}</span>
                    </div>
                  </div>
                </button>
              </div>
            </section>
          </div>

          <!-- 标准历史记录列表（新微信式：左侧头像 + 右上时间 + 悬浮「定位到聊天位置」） -->
          <ul v-else class="chat-search__list">
            <li v-for="item in records" :key="item.msgId">
              <button type="button" class="chat-search__item" @click="selectResult(item)">
                <AppAvatar :name="senderLabel(item)" :src="senderAvatar(item)" :size="38" class="chat-search__avatar" />
                <div class="chat-search__item-copy">
                  <div class="chat-search__item-head">
                    <strong>{{ senderLabel(item) }}</strong>
                    <time>{{ formatWechatTime(item.sendTime) }}</time>
                  </div>

                  <div class="chat-search__item-main">
                    <div class="chat-search__item-content">
                      <!-- 图片消息（全部标签页直显清晰缩略图，参考新微信） -->
                      <div v-if="Number(item.msgType) === 2 && primaryImageOf(item)" class="chat-search__item-photo-wrap">
                        <img
                          v-if="!brokenMedia.has(`row:${item.msgId}`)"
                          :src="primaryImageOf(item).thumbSrc"
                          :alt="primaryImageOf(item).alt || '图片消息'"
                          class="chat-search__item-photo"
                          loading="lazy"
                          @error="brokenMedia.add(`row:${item.msgId}`)"
                        />
                        <span v-else class="chat-search__item-media-fallback"><AppIcon name="image" :size="15" /> [图片]</span>
                      </div>

                      <!-- 视频消息 -->
                      <div v-else-if="Number(item.msgType) === 6" class="chat-search__item-media">
                        <AppIcon name="film" :size="16" />
                        <span>[视频]</span>
                      </div>

                      <!-- 文件消息 -->
                      <div v-else-if="Number(item.msgType) === 9" class="chat-search__item-file">
                        <AppIcon name="file" :size="15" />
                        <span>
                          <template v-for="(seg, idx) in highlightSegments(fileSummary(item))" :key="idx">
                            <mark v-if="seg.match">{{ seg.text }}</mark>
                            <template v-else>{{ seg.text }}</template>
                          </template>
                        </span>
                      </div>

                      <!-- 群动态（显示具体操作标签与完整动态内容） -->
                      <div v-else-if="Number(item.msgType) === 12" class="chat-search__item-notice">
                        <span class="chat-search__notice-tag">{{ noticeTagOf(item) }}</span>
                        <span class="chat-search__item-text">
                          <template v-for="(seg, idx) in highlightSegments(noticeTextOf(item))" :key="idx">
                            <mark v-if="seg.match">{{ seg.text }}</mark>
                            <template v-else>{{ seg.text }}</template>
                          </template>
                        </span>
                      </div>

                      <!-- 链接标签页或包含链接的消息：展示解析后的标题与域名 -->
                      <div v-else-if="category === 'link' && linkPreviewOf(item)" class="chat-search__item-link-card">
                        <div class="chat-search__item-link-title">
                          <AppIcon name="link" :size="13" />
                          <span>
                            <template v-for="(seg, idx) in highlightSegments(linkPreviewOf(item).title)" :key="idx">
                              <mark v-if="seg.match">{{ seg.text }}</mark>
                              <template v-else>{{ seg.text }}</template>
                            </template>
                          </span>
                        </div>
                        <small class="chat-search__item-link-url">
                          <template v-for="(seg, idx) in highlightSegments(linkPreviewOf(item).domain || linkPreviewOf(item).url)" :key="idx">
                            <mark v-if="seg.match">{{ seg.text }}</mark>
                            <template v-else>{{ seg.text }}</template>
                          </template>
                        </small>
                      </div>

                      <!-- 常规文本/引用/拍一拍/任务/投票 -->
                      <p v-else class="chat-search__item-text">
                        <template v-for="(seg, idx) in highlightSegments(displayText(item))" :key="idx">
                          <mark v-if="seg.match">{{ seg.text }}</mark>
                          <template v-else>{{ seg.text }}</template>
                        </template>
                      </p>
                    </div>

                    <span class="chat-search__jump">定位到聊天位置</span>
                  </div>
                </div>
              </button>
            </li>
          </ul>

          <div v-if="hasMore" class="chat-search__more">
            <AppButton type="plain" size="sm" :loading="loading" @click="loadMore">加载更多</AppButton>
          </div>
        </template>
      </div>
    </div>
  </AppModal>
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import { chatPreview as imageVariant } from '@/screen/entities/im/media'
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import { searchImGroupMessages, searchImMessages } from '@/screen/entities/im/api'
import { isFederatedDirectConversation } from '@/screen/entities/im/federation'
import { formatGroupNotice, groupNoticeTag, parseGroupNotice } from '@/screen/entities/im/groupNotice'
import { extractUrls, fallbackLinkPreview, getCachedLinkPreview, loadLinkPreview } from '@/screen/entities/im/linkPreview'
import { galleryItems, parseAttachmentContent, parseMediaContent } from '@/screen/entities/im/media'
import { useRemarkStore } from '@/screen/app/store/remark'
import { groupMemberName, groupPreviewText } from '@/screen/entities/im/mentions'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  conversation: { type: Object, default: null },
  members: { type: Array, default: () => [] },
  currentUser: { type: Object, default: null }
})
const emit = defineEmits(['close', 'jump'])

const remarkStore = useRemarkStore()
const isMobile = useMediaQuery('(max-width: 640px)')
const inputEl = ref(null)
const keyword = ref('')
const category = ref('all')
const records = ref([])
const total = ref(0)
const pageNum = ref(1)
const hasMore = ref(false)
const loading = ref(false)
const error = ref('')
const brokenMedia = reactive(new Set())
const linkPreviews = reactive({})
let debounceTimer = null
let requestSeq = 0

const isGroup = computed(() => props.conversation?.chatType === 'group')
const isFederatedDirect = computed(() => isFederatedDirectConversation(props.conversation))
const showNoticeTab = computed(() => isGroup.value && !isFederatedDirect.value)

const conversationTitle = computed(() => {
  const c = props.conversation
  if (!c) return ''
  if (c.chatType === 'group') {
    if (isFederatedDirect.value && c.directPeerUserId != null) {
      return remarkStore.displayNameOf(c.directPeerUserId, c.groupName || '跨站私聊')
    }
    return c.groupName || '群聊'
  }
  return remarkStore.displayNameOf(c.peerUserId, c.peerRemark || c.peerNickName || c.peerUserName || '私聊')
})

const modalTitle = computed(() => (conversationTitle.value ? `与"${conversationTitle.value}"的聊天记录` : '查找聊天记录'))

const tabs = computed(() => {
  const base = [
    { id: 'all', label: '全部', icon: 'message' },
    { id: 'media', label: '图片与视频', icon: 'image' },
    { id: 'file', label: '文件', icon: 'file' },
    { id: 'link', label: '链接', icon: 'link' }
  ]
  if (showNoticeTab.value) {
    base.push({ id: 'notice', label: '群动态', icon: 'bell' })
  }
  return base
})

const searchPlaceholder = computed(() => {
  if (category.value === 'media') return '搜索图片说明或文件名…'
  if (category.value === 'file') return '搜索文件名…'
  if (category.value === 'link') return '搜索链接地址或关键词…'
  if (category.value === 'notice') return '搜索群动态关键词…'
  return '搜索'
})

const memberById = computed(() => {
  const map = new Map()
  ;(props.members || []).forEach((m) => {
    if (m?.userId != null) map.set(String(m.userId), m)
  })
  return map
})

function resolveMemberName(userId, fallback) {
  const member = memberById.value.get(String(userId))
  if (member) return groupMemberName(member, remarkStore)
  if (userId != null && props.currentUser?.userId != null && String(userId) === String(props.currentUser.userId)) {
    return props.currentUser.nickName || props.currentUser.userName || fallback || '我'
  }
  return remarkStore.displayNameOf(userId, fallback || '成员')
}

function onModalUpdate(val) {
  if (!val) emit('close')
}

function clearKeyword() {
  keyword.value = ''
  runSearch(true)
  inputEl.value?.focus()
}

function selectCategory(next) {
  if (category.value === next) return
  category.value = next
  runSearch(true)
}

async function runSearch(reset = true) {
  const conv = props.conversation
  if (!conv) return
  const seq = ++requestSeq
  const nextPage = reset ? 1 : pageNum.value + 1
  loading.value = true
  error.value = ''
  try {
    const params = {
      keyword: keyword.value.trim() || undefined,
      category: category.value,
      pageNum: nextPage,
      pageSize: category.value === 'media' && !keyword.value.trim() ? 40 : 20
    }
    const res = isGroup.value
      ? await searchImGroupMessages(conv.groupId, params)
      : await searchImMessages({ ...params, conversationId: conv.conversationId })
    if (seq !== requestSeq) return
    const list = res?.records || []
    records.value = reset ? list : [...records.value, ...list]
    total.value = Number(res?.total ?? records.value.length)
    pageNum.value = Number(res?.pageNum ?? nextPage)
    hasMore.value = Boolean(res?.hasMore)
    if (category.value === 'link') {
      prefetchLinkPreviews(list)
    }
  } catch (err) {
    if (seq !== requestSeq) return
    error.value = err?.message || '搜索失败，请稍后重试'
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function prefetchLinkPreviews(list) {
  list.forEach((item) => {
    const url = firstUrlOf(item)
    if (!url || linkPreviews[url]) return
    const cached = getCachedLinkPreview(url)
    if (cached) {
      linkPreviews[url] = cached
      return
    }
    linkPreviews[url] = fallbackLinkPreview(url)
    loadLinkPreview(url).then((meta) => {
      if (meta) linkPreviews[url] = meta
    })
  })
}

function loadMore() {
  if (loading.value || !hasMore.value) return
  runSearch(false)
}

function selectResult(item, mediaIndex) {
  if (!item?.msgId) return
  emit('jump', item.msgId, { mediaIndex })
  emit('close')
}

function senderLabel(item) {
  const sid = item?.senderId
  if (isGroup.value) return resolveMemberName(sid, item.senderDisplayName || item.remoteAuthor)
  if (sid != null && props.currentUser?.userId != null && String(sid) === String(props.currentUser.userId)) {
    return props.currentUser.nickName || props.currentUser.userName || '我'
  }
  const remark = sid != null ? remarkStore.displayNameOf(sid, '') : ''
  if (remark) return remark
  return props.conversation?.peerRemark || props.conversation?.peerNickName || props.conversation?.peerUserName || '对方'
}

function senderAvatar(item) {
  const sid = item?.senderId
  if (sid != null && props.currentUser?.userId != null && String(sid) === String(props.currentUser.userId)) {
    return props.currentUser.avatar || ''
  }
  if (isGroup.value) {
    return memberById.value.get(String(sid))?.avatar || ''
  }
  return props.conversation?.peerAvatar || ''
}

function safeJson(raw) {
  if (typeof raw !== 'string' || !raw.startsWith('{')) return null
  try { return JSON.parse(raw) } catch { return null }
}

function primaryImageOf(item) {
  const parsed = parseMediaContent(item)
  if (!parsed || parsed.kind !== 'image') return null
  const first = galleryItems(parsed).find(entry => entry.kind === 'image') || parsed
  const src = first?.url || ''
  if (!src) return null
  return {
    src,
    thumbSrc: imageVariant(src),
    alt: first.alt || parsed.alt || ''
  }
}

function mediaTilesOf(item) {
  const parsed = parseMediaContent(item)
  if (!parsed || parsed.kind === 'voice') return []
  const items = galleryItems(parsed)
  return (items.length ? items : [parsed]).map((entry, index) => ({
    tileKey: `${item.msgId}:${entry.kind}:${index}`,
    item,
    mediaIndex: items.length > 1 ? index : undefined,
    kind: entry.kind,
    src: entry.url,
    thumbSrc: entry.kind === 'image' ? imageVariant(entry.url) : '',
    duration: entry.duration || 0,
    alt: entry.alt || (entry.kind === 'image' ? '历史图片' : '历史视频')
  }))
}

function parseDateValue(value) {
  if (!value) return null
  const normalized = typeof value === 'string' ? value.replace(' ', 'T') : value
  const d = new Date(normalized)
  return Number.isNaN(d.getTime()) ? null : d
}

/** 微信式媒体日期分组：今天 / 本周 / 本月 / YYYY年M月 */
function dateBucketOf(value) {
  const d = parseDateValue(value)
  if (!d) return { key: 'unknown', label: '更早' }
  const now = new Date()
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  const dayOfWeek = (now.getDay() + 6) % 7 // 周一=0
  const startOfWeek = new Date(now.getFullYear(), now.getMonth(), now.getDate() - dayOfWeek)
  const startOfMonth = new Date(now.getFullYear(), now.getMonth(), 1)

  if (d >= startOfToday) return { key: 'today', label: '今天' }
  if (d >= startOfWeek) return { key: 'week', label: '本周' }
  if (d >= startOfMonth) return { key: 'month', label: '本月' }
  const y = d.getFullYear()
  const m = d.getMonth() + 1
  return { key: `${y}-${String(m).padStart(2, '0')}`, label: `${y}年${m}月` }
}

const mediaGroups = computed(() => {
  const groups = []
  const byKey = new Map()
  records.value.forEach((item) => {
    const tiles = mediaTilesOf(item)
    if (!tiles.length) return
    const bucket = dateBucketOf(item.sendTime)
    let group = byKey.get(bucket.key)
    if (!group) {
      group = { key: bucket.key, label: bucket.label, items: [] }
      byKey.set(bucket.key, group)
      groups.push(group)
    }
    group.items.push(...tiles)
  })
  return groups
})

function fileSummary(item) {
  const parsed = parseAttachmentContent(item) || safeJson(item?.content)
  if (!parsed) return '[文件]'
  const name = parsed.name || '未命名文件'
  const size = Number(parsed.size)
  if (!size) return name
  if (size < 1024) return `${name} (${size} B)`
  if (size < 1024 * 1024) return `${name} (${(size / 1024).toFixed(1)} KB)`
  return `${name} (${(size / (1024 * 1024)).toFixed(2)} MB)`
}

function noticeTagOf(item) {
  const parsed = parseGroupNotice(item?.content)
  return parsed ? groupNoticeTag(parsed.action) : '群动态'
}

function noticeTextOf(item) {
  return formatGroupNotice(item?.content, {
    currentUserId: null,
    resolveName: resolveMemberName
  })
}

function firstUrlOf(item) {
  const type = Number(item?.msgType)
  let text = String(item?.content || '')
  if (type === 5) {
    text = safeJson(text)?.text || text
  }
  return extractUrls(text)[0] || ''
}

function linkPreviewOf(item) {
  const url = firstUrlOf(item)
  if (!url) return null
  return linkPreviews[url] || getCachedLinkPreview(url) || fallbackLinkPreview(url)
}

function displayText(item) {
  const type = Number(item?.msgType)
  const content = String(item?.content || '')
  if (type === 5) {
    const parsed = safeJson(content)
    return groupPreviewText(parsed?.text || content, type, item.mentionList, props.members, remarkStore)
  }
  if (type === 12) {
    return noticeTextOf(item)
  }
  if (type === 8) {
    const parsed = safeJson(content)
    if (parsed?.actorNickName) {
      const actor = resolveMemberName(parsed.actorId, parsed.actorNickName)
      const target = resolveMemberName(parsed.targetId, parsed.targetNickName)
      return actor + ' 拍了拍 ' + target + (parsed.suffix || '')
    }
    return '[拍一拍]'
  }
  if (type === 3) return '[语音消息]'
  if (type === 7) {
    const parsed = safeJson(content)
    const name = parsed?.gameName || (parsed?.gameType === 'ddz' ? '斗地主' : parsed?.gameType === 'gomoku' ? '五子棋' : '游戏')
    return `[${name}邀请]`
  }
  if (type === 10) {
    const parsed = safeJson(content)
    return parsed?.title ? `[群任务] ${parsed.title}` : '[群任务]'
  }
  if (type === 11) {
    const parsed = safeJson(content)
    return parsed?.title ? `[群投票] ${parsed.title}` : '[群投票]'
  }
  return groupPreviewText(content, type, item.mentionList, props.members, remarkStore)
}

function highlightSegments(text) {
  const raw = String(text || '')
  const needle = keyword.value.trim()
  if (!needle) return [{ text: raw, match: false }]
  const lowerRaw = raw.toLowerCase()
  const lowerNeedle = needle.toLowerCase()
  const parts = []
  let start = 0
  let idx = lowerRaw.indexOf(lowerNeedle, start)
  while (idx !== -1) {
    if (idx > start) parts.push({ text: raw.slice(start, idx), match: false })
    parts.push({ text: raw.slice(idx, idx + needle.length), match: true })
    start = idx + needle.length
    idx = lowerRaw.indexOf(lowerNeedle, start)
  }
  if (start < raw.length) parts.push({ text: raw.slice(start), match: false })
  return parts.length ? parts : [{ text: raw, match: false }]
}

/** 微信式日期时间：2026年12月13日 16:54 */
function formatWechatTime(value) {
  const d = parseDateValue(value)
  if (!d) return value ? String(value).slice(0, 16) : ''
  const y = d.getFullYear()
  const m = d.getMonth() + 1
  const day = d.getDate()
  const h = String(d.getHours()).padStart(2, '0')
  const min = String(d.getMinutes()).padStart(2, '0')
  return `${y}年${m}月${day}日 ${h}:${min}`
}

function formatDuration(sec) {
  const s = Math.max(0, Math.round(Number(sec) || 0))
  const mm = Math.floor(s / 60)
  const ss = String(s % 60).padStart(2, '0')
  return `${mm}:${ss}`
}

watch(keyword, () => {
  window.clearTimeout(debounceTimer)
  if (!props.visible) return
  debounceTimer = window.setTimeout(() => runSearch(true), 220)
})

watch(() => [props.visible, props.conversation?.conversationId], async ([open]) => {
  window.clearTimeout(debounceTimer)
  requestSeq += 1
  if (!open) return
  keyword.value = ''
  category.value = 'all'
  records.value = []
  total.value = 0
  pageNum.value = 1
  hasMore.value = false
  error.value = ''
  brokenMedia.clear()
  runSearch(true)
  await nextTick()
  inputEl.value?.focus({ preventScroll: true })
})

onBeforeUnmount(() => {
  window.clearTimeout(debounceTimer)
  requestSeq += 1
})
</script>

<style scoped>
.chat-search {
  display: grid;
  gap: 12px;
  color: var(--portal-text, var(--screen-text-primary));
}

.chat-search__bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 14px;
  min-height: 42px;
  border-radius: 10px;
  background: var(--portal-soft, var(--screen-bg-soft));
  border: 1.5px solid var(--portal-border, var(--screen-border-hairline));
  transition: border-color 160ms ease, box-shadow 160ms ease, background-color 160ms ease;
}
.chat-search__bar:focus-within {
  border-color: var(--portal-accent, var(--screen-color-primary));
  background: var(--portal-surface, var(--screen-bg-card));
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--portal-accent, var(--screen-color-primary)) 12%, transparent);
}
.chat-search__bar-icon {
  flex: none;
  color: var(--portal-muted, var(--screen-text-secondary));
}
.chat-search__input {
  flex: 1 1 auto;
  min-width: 0;
  height: 36px;
  padding: 0;
  border: 0 !important;
  border-radius: 0;
  background: transparent;
  color: inherit;
  font-size: 14px;
  outline: none !important;
  box-shadow: none !important;
  -webkit-appearance: none;
  appearance: none;
}
.chat-search__input:focus,
.chat-search__input:focus-visible {
  outline: none !important;
  border: 0 !important;
  box-shadow: none !important;
}
.chat-search__input::-webkit-search-decoration,
.chat-search__input::-webkit-search-cancel-button,
.chat-search__input::-webkit-search-results-button,
.chat-search__input::-webkit-search-results-decoration {
  -webkit-appearance: none;
  appearance: none;
}
.chat-search__clear {
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  flex: none;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--portal-muted, var(--screen-text-secondary));
  cursor: pointer;
}
.chat-search__clear:hover {
  background: var(--portal-soft, var(--screen-bg-soft));
  color: var(--portal-text, var(--screen-text-primary));
}

.chat-search__tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--portal-hairline, var(--screen-border-hairline));
}
.chat-search__tabs button {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-height: 32px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 13px;
  cursor: pointer;
}
.chat-search__tabs button:hover {
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--portal-soft, var(--screen-bg-soft));
}
.chat-search__tabs button.is-active {
  color: var(--portal-accent, var(--screen-color-primary));
  background: var(--portal-accent-soft, var(--screen-color-primary-soft));
  border-color: color-mix(in srgb, var(--portal-accent, var(--screen-color-primary)) 26%, transparent);
  font-weight: 600;
}

.chat-search__body {
  min-height: 320px;
  max-height: min(62vh, 520px);
  overflow-y: auto;
  overscroll-behavior: contain;
  padding-right: 2px;
}

.chat-search__empty {
  display: grid;
  place-items: center;
  text-align: center;
  gap: 6px;
  padding: 56px 16px;
  color: var(--portal-muted, var(--screen-text-secondary));
}
.chat-search__empty strong {
  color: var(--portal-text, var(--screen-text-primary));
  font-size: 15px;
}
.chat-search__empty p {
  margin: 0;
  max-width: 360px;
  font-size: 13px;
  line-height: 1.6;
}

.chat-search__loading {
  display: grid;
  gap: 8px;
  padding: 6px 0;
}
.chat-search__error {
  padding: 10px 12px;
  border-radius: 8px;
  color: var(--screen-color-danger);
  background: var(--screen-color-danger-soft);
  font-size: 13px;
}

.chat-search__summary {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  font-size: 12px;
  color: var(--portal-muted, var(--screen-text-secondary));
}
.chat-search__summary strong {
  color: var(--portal-accent, var(--screen-color-primary));
}

/* 微信式日期分组相册：今天 / 本周 / 本月 / YYYY年M月 */
.chat-search__media-groups {
  display: grid;
  gap: 18px;
}
.chat-search__media-section {
  display: grid;
  gap: 8px;
}
.chat-search__media-heading {
  margin: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--portal-muted, var(--screen-text-secondary));
  letter-spacing: 0.02em;
}
.chat-search__media-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 6px;
}
.chat-search__media-tile {
  position: relative;
  aspect-ratio: 1;
  padding: 0;
  overflow: hidden;
  border-radius: 6px;
  border: 1px solid var(--portal-hairline, var(--screen-border-hairline));
  background: var(--portal-soft, var(--screen-bg-soft));
  cursor: pointer;
}
.chat-search__media-tile:hover {
  border-color: var(--portal-accent, var(--screen-color-primary));
}
.chat-search__media-tile img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.chat-search__media-broken {
  display: grid;
  place-items: center;
  align-content: center;
  gap: 4px;
  height: 100%;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 11px;
}
.chat-search__media-video {
  position: relative;
  width: 100%;
  height: 100%;
  background: #14171a;
}
.chat-search__media-video video {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.chat-search__media-video-mask {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, .24);
}
.chat-search__media-play {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: rgba(0, 0, 0, .58);
  color: #fff;
}
.chat-search__media-duration {
  position: absolute;
  left: 6px;
  bottom: 5px;
  padding: 1px 5px;
  border-radius: 4px;
  background: rgba(0, 0, 0, .62);
  color: #fff;
  font-size: 10px;
  font-variant-numeric: tabular-nums;
}

/* 新微信式历史消息列表 */
.chat-search__list {
  display: grid;
  gap: 2px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.chat-search__item {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  align-items: start;
  gap: 12px;
  width: 100%;
  padding: 11px 10px;
  text-align: left;
  border: 1px solid transparent;
  border-bottom-color: color-mix(in srgb, var(--portal-hairline, var(--screen-border-hairline)) 65%, transparent);
  border-radius: 8px;
  background: transparent;
  color: inherit;
  cursor: pointer;
  transition: background-color 140ms ease, border-color 140ms ease;
}
.chat-search__item:hover,
.chat-search__item:focus-visible {
  background: var(--portal-soft, var(--screen-bg-soft));
  border-color: var(--portal-hairline, var(--screen-border-hairline));
}
.chat-search__avatar {
  margin-top: 2px;
}
.chat-search__item-copy {
  min-width: 0;
  display: grid;
  gap: 5px;
}
.chat-search__item-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}
.chat-search__item-head strong {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--portal-muted, var(--screen-text-secondary));
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.chat-search__item-head time {
  flex: none;
  font-size: 11.5px;
  font-variant-numeric: tabular-nums;
  color: var(--portal-muted, var(--screen-text-secondary));
  opacity: .85;
}
.chat-search__item-main {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  min-width: 0;
}
.chat-search__item-content {
  flex: 1 1 auto;
  min-width: 0;
}
.chat-search__item-text {
  margin: 0;
  font-size: 14px;
  line-height: 1.55;
  color: var(--portal-text, var(--screen-text-primary));
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}
.chat-search__item-text mark,
.chat-search__item-file mark,
.chat-search__item-link-title mark,
.chat-search__item-link-url mark {
  padding: 0 2px;
  border-radius: 3px;
  background: color-mix(in srgb, var(--portal-accent, var(--screen-color-primary)) 22%, transparent);
  color: var(--portal-accent, var(--screen-color-primary));
  font-weight: 600;
}
.chat-search__item-photo-wrap {
  margin-top: 2px;
}
.chat-search__item-photo {
  display: block;
  max-width: 168px;
  max-height: 168px;
  border-radius: 8px;
  object-fit: cover;
  border: 1px solid var(--portal-hairline, var(--screen-border-hairline));
  background: var(--portal-soft, var(--screen-bg-soft));
}
.chat-search__item-media-fallback,
.chat-search__item-file,
.chat-search__item-media {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13.5px;
  color: var(--portal-text, var(--screen-text-primary));
}
.chat-search__item-notice {
  display: flex;
  align-items: baseline;
  gap: 7px;
  min-width: 0;
}
.chat-search__notice-tag {
  flex: none;
  padding: 1px 7px;
  border-radius: 4px;
  font-size: 11px;
  font-weight: 600;
  color: var(--portal-accent, var(--screen-color-primary));
  background: var(--portal-accent-soft, var(--screen-color-primary-soft));
}
.chat-search__item-link-card {
  display: grid;
  gap: 2px;
  min-width: 0;
}
.chat-search__item-link-title {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-width: 0;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--portal-text, var(--screen-text-primary));
}
.chat-search__item-link-title span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.chat-search__item-link-url {
  font-size: 12px;
  color: var(--portal-muted, var(--screen-text-secondary));
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.chat-search__jump {
  flex: none;
  align-self: center;
  padding: 3px 9px;
  border-radius: 5px;
  font-size: 12px;
  font-weight: 500;
  color: var(--portal-accent, var(--screen-color-primary));
  background: var(--portal-accent-soft, var(--screen-color-primary-soft));
  opacity: 0;
  white-space: nowrap;
  transition: opacity 140ms ease;
}
.chat-search__item:hover .chat-search__jump,
.chat-search__item:focus-visible .chat-search__jump {
  opacity: 1;
}

.chat-search__more {
  display: flex;
  justify-content: center;
  padding-top: 12px;
}

html[data-portal-theme='tech'] .chat-search__bar,
html[data-portal-theme='tech'] .chat-search__tabs button {
  border-radius: 7px;
}

@media (max-width: 600px) {
  .chat-search__bar {
    min-height: 44px;
    padding: 0 10px 0 12px;
  }
  .chat-search__input {
    font-size: 16px;
  }
  .chat-search__tabs {
    flex-wrap: nowrap;
    overflow-x: auto;
    scrollbar-width: none;
    -webkit-overflow-scrolling: touch;
    padding-bottom: 10px;
  }
  .chat-search__tabs::-webkit-scrollbar {
    display: none;
  }
  .chat-search__tabs button {
    flex: 0 0 auto;
    min-height: 36px;
    padding: 0 12px;
    white-space: nowrap;
  }
  .chat-search__body {
    max-height: min(64dvh, 520px);
  }
  .chat-search__media-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 5px;
  }
  .chat-search__item {
    padding: 10px 8px;
    gap: 9px;
  }
  .chat-search__jump {
    display: none;
  }
  .chat-search__tip {
    display: none;
  }
}
</style>
