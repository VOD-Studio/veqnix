<template>
  <div class="app-container">
    <!-- 缓存监控（Redis 服务器信息 + key 空间统计——原微服务 emission 前端 Vue2 版重写为 Vue3） -->
    <el-row :gutter="16" class="admin-panel-row cache-panels">
      <el-col :span="24" :lg="12">
        <el-card shadow="hover">
          <template #header>
            <div style="display:flex;align-items:center;justify-content:space-between">
              <span>Redis 服务器信息</span>
              <el-button size="small" icon="Refresh" @click="init">刷新</el-button>
            </div>
          </template>
          <el-descriptions :column="compact ? 1 : 2" border size="small">
            <el-descriptions-item label="Redis 版本">{{ cacheInfo.redis_version || '-' }}</el-descriptions-item>
            <el-descriptions-item label="运行模式">{{ cacheInfo.redis_mode || '-' }}</el-descriptions-item>
            <el-descriptions-item label="端口">{{ cacheInfo.tcp_port || '-' }}</el-descriptions-item>
            <el-descriptions-item label="客户端数">{{ cacheInfo.connected_clients || '-' }}</el-descriptions-item>
            <el-descriptions-item label="运行天数(天)">{{ cacheInfo.uptime_in_days || '-' }}</el-descriptions-item>
            <el-descriptions-item label="已用内存">{{ cacheInfo.used_memory_human || '-' }}</el-descriptions-item>
            <el-descriptions-item label="使用CPU">{{ cacheInfo.used_cpu_sys != null ? `${cacheInfo.used_cpu_sys}s` : '-' }}</el-descriptions-item>
            <el-descriptions-item label="内存配置">{{ cacheInfo.maxmemory_human || '-' }}</el-descriptions-item>
            <el-descriptions-item label="AOF是否开启">{{ cacheInfo.aof_enabled === '1' ? '开启' : '关闭' }}</el-descriptions-item>
            <el-descriptions-item label="RDB是否成功">{{ cacheInfo.rdb_last_bgsave_status || '-' }}</el-descriptions-item>
            <el-descriptions-item label="Key数量">{{ cacheInfo.expired_keys || '-' }}</el-descriptions-item>
            <el-descriptions-item label="网络入口/出口">
              {{ formatNetwork(cacheInfo.total_net_input_bytes, cacheInfo.total_net_output_bytes) }}
            </el-descriptions-item>
          </el-descriptions>
        </el-card>
      </el-col>

      <el-col :span="24" :lg="12">
        <el-card shadow="hover">
          <template #header><span>Key 空间统计</span></template>
          <el-table :data="keySpaceData" size="small" border>
            <el-table-column label="数据库" prop="db" width="80" />
            <el-table-column label="Key 总数" prop="keys" min-width="80" />
            <el-table-column label="带过期 Key" prop="expires" min-width="80" />
            <el-table-column label="平均 TTL(秒)" prop="avgTtl" min-width="100" />
          </el-table>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup name="Cache" lang="ts">
import { onMounted, ref } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import { getInfo } from '@/api/monitor/cache'

const compact = useMediaQuery('(max-width: 599px)')
const cacheInfo = ref<any>({})
const keySpaceData = ref<any[]>([])

function formatNetwork(input?: string, output?: string) {
  if (!input && !output) return '-'
  const inMB = input ? (Number(input) / 1024 / 1024).toFixed(2) + 'M' : '-'
  const outMB = output ? (Number(output) / 1024 / 1024).toFixed(2) + 'M' : '-'
  return `${inMB} / ${outMB}`
}

function parseKeySpace(keySpace: any) {
  const result: any[] = []
  if (!keySpace) return result
  for (const [db, info] of Object.entries(keySpace)) {
    const parts = String(info).split(',')
    const map: any = { db }
    for (const part of parts) {
      const [k, v] = part.split('=')
      if (k === 'keys') map.keys = v
      if (k === 'expires') map.expires = v
      if (k === 'avg_ttl') map.avgTtl = v ? (Number(v) / 1000).toFixed(0) : '-'
    }
    result.push(map)
  }
  return result
}

async function init() {
  try {
    const res = await getInfo()
    const data = res.data || {}
    cacheInfo.value = data.info || {}
    keySpaceData.value = parseKeySpace(data.keySpace)
  } catch { /* 静默 */ }
}

onMounted(() => init())
</script>

<style scoped>
.cache-panels :deep(.el-descriptions__cell) { overflow-wrap: anywhere; }
</style>
