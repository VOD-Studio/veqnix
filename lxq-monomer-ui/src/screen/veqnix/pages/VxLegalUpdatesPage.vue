<template>
  <div class="vx-page vx-legal-page">
    <VxTopBar mode="detail" :title="pageTitle" :edge-fade="edgeFade" />

    <!-- ==================== 版本札记 ==================== -->
    <template v-if="tab === 'updates'">
      <div class="vx-card-hero vx-ver-hero">
        <VxGlassIcon name="update" :size="56" />
        <div class="vx-vh-copy">
          <strong class="vx-headline">veqnix {{ currentVersionLabel }}</strong>
          <span class="vx-caption">持续打磨每一次互动与体验</span>
        </div>
        <button type="button" class="vx-btn-soft sm vx-tap" @click="runCheck">检查更新</button>
      </div>

      <div v-if="release.loading && !release.notes.length" class="vx-skel-col">
        <div v-for="i in 3" :key="i" class="vx-skel" style="height: 112px; border-radius: 24px;"></div>
      </div>

      <div v-else-if="release.notes.length" class="vx-notes-list">
        <article v-for="note in release.notes" :key="note.version" class="vx-card vx-note-card">
          <div class="vx-note-head">
            <strong class="vx-row-title">v{{ note.version }}</strong>
            <span class="vx-caption">{{ note.releaseDate || note.publishedAt || '' }}</span>
          </div>
          <h3 v-if="note.title" class="vx-callout" style="color: var(--ink); font-weight: 600; margin: 6px 0 8px;">{{ note.title }}</h3>
          <ul v-if="Array.isArray(note.items) && note.items.length" class="vx-note-items">
            <li v-for="(line, i) in note.items" :key="i" class="vx-callout">{{ typeof line === 'string' ? line : (line.text || line.title) }}</li>
          </ul>
          <p v-else-if="note.content || note.summary" class="vx-callout vx-note-text">{{ note.content || note.summary }}</p>
        </article>
      </div>

      <VxStateView v-else icon="update" :icon-size="132" title="暂无更新札记" desc="有新版本发布时会记录在这里" />
    </template>

    <!-- ==================== 隐私政策 / 用户服务协议 ==================== -->
    <template v-else>
      <div v-if="policyLoading" class="vx-skel-col">
        <div class="vx-skel" style="height: 28px; width: 60%;"></div>
        <div class="vx-skel" style="height: 360px; border-radius: 26px; margin-top: 14px;"></div>
      </div>

      <div v-else-if="policyParagraphs.length" class="vx-card vx-policy-card">
        <template v-for="(blk, i) in policyParagraphs" :key="i">
          <h2 v-if="blk.heading" class="vx-policy-h">{{ blk.text }}</h2>
          <p v-else class="vx-body vx-policy-p">{{ blk.text }}</p>
        </template>
      </div>

      <VxStateView
        v-else
        :icon="tab === 'privacy' ? 'shield' : 'terms'"
        :icon-size="136"
        title="正文暂时加载失败"
        desc="稍后再试，或在浏览器访问官网查阅"
        primary-label="重试"
        @primary="loadPolicy"
      />
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useReleaseStore } from '@/screen/app/store/release'
import { appVersion, checkUpdate } from '@/screen/shared/native'
import { fetchPolicyHtml } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxStateView from '../components/VxStateView.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const release = useReleaseStore()

const tab = computed(() => String(route.query.tab || 'updates'))
const pageTitle = computed(() => {
  if (tab.value === 'privacy') return '隐私政策'
  if (tab.value === 'terms') return '用户服务协议'
  return '版本札记'
})

const currentVersionLabel = computed(() => {
  const v = appVersion || release.currentVersion || release.latestVersion || ''
  return v ? (v.startsWith('v') ? v : `v${v}`) : ''
})

const policyLoading = ref(false)
const policyParagraphs = ref([])

function extractBlocksFromHtml(html) {
  try {
    const doc = new DOMParser().parseFromString(html, 'text/html')
    const root = doc.querySelector('main, article, .policy, body') || doc.body
    const nodes = root.querySelectorAll('h1, h2, h3, p, li')
    const out = []
    nodes.forEach((el) => {
      const text = el.textContent?.replace(/\s+/g, ' ').trim()
      if (!text) return
      out.push({ heading: /^H[123]$/.test(el.tagName), text })
    })
    return out
  } catch {
    return []
  }
}

async function loadPolicy() {
  policyLoading.value = true
  policyParagraphs.value = []
  try {
    const html = await fetchPolicyHtml(tab.value === 'privacy' ? '/privacy' : '/terms')
    policyParagraphs.value = extractBlocksFromHtml(html)
  } catch {
    policyParagraphs.value = []
  } finally {
    policyLoading.value = false
  }
}

async function runCheck() {
  try {
    const res = await checkUpdate()
    if (!res?.hasUpdate) feedback.info('当前已经是最新版本')
  } catch {
    feedback.info('当前已经是最新版本')
  }
}

async function init() {
  if (tab.value === 'updates') {
    await release.load().catch(() => {})
    if (release.latestUnread?.version) release.ack(release.latestUnread.version)
  } else {
    await loadPolicy()
  }
}

onMounted(init)
watch(tab, init)
</script>

<style scoped>
.vx-skel-col {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-ver-hero {
  padding: 18px;
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 20px;
}

.vx-vh-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.vx-notes-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-note-card {
  padding: 18px 20px;
}

.vx-note-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
}

.vx-note-items {
  margin: 0;
  padding-left: 18px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  color: var(--ink);
}

.vx-note-text {
  margin: 8px 0 0;
  color: var(--ink);
  white-space: pre-wrap;
}

.vx-policy-card {
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-policy-h {
  margin: 10px 0 2px;
  font-size: 18px;
  line-height: 24px;
  font-weight: 700;
  color: var(--ink);
}

.vx-policy-p {
  margin: 0;
  color: var(--ink);
  line-height: 26px;
}
</style>
