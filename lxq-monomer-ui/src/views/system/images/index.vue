<template>
  <div class="app-container image-library">
    <header>
      <h1>图片资源管理</h1>
      <el-button :icon="Refresh" :loading="loading" :disabled="!!pending" @click="refresh">刷新</el-button>
    </header>
    <el-alert v-if="stale" title="无法获取最新状态，请刷新后重试" type="error" show-icon :closable="false" />
    <el-skeleton v-if="!status && loading" animated :rows="6" />
    <template v-if="status">
      <div class="panels">
        <section>
          <header>
            <h2>缩略图生成</h2>
            <el-tag role="status" :type="status.paused ? 'warning' : status.running ? 'primary' : 'info'">
              {{ status.paused ? '已暂停' : status.running ? '进行中' : '空闲' }}
            </el-tag>
          </header>
          <dl class="counts">
            <div v-for="(label, key) in counts" :key="key">
              <dt>{{ label }}</dt>
              <dd :class="{ failure: key === 'failed' && status.failed }">{{ (status[key] ?? 0).toLocaleString() }}</dd>
            </div>
          </dl>
          <div class="progress">
            <span>任务进度</span>
            <progress v-if="status.planned" :value="status.processed" :max="status.planned" aria-label="任务进度" />
            <span>{{ status.planned ? status.processed + ' / ' + status.planned : status.running ? '正在扫描' : '暂无任务' }}</span>
          </div>
          <p v-if="status.lastError" class="failure" role="alert">{{ status.lastError }}</p>
          <div v-hasPermi="['system:images:manage']" class="actions">
            <el-button v-if="status.paused" type="primary" :disabled="locked" @click="run('resume')">继续</el-button>
            <el-button v-else-if="status.running" :disabled="locked" @click="run('pause')">暂停</el-button>
            <el-button v-else type="primary" :disabled="locked" @click="run('scan')">扫描补齐</el-button>
            <el-button :disabled="busy || !status.failed" @click="run('retry')">重试失败项</el-button>
            <el-button :disabled="busy" @click="run('rebuild')">全量重建</el-button>
          </div>
        </section>
        <section>
          <header>
            <h2>存储占用</h2>
            <span>缩略图合计 {{ formatBytes(status.sBytes + status.mBytes + status.lBytes) }}</span>
          </header>
          <dl class="sizes">
            <div v-for="(label, key) in sizes" :key="key">
              <dt>{{ label }}</dt>
              <dd class="bar" aria-hidden="true"><i :style="{ width: (100 * status[key] / largest) + '%' }" /></dd>
              <dd>
                {{ formatBytes(status[key]) }}
                <small v-if="key !== 'originalBytes' && status.originalBytes && status[key]">{{ difference(status[key]) }}</small>
              </dd>
            </div>
          </dl>
          <p v-if="status.missing || status.failed" class="note">按当前各档总量与原图总量比较，仍有图片未生成。</p>
        </section>
      </div>
      <section>
        <header><h2>近期失败记录</h2></header>
        <table v-if="status.errors?.length">
          <thead><tr><th scope="col">文件路径</th><th scope="col">失败原因</th></tr></thead>
          <tbody>
            <tr v-for="item in status.errors" :key="item.path">
              <td>{{ item.path }}</td><td>{{ item.error }}</td>
            </tr>
          </tbody>
        </table>
        <p v-else>暂无失败记录</p>
      </section>
    </template>
  </div>
</template>

<script setup name="Images">
import { Refresh } from '@element-plus/icons-vue'
import { ElMessageBox } from 'element-plus'
import { getImageStatus, manageImages } from '@/api/system/images'

const counts = { total: '图片总数', completed: '已生成', missing: '待补齐', failed: '失败', absent: '原图缺失' }
const sizes = { originalBytes: '原图', sBytes: 'S · 128 px', mBytes: 'M · 480 px', lBytes: 'L · 960 px' }
const status = ref(null)
const loading = ref(false)
const stale = ref(false)
const pending = ref('')
const locked = computed(() => !!pending.value || stale.value || loading.value)
const busy = computed(() => locked.value || status.value.running || status.value.paused)
const largest = computed(() => Math.max(1, ...Object.keys(sizes).map(key => status.value[key])))

