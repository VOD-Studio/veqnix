<template>
  <div class="app-container server-monitor">
    <header class="monitor-header">
      <div>
        <h1>服务监控</h1>
        <p class="host-name"><el-icon><Monitor /></el-icon>{{ server?.sys?.computerName || '服务器资源' }}</p>
      </div>
      <div class="monitor-actions">
        <div class="update-state">
          <span class="sample-state" :data-state="sampleState" role="status">
            {{ sampleLabel }}
          </span>
          <span v-if="updatedAt" class="sample-time">
            更新于 <time :datetime="updatedAt.toISOString()">{{ clock.format(updatedAt) }}</time>
          </span>
        </div>
        <el-button class="refresh-control" :loading="loading" :icon="Refresh" @click="refresh(true)">刷新</el-button>
      </div>
    </header>

    <div class="resource-grid">
      <section
        v-for="resource in resources"
        :key="resource.key"
        class="monitor-panel resource-panel"
        :class="['resource-panel--' + resource.key, usageLevel(resource.usage)]"
        :aria-labelledby="'resource-' + resource.key"
      >
        <div class="panel-heading">
          <span class="panel-icon"><el-icon><component :is="resource.icon" /></el-icon></span>
          <h2 :id="'resource-' + resource.key">{{ resource.title }}</h2>
          <span v-if="resource.capacity" class="capacity">{{ resource.capacity }}</span>
          <template v-if="resource.key === 'disk'">
            <select
              v-if="disks.length > 1"
              class="mount-select"
              aria-label="硬盘挂载点"
              :title="activeDisk?.dirName"
              :value="activeDisk?.dirName"
              @change="selectedMount = $event.target.value"
            >
              <option v-for="disk in disks" :key="disk.dirName" :value="disk.dirName">{{ disk.dirName }}</option>
            </select>
            <span v-else-if="activeDisk" class="capacity mount-name" :title="activeDisk.dirName">{{ activeDisk.dirName }}</span>
          </template>
        </div>

        <ResourceGauge
          :value="resource.usage"
          :value-text="numberText(resource.usage)"
          :label="resource.label"
        />

        <div class="resource-summary">
          <div class="resource-meter" aria-hidden="true">
            <template v-if="resource.key === 'cpu'">
              <span
                v-for="detail in resource.details"
                :key="detail.label"
                :data-tone="detail.tone"
                :style="{ width: (detail.share ?? 0) + '%' }"
              ></span>
            </template>
            <span v-else data-tone="used" :style="{ width: (resource.usage ?? 0) + '%' }"></span>
          </div>
          <dl class="resource-details">
            <div v-for="detail in resource.details" :key="detail.label" :data-tone="detail.tone">
              <dt><i v-if="detail.tone !== 'total'" aria-hidden="true"></i>{{ detail.label }}</dt>
              <dd>{{ detail.amount }}<small v-if="detail.unit">{{ detail.unit }}</small></dd>
            </div>
          </dl>
        </div>
      </section>
    </div>

    <div class="details-grid">
      <section class="monitor-panel disk-panel" aria-labelledby="disk-title">
        <div class="panel-heading">
          <span class="panel-icon"><el-icon><Coin /></el-icon></span>
          <h2 id="disk-title">磁盘状态</h2>
          <span v-if="server" class="capacity">{{ disks.length }} 个挂载点</span>
        </div>
        <div v-if="disks.length" class="disk-scroll" tabindex="0" role="region" aria-label="磁盘用量明细"
             v-sliding-highlight="{ items: '.disk-table tbody tr', selected: '.disk-row--selected' }">
          <table class="disk-table" aria-labelledby="disk-title">
            <thead>
              <tr>
                <th scope="col">挂载点</th>
                <th scope="col">文件系统</th>
                <th scope="col">总量</th>
                <th scope="col">已用</th>
                <th scope="col">剩余</th>
                <th scope="col">使用率</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="disk in disks" :key="disk.dirName" :class="{ 'disk-row--selected': disk.dirName === activeDisk?.dirName }">
                <th scope="row">
                  <span class="disk-mount">{{ disk.dirName }}</span>
                  <span class="disk-summary">
                    {{ disk.sysTypeName || '—' }} · 总量 {{ disk.total || '—' }}<br>
                    已用 {{ disk.used || '—' }} · 剩余 {{ disk.free || '—' }}
                  </span>
                </th>
                <td>{{ disk.sysTypeName || '—' }}</td>
                <td>{{ disk.total || '—' }}</td>
                <td>{{ disk.used || '—' }}</td>
                <td>{{ disk.free || '—' }}</td>
                <td>
                  <div class="disk-usage" :class="usageLevel(disk.usage)">
                    <span class="disk-track" aria-hidden="true">
                      <span :style="{ width: (disk.usage ?? 0) + '%' }"></span>
                    </span>
                    <span>{{ withUnit(disk.usage, '%') }}</span>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="disk-empty">{{ server ? '暂无磁盘信息' : '尚未收到磁盘数据' }}</p>
      </section>

      <section class="monitor-panel system-panel" aria-labelledby="system-title">
        <div class="panel-heading">
          <span class="panel-icon"><el-icon><Monitor /></el-icon></span>
          <h2 id="system-title">服务器信息</h2>
        </div>
        <dl class="system-details">
          <div v-for="detail in systemDetails" :key="detail.label">
            <dt><el-icon class="system-icon" aria-hidden="true"><component :is="detail.icon" /></el-icon>{{ detail.label }}</dt>
            <dd>{{ detail.value || '—' }}</dd>
          </div>
        </dl>
      </section>
    </div>
  </div>
