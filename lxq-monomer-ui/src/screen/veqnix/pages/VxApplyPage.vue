<template>
  <div class="vx-page vx-apply-page">
    <!-- ==================== 1. 投递成功 ==================== -->
    <template v-if="mode === 'done'">
      <VxTopBar mode="detail" title="投递成功">
        <template #left>
          <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="关闭" @click="router.replace('/jobs')">
            <VxIcon name="x" :size="20" />
          </VxGlass>
        </template>
      </VxTopBar>

      <div class="vx-done-stage">
        <div class="vx-done-art">
          <VxGlassIcon name="job" :size="136" />
          <span class="vx-done-badge"><VxIcon name="check" :size="22" /></span>
        </div>

        <h1 class="vx-headline vx-done-title">投出去了</h1>
        <p class="vx-callout vx-done-sub">AI 正在分析你的简历，几分钟内会有第一步结果</p>

        <div class="vx-card vx-done-card">
          <div class="vx-done-card-head">
            <VxGlassIcon name="progress" :size="40" />
            <div>
              <strong class="vx-row-title">{{ doneHeadline }}</strong>
              <div class="vx-caption">筛选结果也会同步发到你的邮箱</div>
            </div>
          </div>

          <div class="vx-done-link-box">
            <span class="vx-caption">你的专属进度链接</span>
            <p class="vx-done-url">{{ progressUrl }}</p>
          </div>

          <button type="button" class="vx-btn-soft lg vx-tap" style="width: 100%;" @click="copyFlowLink">
            {{ copied ? '已复制' : '复制进度链接' }}
          </button>
        </div>

        <button type="button" class="vx-btn-solid vx-done-cta vx-tap" @click="router.replace(`/flow/${flowId}`)">
          立即查看进度
        </button>
      </div>
    </template>

    <!-- ==================== 2. 我的投递列表 + 按编号查询 ==================== -->
    <template v-else>
      <VxTopBar mode="detail" title="投递进度" :edge-fade="edgeFade" />

      <div v-if="listLoading" class="vx-skel-col">
        <div v-for="i in 3" :key="i" class="vx-skel" style="height: 82px; border-radius: 22px;"></div>
      </div>

      <template v-else>
        <section v-if="myFlows.length" class="vx-flows-sec">
          <h2 class="vx-section-title">我的投递</h2>
          <div class="vx-flow-list">
            <button
              v-for="item in myFlows"
              :key="item.flowId"
              type="button"
              class="vx-card vx-flow-item vx-tap"
              @click="router.push(`/flow/${item.flowId}`)"
            >
              <VxGlassIcon name="progress" :size="40" />
              <div class="vx-fi-copy">
                <strong class="vx-row-title">{{ item.targetPosition || '投递记录' }}</strong>
                <span class="vx-caption">
                  {{ statusLabel(item.status) }}<template v-if="item.currentNode"> · {{ nodeLabel(item.currentNode) }}</template>
                </span>
              </div>
              <VxIcon name="chevron-right" :size="18" class="vx-sub-ic" />
            </button>
          </div>
        </section>

        <VxStateView
          v-else-if="!auth.isLoggedIn"
          icon="progress"
          :icon-size="128"
          title="登录后自动同步你的投递"
          desc="也可以在下面直接粘贴进度链接或编号查询"
        />

        <!-- 粘贴编号 / 链接查询（J11：extractFlowId 严格校验 + #progress-error + aria-invalid） -->
        <section class="vx-lookup-sec">
          <h2 class="vx-section-title">查询投递进度</h2>
          <form class="vx-card vx-lookup-card" novalidate @submit.prevent="lookupFlow">
            <label for="progress-input" class="vx-caption">进度链接 / 流程编号</label>
            <input
              id="progress-input"
              ref="lookupInputRef"
              v-model.trim="lookupInput"
              type="text"
              autocomplete="off"
              autocapitalize="none"
              spellcheck="false"
              enterkeyhint="search"
              placeholder="粘贴完整链接，或输入流程编号"
              class="vx-field"
              :class="{ 'is-error': lookupError }"
              :aria-invalid="Boolean(lookupError)"
              :aria-describedby="lookupError ? 'progress-error' : undefined"
              @input="lookupError = ''"
            />
            <p v-if="lookupError" id="progress-error" class="vx-field-err" role="alert">{{ lookupError }}</p>
            <button type="submit" class="vx-btn-solid" style="width: 100%;" :disabled="opening">
              {{ opening ? '正在查询…' : '查询进度' }}
            </button>
          </form>
        </section>
      </template>
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { FLOW_NODES, FLOW_STATUS_TEXT } from '@/screen/entities/flow/nodes'
import { copyText } from '@/utils/clipboard'
import { fetchMyApplicationFlows } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxStateView from '../components/VxStateView.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const mode = computed(() => (route.name === 'ApplySuccess' ? 'done' : 'list'))
const flowId = computed(() => String(route.params.flowId || ''))
const progressUrl = computed(() => `${window.location.origin}${import.meta.env.BASE_URL}flow/${flowId.value}`)
const doneHeadline = computed(() => [route.query.position, route.query.company].filter(Boolean).join(' · ') || '简历投递已收到')

