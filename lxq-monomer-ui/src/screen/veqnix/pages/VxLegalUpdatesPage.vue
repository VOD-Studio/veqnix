<template>
  <div :class="policyKey ? 'vx-legal-page' : 'vx-page vx-legal-page'">
    <VxTopBar v-if="!policyKey" mode="detail" :title="pageTitle" back-label="返回我的" :edge-fade="edgeFade" />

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

      <div v-if="release.loading && !release.loaded" class="vx-skel-col" role="status" aria-label="正在加载更新日志">
        <div v-for="i in 3" :key="i" class="vx-skel" style="height: 112px; border-radius: 24px;"></div>
      </div>

      <VxStateView
        v-else-if="release.error && !release.loaded"
        icon="update"
        :icon-size="128"
        title="更新日志暂时无法加载"
        desc="请检查网络连接后重新尝试"
        primary-label="重新加载"
        @primary="release.load({ force: true })"
      />

      <div v-else-if="release.notes.length" class="vx-notes-list">
        <article v-for="(note,index) in release.notes" :key="note.version" class="vx-card vx-note-card">
          <div class="vx-note-head">
            <div class="vx-note-ver">
              <strong class="vx-row-title">v{{ note.version }}</strong>
              <span v-if="note.version === release.currentVersion" class="vx-note-badge is-cur">当前</span>
              <span v-if="!note.read" class="vx-note-badge is-new">新</span>
            </div>
            <time v-if="note.releasedAt" :datetime="releaseDateTime(note.releasedAt)" class="vx-caption">{{ releaseDateTime(note.releasedAt) }}</time>
          </div>
          <details :open="index === 0 || note.version === release.currentVersion">
            <summary class="vx-callout vx-note-title" style="min-height:44px;padding-block:12px">{{ note.title || '查看更新详情' }}</summary>
            <VxLegacy>
              <ReleaseNoteBody :note="note" compact />
            </VxLegacy>
          </details>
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
        <a v-if="publicSiteConfig.contactEmail && publicSiteConfig.contactEmail !== 'contact@example.com'" :href="'mailto:' + publicSiteConfig.contactEmail">{{ publicSiteConfig.contactEmail }}</a>
        <details class="chapters">
          <summary>章节目录</summary>
          <template v-for="(block,index) in policyParagraphs" :key="index">
            <button v-if="block.heading" type="button" @click="gotoChapter(index)">{{ block.text }}</button>
          </template>
        </details>
        <template v-for="(blk, i) in policyParagraphs" :key="i">
          <h2 v-if="blk.heading" :id="'policy-part-' + i" tabindex="-1" class="vx-policy-h">{{ blk.text }}</h2>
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
import ReleaseNoteBody from '@/screen/features/release/ReleaseNoteBody.vue'
import { appVersion, checkUpdate } from '@/screen/shared/native'
import { publicSiteConfig, loadPublicSiteConfig } from '@/screen/shared/siteConfig'
import { fetchPolicyHtml } from '../api'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxStateView from '../components/VxStateView.vue'
import VxLegacy from '../components/VxLegacy.vue'

const props = defineProps({ policyKey: String, edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const release = useReleaseStore()

const tab = computed(() => String(props.policyKey || route.query.tab || 'updates'))
const pageTitle = computed(() => {
  if (tab.value === 'privacy') return '隐私政策'
  if (tab.value === 'terms') return '用户服务协议'
  return '版本札记'
})

const currentVersionLabel = computed(() => {
  const v = appVersion || release.currentVersion || release.latestVersion || ''
  return v ? (v.startsWith('v') ? v : `v${v}`) : ''
})

function releaseDateTime(value) {
  const raw = String(value || '').trim()
  if (!raw) return ''
  return /^\d{4}-\d{2}-\d{2}$/.test(raw) ? `${raw} 00:00:00` : raw
}

function gotoChapter(index) {
  const target=document.getElementById('policy-part-'+index)
  target?.focus({preventScroll:true})
  target?.scrollIntoView({block:'start'})
}
const policyLoading = ref(false)
const policyParagraphs = ref([])

function extractBlocksFromHtml(html) {
  try {
    const doc = new DOMParser().parseFromString(html, 'text/html')
    const root = doc.querySelector('main, article, .policy, body') || doc.body
    const nodes = root.querySelectorAll('h2, h3, p, li')
    const out = []
    nodes.forEach((el) => {
      if (el.closest('nav') || el.matches('li:has(p)')) return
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
    await loadPublicSiteConfig()
    const html = await fetchPolicyHtml(tab.value === 'privacy' ? '/privacy' : '/terms')
    const email = publicSiteConfig.contactEmail
    const hasEmail = email && email !== 'contact@example.com'
    const text = hasEmail ? html : html.replace('如已无法登录，也可以通过该邮箱联系。', '')
    policyParagraphs.value = extractBlocksFromHtml(text.replaceAll('contact@example.com', hasEmail ? email : '请通过站内消息联系管理员'))
  } catch {
    policyParagraphs.value = []
  } finally {
    policyLoading.value = false
  }
}

function runCheck() {
  // 检查更新由原生容器直接处理结果弹窗，不再误弹“已是最新”
  checkUpdate()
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
.chapters {padding-block:14px;border-bottom:1px solid var(--line)}
.chapters button {display:block;text-align:left;color:var(--on);min-height:45px}
.vx-policy-h {scroll-margin-top:calc(86px + var(--vx-safe-top))}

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

.vx-note-ver {
  display: flex;
  align-items: center;
  gap: 6px;
}

.vx-note-badge {
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 700;
}

.vx-note-badge.is-cur {
  background: var(--own);
  color: var(--on);
}

.vx-note-badge.is-new {
  background: var(--solid);
  color: var(--solidT);
}

.vx-note-title {
  color: var(--ink);
  font-weight: 600;
  margin: 6px 0 10px;
}

.vx-policy-card {
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-policy-h {
  margin: 8px 0 2px;
  font-size: 17px;
  line-height: 24px;
  font-weight: 700;
  color: var(--ink);
}

.vx-policy-p {
  margin: 0;
  color: var(--sub);
}
</style>
