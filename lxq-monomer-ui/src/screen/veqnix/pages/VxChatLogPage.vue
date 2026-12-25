<template>
  <div class="vx-page is-inner vx-chatlog">
    <VxTopBar title="聊天记录" back-label="返回" :edge-fade="edgeFade" @back="goBack('/chat')">
      <template #right>
        <VxGlass tag="button" type="button" class="vx-top-circle vx-tap" :radius="23" aria-label="按关键词搜" @click="searchOpen = !searchOpen">
          <VxIcon name="search" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <div v-if="searchOpen" class="vx-field" style="margin-bottom: 12px;">
      <VxIcon name="search" :size="18" style="color: var(--sub);" />
      <input v-model.trim="keyword" type="search" placeholder="在当前会话里找消息" />
      <button v-if="keyword" type="button" @click="keyword = ''"><VxIcon name="circle-x" :size="18" style="color: var(--sub);" /></button>
    </div>

    <!-- 4 个分类胶囊（照片 / 文件 / 链接 / 群动态） -->
    <div class="vx-chips vx-cl-chips">
      <button
        v-for="tab in tabs"
        :key="tab.key"
        type="button"
        class="vx-chip is-card"
        :class="{ 'is-active': activeTab === tab.key }"
        @click="activeTab = tab.key"
      >
        {{ tab.label }}
      </button>
    </div>

    <div v-if="loading" class="vx-cl-skel">
      <div class="vx-skel" style="height: 200px; border-radius: 20px;"></div>
      <div class="vx-skel" style="height: 120px; border-radius: 20px;"></div>
    </div>

    <!-- 照片网格（1:1 复刻 AppChatLog） -->
    <template v-else-if="activeTab === 'media'">
      <div v-if="mediaItems.length" class="vx-media-grid">
        <button
          v-for="(m, i) in mediaItems"
          :key="m.id || i"
          type="button"
          class="vx-media-cell vx-tap"
          :class="{ 'is-wide': i === 0 && mediaItems.length >= 3 }"
          @click="lightboxUrl = m.url"
        >
          <img :src="m.url" alt="" />
        </button>
      </div>
      <VxStateView v-else icon="photo" :icon-size="140" title="还没有照片" desc="群里发过的照片都会整理在这里" />
    </template>

    <!-- 文件列表 -->
    <template v-else-if="activeTab === 'file'">
      <div v-if="fileItems.length" class="vx-cl-list">
        <div v-for="(f, i) in fileItems" :key="f.id || i" class="vx-card vx-cl-card">
          <VxGlassIcon name="file" :size="38" />
          <div style="flex: 1; min-width: 0;">
            <div class="vx-row-title vx-ellipsis">{{ f.name }}</div>
            <div class="vx-caption">{{ f.meta }}</div>
          </div>
        </div>
      </div>
      <VxStateView v-else icon="file" :icon-size="140" title="还没有文件" desc="大家发过的文档和压缩包会收在这里" />
    </template>

    <!-- 链接列表 -->
    <template v-else-if="activeTab === 'link'">
      <div v-if="linkItems.length" class="vx-cl-list">
        <a
          v-for="(l, i) in linkItems"
          :key="l.id || i"
          :href="l.href"
          target="_blank"
          rel="noopener noreferrer"
          class="vx-card vx-cl-card vx-tap"
        >
          <span class="vx-link-badge"><VxIcon name="link" :size="20" /></span>
          <div style="flex: 1; min-width: 0;">
            <div class="vx-row-title vx-ellipsis">{{ l.text }}</div>
            <div class="vx-caption vx-ellipsis">{{ l.href }}</div>
          </div>
        </a>
      </div>
      <VxStateView v-else icon="chat" :icon-size="140" title="还没有链接" desc="聊天里发过的网页链接会收在这里" />
    </template>

    <!-- 群动态 -->
    <template v-else>
      <div v-if="activities.length" class="vx-group-card vx-act-card">
        <div v-for="(a, i) in activities" :key="a.id || i" class="vx-act-row">
          <div class="vx-body">{{ a.content || a.summary || a.detail }}</div>
          <div class="vx-caption">{{ formatTime(a.createTime) }}</div>
        </div>
      </div>
      <VxStateView v-else icon="horn" :icon-size="140" title="还没有群动态" desc="群成员变动、公告和管理记录都会留在这里" />
    </template>

    <!-- 全屏图片预览 -->
    <div v-if="lightboxUrl" class="vx-lightbox" @click="lightboxUrl = ''">
      <img :src="lightboxUrl" alt="" />
    </div>
  </div>