</template>

<script setup name="Server">
import { computed, ref, toRef } from 'vue'
import { Coin, Connection, Cpu, FolderOpened, Grid, Monitor, Refresh, Tickets } from '@element-plus/icons-vue'
import ResourceGauge from './ResourceGauge.vue'
import { useServerResources } from './useServerResources'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

// 每次 CPU 请求会在后端采样约一秒，前一次返回后再等待一秒。
const { source, updatedAt, loading, refresh } = useServerResources({ refreshDelay: 1000 })
const server = toRef(source, 'value')
const sampleState = computed(() => ({ ready: 'ready', loading: 'pending' }[source.status] || 'failed'))
const sampleLabel = computed(() => ({
  ready: '实时采样',
  loading: '正在采集',
  denied: '无查看权限',
  error: server.value ? '刷新失败，显示上次数据' : '采集失败'
})[source.status])
const selectedMount = ref('')
const clock = new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })
const numbers = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 })

function numberValue(value) {
  if (value == null || value === '') return null
  const number = Number(value)
  return Number.isFinite(number) ? number : null
}

function percentage(value) {
  const number = numberValue(value)
  return number === null ? null : Math.min(100, Math.max(0, number))
}

function numberText(value) {
  return value === null ? '—' : numbers.format(value)
}

function withUnit(value, unit) {
  const number = numberValue(value)
  if (number === null) return '—'
  return numberText(number) + (unit === '%' ? '' : ' ') + unit
}

function usageLevel(usage) {
  if (usage >= 90) return 'usage-critical'
  if (usage > 80) return 'usage-high'
  return ''
}

function metricDetail(label, value, tone, share = null) {
  const [, amount, unit = ''] = value.match(/^(.+?)( ?(?:%|[KMGTP]?B))$/) ?? [null, value]
  return { label, amount, unit, tone, share }
}

function memoryResource(key, title, icon, label, memory, unit, totalLabel) {
  const total = numberValue(memory?.total)
  const used = numberValue(memory?.used)
  const usage = total > 0 && used !== null ? percentage(memory.usage ?? (used / total) * 100) : null
  return {
    key, title, icon, label, usage,
    details: [
      metricDetail('已用', withUnit(used, unit), 'used'),
      metricDetail('剩余', withUnit(memory?.free, unit), 'available'),
      metricDetail(totalLabel, withUnit(total, unit), 'total')
    ]
  }
}