const copied = ref(false)
const listLoading = ref(false)
const myFlows = ref([])
const lookupInput = ref('')
const lookupError = ref('')
const lookupInputRef = ref(null)
const opening = ref(false)

function statusLabel(s) { return FLOW_STATUS_TEXT[s] || s || '进行中' }
function nodeLabel(k) { return FLOW_NODES.find((n) => n.key === k)?.name || k }

function extractFlowId(raw) {
  if (!raw) return ''
  const match = raw.match(/\/flow\/([0-9a-zA-Z_-]+)/)
  if (match) return match[1]
  return /^[0-9a-zA-Z_-]{6,}$/.test(raw) ? raw : ''
}

async function copyFlowLink() {
  const ok = await copyText(progressUrl.value)
  if (ok) {
    copied.value = true
    feedback.success('进度链接已复制')
    window.setTimeout(() => { copied.value = false }, 2000)
  } else {
    feedback.error('未能复制，请手动选择进度链接复制')
  }
}

async function lookupFlow() {
  if (opening.value) return
  const id = extractFlowId(lookupInput.value)
  if (!id) {
    lookupError.value = lookupInput.value ? '无法识别此链接或编号，请检查后重试。' : '请输入进度链接或流程编号。'
    await nextTick()
    lookupInputRef.value?.focus()
    return
  }
  opening.value = true
  try {
    await router.push({ name: 'ScreeningFlow', params: { flowId: id } })
  } catch {
    lookupError.value = '暂时无法打开进度页面，请重试。'
  } finally {
    opening.value = false
  }
}

onMounted(async () => {
  if (mode.value !== 'list' || !auth.isLoggedIn) return
  listLoading.value = true
  try {
    const res = await fetchMyApplicationFlows()
    myFlows.value = Array.isArray(res) ? res : []
  } catch {
    myFlows.value = []
  } finally {
    listLoading.value = false
  }
})
</script>

<style scoped>
.vx-top-icon-btn { width: 44px; height: 44px; color: var(--ink); }
.vx-skel-col { display: flex; flex-direction: column; gap: 12px; }

.vx-done-stage {
  display: flex; flex-direction: column; align-items: center; text-align: center; padding-top: 16px;
}
.vx-done-art { position: relative; margin-bottom: 14px; }
.vx-done-badge {
  position: absolute; right: 6px; bottom: 8px; width: 40px; height: 40px; border-radius: 20px;
  background: var(--ok); color: #fff; display: flex; align-items: center; justify-content: center;
  box-shadow: 0 6px 16px rgba(0, 0, 0, .18);
}
.vx-done-title { margin: 0 0 6px; }
.vx-done-sub { margin: 0 0 20px; color: var(--sub); }
.vx-done-card { width: 100%; padding: 18px; text-align: left; display: flex; flex-direction: column; gap: 14px; margin-bottom: 14px; }
.vx-done-card-head { display: flex; align-items: center; gap: 12px; }
.vx-done-link-box { padding: 12px 14px; border-radius: 16px; background: var(--fill); display: flex; flex-direction: column; gap: 4px; }
.vx-done-url { margin: 0; font-size: 13px; color: var(--ink); word-break: break-all; user-select: all; }
.vx-done-cta { width: 100%; }

.vx-flows-sec { margin-bottom: 22px; }
.vx-flow-list { display: flex; flex-direction: column; gap: 10px; }
.vx-flow-item {
  width: 100%; padding: 14px 16px; display: flex; align-items: center; gap: 12px; text-align: left;
}
.vx-fi-copy { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 3px; }
.vx-sub-ic { color: var(--sub); flex: none; }

.vx-lookup-sec { margin-top: 8px; }
.vx-lookup-card { padding: 18px; display: flex; flex-direction: column; gap: 12px; }
.vx-field.is-error { box-shadow: inset 0 0 0 1.5px var(--err); }
</style>