</template>

<script setup>
import { computed, inject, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { fetchImGroupActivities, searchImGroupMessages, searchImMessages } from '@/screen/entities/im/api'
import { parseAttachmentContent, resolveMediaUrl } from '@/screen/entities/im/media'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxStateView from '../components/VxStateView.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const goBack = inject('vx-go-back', () => {})
const route = useRoute()

const groupId = computed(() => route.query.groupId ? Number(route.query.groupId) : 0)
const conversationId = computed(() => route.query.conversationId ? Number(route.query.conversationId) : 0)

const tabs = computed(() => [
  { key: 'media', label: '照片' },
  { key: 'file', label: '文件' },
  { key: 'link', label: '链接' },
  ...(groupId.value ? [{ key: 'activity', label: '群动态' }] : [])
])

const activeTab = ref('media')
const searchOpen = ref(false)
const keyword = ref('')
const loading = ref(true)
const rawMessages = ref([])
const activities = ref([])
const lightboxUrl = ref('')

const mediaItems = computed(() => {
  const out = []
  for (const m of rawMessages.value) {
    const raw = String(m.content || '')
    try {
      const parsed = JSON.parse(raw)
      if (parsed?.url) out.push({ id: m.msgId, url: resolveMediaUrl(parsed.url) })
      else if (Array.isArray(parsed?.images)) {
        parsed.images.forEach((im, idx) => {
          if (im?.url) out.push({ id: `${m.msgId}-${idx}`, url: resolveMediaUrl(im.url) })
        })
      }
    } catch {
      if (raw.startsWith('/file/statics/') || raw.startsWith('/statics/')) {
        out.push({ id: m.msgId, url: resolveMediaUrl(raw) })
      }
    }
  }
  return out
})

const fileItems = computed(() => rawMessages.value.map((m) => {
  const att = parseAttachmentContent(m.content)
  return {
    id: m.msgId,
    name: att?.name || '附件文件',
    meta: [att?.size ? `${Math.max(1, Math.round(att.size / 1024))} KB` : '', formatTime(m.createTime)].filter(Boolean).join(' · ')
  }
}))

const linkItems = computed(() => {
  const out = []
  for (const m of rawMessages.value) {
    const hit = String(m.content || '').match(/https?:\/\/[^\s<>"]+/)
    if (hit) out.push({ id: m.msgId, text: String(m.content).slice(0, 64), href: hit[0] })
  }
  return out
})

function formatTime(v) {
  if (!v) return ''
  const d = new Date(v)
  if (Number.isNaN(d.getTime())) return ''
  return `${d.getMonth() + 1}/${d.getDate()} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

async function load() {
  loading.value = true
  try {
    if (activeTab.value === 'activity' && groupId.value) {
      const res = await fetchImGroupActivities(groupId.value, { pageSize: 40 })
      activities.value = res?.records || res?.items || (Array.isArray(res) ? res : [])
    } else if (groupId.value) {
      const res = await searchImGroupMessages(groupId.value, { category: activeTab.value, keyword: keyword.value || undefined, pageSize: 40 })
      rawMessages.value = res?.records || res?.items || (Array.isArray(res) ? res : [])
    } else if (conversationId.value) {
      const res = await searchImMessages({ conversationId: conversationId.value, category: activeTab.value, keyword: keyword.value || undefined, pageSize: 40 })
      rawMessages.value = res?.records || res?.items || (Array.isArray(res) ? res : [])
    }
  } catch {
    rawMessages.value = []
    activities.value = []
  } finally {
    loading.value = false
  }
}

watch([activeTab, keyword], load)
onMounted(load)
</script>

<style scoped>
.vx-top-circle {
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-cl-chips {
  margin-bottom: 16px;
}

.vx-cl-skel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-media-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.vx-media-cell {
  aspect-ratio: 1;
  border-radius: 18px;
  overflow: hidden;
  background: var(--fill);
}

.vx-media-cell.is-wide {
  grid-column: span 2;
  grid-row: span 2;
}

.vx-media-cell img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-cl-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-cl-card {
  padding: 14px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-link-badge {
  width: 40px;
  height: 40px;
  border-radius: 14px;
  background: var(--btn);
  color: var(--btnT);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-act-card {
  padding: 8px 18px;
}

.vx-act-row {
  padding: 12px 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.vx-lightbox {
  position: fixed;
  inset: 0;
  z-index: 120;
  background: rgba(0, 0, 0, .88);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.vx-lightbox img {
  max-width: 100%;
  max-height: 100%;
  border-radius: 16px;
}
</style>