const disks = computed(() => (server.value?.diskInfos || []).map(disk => ({
  ...disk,
  usage: percentage(disk.usage)
})))

const activeDisk = computed(() => (
  disks.value.find(disk => disk.dirName === selectedMount.value)
  ?? disks.value.find(disk => disk.dirName === '/')
  ?? disks.value[0]
))

const resources = computed(() => {
  const { cpu, mem, jvm } = server.value || {}
  const disk = activeDisk.value
  return [
    {
      key: 'cpu',
      title: 'CPU',
      icon: Cpu,
      label: '总使用率',
      usage: percentage(cpu?.total),
      capacity: cpu?.cpuNum == null ? '' : withUnit(cpu.cpuNum, '逻辑核'),
      details: [
        metricDetail('用户', withUnit(cpu?.used, '%'), 'user', percentage(cpu?.used)),
        metricDetail('系统', withUnit(cpu?.sys, '%'), 'system', percentage(cpu?.sys)),
        metricDetail('等待', withUnit(cpu?.wait, '%'), 'wait', percentage(cpu?.wait)),
        metricDetail('空闲', withUnit(cpu?.free, '%'), 'available', percentage(cpu?.free))
      ]
    },
    memoryResource('memory', '服务器内存', Grid, '内存使用率', mem, 'GB', '总量'),
    memoryResource('jvm', 'JVM 虚拟机', Tickets, '已分配内存使用率', jvm, 'MB', '已分配'),
    {
      key: 'disk',
      title: '硬盘空间',
      icon: Coin,
      label: disk ? '磁盘使用率' : '暂无磁盘数据',
      usage: disk?.usage ?? null,
      details: [
        metricDetail('已用', disk?.used || '—', 'used'),
        metricDetail('剩余', disk?.free || '—', 'available'),
        metricDetail('总量', disk?.total || '—', 'total')
      ]
    }
  ]
})

const systemDetails = computed(() => {
  const { sys, jvm } = server.value || {}
  return [
    { label: '操作系统', icon: Monitor, value: [sys?.osName, sys?.osArch].filter(Boolean).join(' ') },
    { label: '服务器 IP', icon: Connection, value: sys?.computerIp },
    { label: 'Java 版本', icon: Tickets, value: jvm?.version },
    { label: '项目路径', icon: FolderOpened, value: sys?.userDir },
    { label: 'Java 安装路径', icon: FolderOpened, value: jvm?.home }
  ]
})
</script>

<style scoped>
.server-monitor {
  --monitor-surface: var(--el-bg-color);
  --monitor-border: var(--el-border-color);
  --monitor-divider: var(--el-border-color-light);
  --monitor-muted: var(--el-text-color-secondary);
  --monitor-track: color-mix(in srgb, var(--monitor-muted) 21%, var(--monitor-surface));
  --monitor-mono: var(--admin-mono, monospace);
  --monitor-gap: clamp(12px, 1.25vw, 22px);
  color: var(--el-text-color-primary);
  padding: clamp(14px, 2.25vw, 36px);
  container-type: inline-size;
}

.monitor-header,
.monitor-actions,
.panel-heading {
  display: flex;
  align-items: center;
}

.monitor-header {
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 16px;
  margin-bottom: var(--monitor-gap);
}

.monitor-header h1 {
  margin: 0 0 7px;
  font-size: clamp(26px, 2.15vw, 36px);
  line-height: 1.2;
  letter-spacing: -.035em;
}

.host-name,
.sample-time,
.capacity {
  font-family: var(--monitor-mono);
  font-size: 12px;
  color: var(--monitor-muted);
}

.host-name {
  display: flex;
  align-items: center;
  gap: 7px;
  margin: 0;
  overflow-wrap: anywhere;
}