function difference(bytes) {
  const change = Math.round((bytes / status.value.originalBytes - 1) * 1000) / 10
  if (!change) return '与原图相同'
  return (change < 0 ? '少 ' : '多 ') + Math.abs(change) + '%'
}

function formatBytes(bytes) {
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let unit = 0
  while (bytes >= 1024 && unit < units.length - 1) {
    bytes /= 1024
    unit++
  }
  return Number(bytes.toFixed(2)) + ' ' + units[unit]
}

let timer
let active = false
async function refresh() {
  if (loading.value || !active) return
  clearTimeout(timer)
  loading.value = true
  try {
    status.value = (await getImageStatus()).data
    stale.value = false
  } catch {
    stale.value = true
  } finally {
    loading.value = false
    if (active && !stale.value && status.value?.running && !status.value.paused) {
      timer = setTimeout(refresh, 3000)
    }
  }
}

async function run(action) {
  if (locked.value) return
  pending.value = action
  clearTimeout(timer)
  try {
    if (action === 'rebuild') {
      await ElMessageBox.confirm('将重新生成全部尺寸的缩略图，原图保持不变。此操作可能耗时较长。', '全量重建', {
        type: 'warning', confirmButtonText: '确认重建', cancelButtonText: '取消'
      })
    }
    await manageImages(action)
  } catch {
    // 请求失败由统一拦截器提示，取消确认时不提交。
  } finally {
    pending.value = ''
    await refresh()
  }
}

function start() {
  active = true
  refresh()
}
function stop() {
  active = false
  clearTimeout(timer)
}
onMounted(start)
onActivated(start)
onDeactivated(stop)
onBeforeUnmount(stop)
</script>

<style scoped>
.image-library {
  --gap: clamp(14px, 2vw, 24px);
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  align-content: start;
  gap: var(--gap);
  color: var(--admin-text);
  font-variant-numeric: tabular-nums;
}
header, .actions, .progress { display: flex; align-items: center; gap: 10px; }
header { justify-content: space-between; flex-wrap: wrap; }
h1, h2, dl, dd { margin: 0; }
h1 { font-size: 22px; }
h2 { font-size: 16px; }
header > span:not(.el-tag), dt, p, .progress, th { color: var(--admin-muted); font-size: 13px; }
.panels { display: grid; grid-template-columns: minmax(0, 1.2fr) minmax(0, 1fr); gap: var(--gap); }
section {
  min-width: 0;
  background: var(--admin-surface);
  border: 1px solid var(--admin-divider);
  border-radius: 10px;
  padding: var(--gap);
  overflow-wrap: anywhere;
}
.counts { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px; margin: 22px 0; }
.counts dd { font-size: clamp(18px, 1.9vw, 28px); font-weight: 600; margin-top: 6px; }
.failure { color: var(--el-color-danger); }
.progress { justify-content: space-between; }
progress { flex: 1; width: 0; height: 10px; accent-color: var(--admin-accent); }
.actions { flex-wrap: wrap; margin-top: 18px; }
.actions .el-button { margin: 0; }
.sizes { display: grid; gap: 20px; margin-top: 24px; }
.sizes div { display: grid; grid-template-columns: 78px 1fr 86px; align-items: center; gap: 8px; }
.sizes .bar, i { display: block; height: 7px; border-radius: 3px; background: var(--admin-selected); }
.sizes i { background: var(--admin-accent); }
.sizes div:first-child i { background: var(--admin-muted); }
.sizes dd { font: 13px var(--admin-mono); text-align: right; }
.sizes small { display: block; margin-top: 3px; color: var(--admin-muted); font-size: 12px; }
.note { margin: 16px 0 0; font-size: 12px; line-height: 1.6; }
table { width: 100%; table-layout: fixed; margin-top: 14px; text-align: left; border-collapse: collapse; font-size: 14px; }
th, td { padding: 12px; border-bottom: 1px solid var(--admin-divider); }
th { background: var(--admin-header); }
td:first-child { font: 13px var(--admin-mono); }
@media (max-width: 1100px) { .panels { grid-template-columns: 1fr; } }
@media (max-width: 620px) { .counts { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
