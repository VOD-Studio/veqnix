<template>
  <div class="activities">
    <div class="group-drawer__activity-filters" role="tablist" aria-label="动态分类">
      <button v-for="tab in ACTIVITY_TABS" :key="tab.value" type="button" role="tab"
              :aria-selected="activityCategory === tab.value"
              :class="{ 'is-active': activityCategory === tab.value }"
              @click="selectActivityCategory(tab.value)">
        {{ tab.label }}
      </button>
      <button type="button" class="group-drawer__activity-refresh" aria-label="刷新动态"
              :disabled="activityLoading" @click="loadActivities(1)">
        <AppIcon name="refresh" :size="14" />
      </button>
    </div>
    <div class="group-drawer__activity-list">
      <p v-if="activityLoading && !activityItems.length" class="group-drawer__hint">正在加载历史动态…</p>
      <p v-else-if="activityError" class="group-drawer__hint">{{ activityError }}</p>
      <ol v-else-if="activityItems.length" class="group-drawer__timeline">
        <li v-for="item in activityItems" :key="item.msgId" class="group-drawer__timeline-item">
          <span class="group-drawer__timeline-dot" aria-hidden="true"></span>
          <div class="group-drawer__timeline-body">
            <div class="group-drawer__timeline-meta">
              <em class="group-drawer__timeline-tag">{{ activityTagOf(item) }}</em>
              <time>{{ formatActivityTime(item.sendTime) }}</time>
            </div>
            <p class="group-drawer__timeline-text">{{ formatActivityText(item) }}</p>
          </div>
        </li>
      </ol>
      <p v-else class="group-drawer__hint">暂无历史动态记录</p>
      <button v-if="activityHasMore" type="button" class="group-drawer__more"
              :disabled="activityLoading" @click="loadActivities(activityPage + 1)">
        {{ activityLoading ? '加载中…' : '加载更多动态' }}
      </button>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useImStore } from '@/screen/app/store/im'
import { formatGroupNotice, groupNoticeTag, parseGroupNotice } from '@/screen/entities/im/groupNotice'
import { fetchImGroupActivities } from '@/screen/entities/im/api'

const props = defineProps({ groupId: { type: [Number, String], required: true }, currentUserId: [Number, String] })
const im = useImStore()
const ACTIVITY_TABS = [
  { value: 'all', label: '全部' },
  { value: 'member', label: '成员变动' },
  { value: 'manage', label: '资料与管理' }
]
const activityCategory = ref('all')
const activityItems = ref([])
const activityLoading = ref(false)
const activityError = ref('')
const activityPage = ref(1)
const activityHasMore = ref(false)
let activityRequestId = 0

function activityTagOf(item) {
  return groupNoticeTag(parseGroupNotice(item?.content)?.action)
}

function formatActivityText(item) {
  return formatGroupNotice(item?.content, {
    currentUserId: props.currentUserId,
    resolveName: (id, fallback) => im.groupDisplayName(props.groupId, id, fallback)
  })
}

function formatActivityTime(raw) {
  if (!raw) return ''
  const date = new Date(String(raw).replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return String(raw)
  const pad = (n) => String(n).padStart(2, '0')
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

async function loadActivities(page = 1) {
  if (!props.groupId) return
  const reqId = ++activityRequestId
  activityLoading.value = true
  activityError.value = ''
  try {
    const res = await fetchImGroupActivities(props.groupId, {
      category: activityCategory.value,
      pageNum: page,
      pageSize: 30
    })
    if (reqId !== activityRequestId) return
    const records = Array.isArray(res?.records) ? res.records : []
    activityItems.value = page === 1 ? records : [...activityItems.value, ...records]
    activityPage.value = Number(res?.pageNum || page)
    activityHasMore.value = Boolean(res?.hasMore)
  } catch {
    if (reqId !== activityRequestId) return
    activityError.value = '无法读取历史动态，请点击刷新重试。'
  } finally {
    if (reqId === activityRequestId) activityLoading.value = false
  }
}

function selectActivityCategory(category) {
  if (activityCategory.value === category && activityItems.value.length) return
  activityCategory.value = category
  loadActivities(1)
}

onMounted(() => loadActivities())
</script>
<style scoped>
.activities { display:flex; flex-direction:column; height:100%; }
.group-drawer__activity-refresh { margin-left:auto; }
.group-drawer__hint { text-align:center; color:var(--screen-text-secondary); }
.group-drawer__more { width:100%; min-height:44px; color:var(--screen-text-primary); }
.group-drawer__activity-refresh { display:grid;width:30px;height:30px;place-items:center;color:var(--screen-text-secondary);background:transparent;border:0;border-radius:6px;cursor:pointer; }
.group-drawer__activity-refresh:hover { color:var(--screen-text-primary);background:var(--screen-bg-hover); }
.group-drawer__activity-filters { display:flex;gap:6px;padding:0 0 8px;flex-wrap:wrap;border-bottom:1px solid var(--screen-border-hairline); }
.group-drawer__activity-filters button {
  padding:4px 8px;
  min-height:36px;
  color:var(--screen-text-secondary);
  background:transparent;
  border:1px solid var(--screen-border-hairline);
  border-radius:999px;
  font-size:13px;
  font-weight:600;
  cursor:pointer;
}
.group-drawer__activity-filters button.is-active {
  color:var(--portal-accent-on,var(--portal-on-primary));
  background:var(--portal-accent);
  border-color:transparent;
}
.group-drawer__activity-list { min-height:0;flex:1;padding:12px 14px 18px;overflow-y:auto;overscroll-behavior:contain; }
.group-drawer__timeline { position:relative;margin:0;padding:0 0 0 14px;list-style:none;border-inline-start:1px solid var(--screen-border-hairline); }
.group-drawer__timeline-item { position:relative;padding:0 0 14px 8px; }
.group-drawer__timeline-item:last-child { padding-bottom:0; }
.group-drawer__timeline-dot {
  position:absolute;
  top:5px;
  left:-19px;
  width:9px;
  height:9px;
  border-radius:50%;
  background:var(--portal-accent,var(--screen-color-primary));
  box-shadow:0 0 0 2px var(--screen-bg-card,#fffaf0);
}
.group-drawer__timeline-body { padding:12px; border:1px solid var(--portal-hairline); border-radius:14px; background:var(--portal-surface); }
.group-drawer__timeline-meta { flex-wrap:wrap; display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:3px; }
.group-drawer__timeline-tag {
  padding:1px 6px;
  border-radius:4px;
  font-size:12px;
  font-style:normal;
  font-weight:700;
  color:var(--screen-text-primary);
  background:var(--portal-accent-soft,rgba(145,61,48,.1));
}
.group-drawer__timeline-meta time { color:var(--screen-text-muted);font-family:var(--portal-mono,var(--screen-font-numeric));font-size:12px; }
.group-drawer__timeline-text { margin:0;color:var(--screen-text-primary);font-size:14px;line-height:1.55;overflow-wrap:anywhere; }
html[data-portal-theme='tech'] .group-drawer__timeline-dot { border-radius:2px;transform:rotate(45deg); }
</style>