.monitor-actions {
  flex-wrap: wrap;
  gap: 12px;
}

.update-state {
  display: grid;
  gap: 5px;
  justify-items: end;
}

.sample-state {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 4px 8px;
  border: 1px solid color-mix(in srgb, currentColor 25%, var(--monitor-surface));
  border-radius: 999px;
  background: color-mix(in srgb, currentColor 8%, var(--monitor-surface));
  color: var(--monitor-muted);
  font-size: 12px;
}

.sample-state::before {
  content: '';
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: currentColor;
}

.sample-state[data-state='ready'] { color: var(--el-color-success); }
.sample-state[data-state='failed'] { color: var(--el-color-danger); }

.refresh-control :deep(.el-icon) { transition: rotate .3s ease; }
.refresh-control:not(.is-loading):hover :deep(.el-icon) { rotate: -35deg; }

.resource-grid,
.details-grid {
  display: grid;
  gap: var(--monitor-gap);
}

.resource-grid { grid-template-columns: repeat(4, minmax(0, 1fr)); }
.details-grid {
  grid-template-columns: minmax(0, 2.1fr) minmax(0, 1fr);
  margin-top: var(--monitor-gap);
  align-items: start;
}

.monitor-panel {
  min-width: 0;
  border: 1px solid var(--monitor-border);
  border-radius: 13px;
  background: var(--monitor-surface);
  transition: border-color .24s ease, box-shadow .24s ease;
}

.resource-panel {
  --metric-color: var(--el-color-info);
  --usage-color: var(--metric-color);
  position: relative;
  display: grid;
  grid-template-rows: auto 1fr auto;
}

.resource-panel::before {
  content: '';
  position: absolute;
  inset: -1px 22% auto;
  height: 1px;
  background: linear-gradient(90deg, transparent, var(--metric-color), transparent);
  opacity: .3;
  transform: scaleX(.55);
  transition: opacity .28s ease, transform .28s ease;
  pointer-events: none;
}

.resource-panel:is(:hover, :focus-within) {
  --resource-dial-glow: 1;
  border-color: color-mix(in srgb, var(--metric-color) 38%, var(--monitor-border));
  box-shadow: 0 7px 19px color-mix(in srgb, var(--metric-color) 11%, transparent);
}

.resource-panel:is(:hover, :focus-within)::before { opacity: .85; transform: scaleX(1); }

.resource-panel--memory { --metric-color: var(--el-color-success); }
.resource-panel--jvm { --metric-color: var(--el-color-primary); }
.resource-panel--disk { --metric-color: color-mix(in srgb, var(--el-color-warning) 72%, var(--el-color-info)); }
.usage-high { --usage-color: var(--el-color-warning); }
.usage-critical { --usage-color: var(--el-color-danger); }

.panel-heading {
  gap: 10px;
  flex-wrap: wrap;
  padding: 15px clamp(12px, 1.4vw, 22px);
}

.panel-heading h2 {
  flex: 1;
  margin: 0;
  font-size: 15px;
  font-weight: 650;
}

.panel-icon {
  display: grid;
  place-items: center;
  flex: 0 0 32px;
  height: 32px;
  color: var(--metric-color, var(--el-color-primary));
  background: color-mix(in srgb, currentColor 10%, var(--monitor-surface));
  border-radius: 8px;
  font-size: 16px;
}

.capacity { white-space: nowrap; }

.mount-select,
.mount-name {
  min-width: 0;
  max-width: min(44%, 14ch);
  overflow: hidden;
  text-overflow: ellipsis;
}

.mount-select {
  padding: 3px 4px 3px 6px;
  border: 1px solid var(--monitor-border);
  border-radius: 5px;
  background: var(--monitor-surface);
  color: var(--el-text-color-primary);
  font: 12px/1.4 var(--monitor-mono);
  cursor: pointer;
}

.mount-select:hover { border-color: var(--el-color-primary); }
.mount-select:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}

.resource-gauge {
  justify-self: center;
  width: min(84%, 230px);
  margin: 0 auto 5px;
}

.resource-details,
.system-details {
  margin: 0;
}

.resource-summary {
  --segment-available: color-mix(in srgb, var(--metric-color) 23%, var(--monitor-surface));
  display: grid;
  gap: 10px;
  min-width: 0;
  margin: 0 clamp(9px, 1.2vw, 18px) clamp(9px, 1.2vw, 18px);
  padding: 11px clamp(8px, 1.1vw, 14px) 12px;
  border: 1px solid color-mix(in srgb, var(--metric-color) 19%, var(--monitor-divider));
  border-radius: 10px;
  background: linear-gradient(145deg, color-mix(in srgb, var(--metric-color) 8%, var(--monitor-surface)), var(--monitor-surface) 80%);
}

.resource-summary [data-tone='used'] { --segment-color: var(--usage-color); }
.resource-summary [data-tone='user'] { --segment-color: var(--metric-color); }
.resource-summary [data-tone='system'] { --segment-color: var(--el-color-primary); }
.resource-summary [data-tone='wait'] { --segment-color: var(--el-color-warning); }
.resource-summary [data-tone='available'] { --segment-color: var(--segment-available); }

.resource-meter {
  display: flex;
  height: 7px;
  overflow: hidden;
  border-radius: 999px;
  background: repeating-linear-gradient(
    135deg,
    var(--segment-available) 0 3px,
    color-mix(in srgb, var(--segment-available) 45%, var(--monitor-surface)) 3px 6px
  );
}

.resource-meter span {
  height: 100%;
  flex-shrink: 0;
  background: var(--segment-color);
  transition: width .46s cubic-bezier(.22, .65, .35, 1), background-color .25s ease;
}

.resource-meter span[data-tone='available'] { background: transparent; }

.resource-details {
  display: grid;
  grid-auto-flow: column;
  grid-auto-columns: minmax(0, 1fr);
  gap: 6px 8px;
}

.resource-details > div { min-width: 0; }

.resource-details dt {
  display: flex;
  gap: 5px;
  align-items: center;
  white-space: nowrap;
}

.resource-details dt i {
  flex: 0 0 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--segment-color);
}

.resource-details [data-tone='available'] i { border: 1px solid var(--monitor-muted); }

.server-monitor dt {
  color: var(--monitor-muted);
  font-size: 12px;
}

.server-monitor dd {
  margin: 5px 0 0;
  font: 500 13px/1.45 var(--monitor-mono);
  overflow-wrap: anywhere;
}

.resource-details dd {
  margin-top: 4px;
  font: 650 clamp(13px, 1.08vw, 19px)/1.16 var(--admin-sans, sans-serif);
  font-variant-numeric: tabular-nums;
  letter-spacing: -.02em;
}

.resource-details [data-tone='used'] dd {
  color: color-mix(in srgb, var(--usage-color) 75%, var(--el-text-color-primary));
}

.resource-details dd small {
  color: var(--monitor-muted);
  font-size: .7em;
  font-weight: 550;
  letter-spacing: 0;
}

.disk-scroll {
  --sliding-highlight-background: var(--admin-hover);
  --sliding-selected-background: var(--el-fill-color-extra-light);
  overflow-x: auto;
  border-radius: 0 0 13px 13px;
}

.disk-scroll:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
}

.disk-table {
  width: 100%;
  min-width: 565px;
  border-collapse: collapse;
  font-size: 12px;
  text-align: left;
}

.disk-table :is(th, td) { padding: 12px 9px; }
.disk-table tr > :first-child { padding-left: 16px; }
.disk-table tr > :last-child { padding-right: 16px; }

.disk-table thead {
  background: var(--el-fill-color-light);
  color: var(--monitor-muted);
  white-space: nowrap;
}

.disk-table thead th { font-weight: 600; }
.disk-table tbody tr {
  border-top: 1px solid var(--monitor-divider);
}
.disk-scroll:not([data-sliding-selected]) .disk-row--selected { background: var(--el-fill-color-extra-light); }
.disk-table tbody :is(th, td) { font-family: var(--monitor-mono); }

.disk-table tbody th {
  min-width: 130px;
  font-weight: 500;
  overflow-wrap: anywhere;
}

.disk-table tbody td { white-space: nowrap; }
.disk-mount {
  display: inline-block;
  border-radius: 4px;
}

.disk-row--selected .disk-mount {
  color: var(--el-color-primary);
  font-weight: 650;
}

.disk-summary { display: none; }

.disk-usage {
  display: grid;
  grid-template-columns: minmax(42px, 1fr) minmax(6ch, auto);
  align-items: center;
  gap: 8px;
  text-align: right;
}

.disk-track {
  height: 7px;
  overflow: hidden;
  border-radius: 9px;
  background: var(--monitor-track);
}

.disk-track > span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(
    90deg,
    color-mix(in srgb, var(--usage-color, var(--el-color-success)) 60%, var(--monitor-surface)),
    var(--usage-color, var(--el-color-success))
  );
  transition: width .46s cubic-bezier(.22, .65, .35, 1);
}

.disk-empty {
  margin: 0;
  padding: 22px 16px;
  border-top: 1px solid var(--monitor-divider);
  color: var(--monitor-muted);
  font-size: 13px;
}

.system-details {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  padding: 0 16px 16px;
}

.system-details > div {
  position: relative;
  min-width: 0;
  padding: 9px 8px 9px 34px;
  border: 1px solid var(--monitor-divider);
  border-radius: 8px;
  background: color-mix(in srgb, var(--el-fill-color-light) 45%, var(--monitor-surface));
  transition: border-color .24s ease, background-color .24s ease;
}

.system-details > div:hover {
  border-color: var(--monitor-border);
  background: var(--el-fill-color-light);
}

.system-icon {
  position: absolute;
  top: 10px;
  left: 10px;
  color: var(--el-color-primary);
  font-size: 14px;
}

.system-details > div:nth-child(n + 3) { grid-column: 1 / -1; }

@container (max-width: 1080px) {
  .resource-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}

@container (max-width: 900px) {
  .details-grid { grid-template-columns: minmax(0, 1fr); }
}

@container (max-width: 620px) {
  .resource-grid { grid-template-columns: minmax(0, 1fr); }
  .update-state { justify-items: start; }
  .resource-panel {
    grid-template: auto 1fr / minmax(0, 1fr) minmax(0, 1fr);
    align-items: center;
  }
  .resource-panel .panel-heading { grid-column: 1 / -1; }
  .resource-gauge {
    width: min(93%, 168px);
    margin-bottom: 11px;
  }
  .resource-summary {
    margin: 0 9px 10px 0;
    padding: 9px 8px 10px;
    gap: 8px;
  }
  .resource-details {
    grid-auto-flow: row;
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .resource-details dd { font-size: 14px; }

  .disk-table { min-width: 0; }
  .disk-table tr > :nth-child(n + 2):nth-child(-n + 5) { display: none; }
  .disk-table tbody th { min-width: 0; }
  .disk-summary {
    display: block;
    margin-top: 5px;
    color: var(--monitor-muted);
    font-size: 11px;
    line-height: 1.5;
  }
  .disk-usage { grid-template-columns: 36px 6ch; }
}

@media (prefers-reduced-motion: reduce) {
  .monitor-panel,
  .resource-panel::before,
  .resource-meter span,
  .disk-track > span,
  .disk-table tbody tr,
  .system-details > div,
  .refresh-control :deep(.el-icon) { transition: none; }
  .refresh-control:not(.is-loading):hover :deep(.el-icon) { rotate: none; }
}
</style>
