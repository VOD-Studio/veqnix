<template>
  <el-alert v-if="status" :type="alertType" :closable="false" show-icon class="music-status">
    <template #title>
      <span v-if="!status.enabled">云音乐未开启任何音乐平台，门户播放器与音乐页已隐藏</span>
      <template v-else>
        <span v-for="provider in status.providers" :key="provider.code" class="music-status__provider">
          {{ provider.name }}
          <el-tag size="small" :type="healthTagType(provider.health)" effect="plain">{{ healthText(provider.health) }}</el-tag>
          <el-tag v-if="provider.defaultProvider" size="small" type="info" effect="plain">默认</el-tag>
        </span>
        · 音质上限 {{ status.quality }} ·
        启用歌单 {{ status.enabledPlaylists }} · 正常绑定 {{ status.boundAccounts }} · 已失效 {{ status.expiredAccounts }}
        <el-tag v-if="!status.credentialKeyConfigured" size="small" type="warning" effect="plain">
          未配置凭据密钥，暂不能绑定账号
        </el-tag>
      </template>
    </template>
  </el-alert>
</template>

<script setup>
import { getMusicStatus } from '@/api/music/admin'

const status = ref(null)

function healthText(health) {
  return { SERVING: '运行正常', DEGRADED: '降级（熔断中）', UNREACHABLE: '不可达' }[health] || health
}

function healthTagType(health) {
  return { SERVING: 'success', DEGRADED: 'warning', UNREACHABLE: 'danger' }[health] || 'info'
}

const alertType = computed(() => {
  if (!status.value?.enabled) return 'info'
  const unhealthy = status.value.providers?.some((p) => p.health !== 'SERVING')
  return unhealthy ? 'warning' : 'success'
})

async function load() {
  try {
    status.value = (await getMusicStatus()).data
  } catch {
    status.value = null
  }
}

onMounted(load)
defineExpose({ reload: load })
</script>

<style scoped>
.music-status { margin-bottom:14px; }
.music-status__provider { display:inline-flex;align-items:center;gap:4px;margin-right:6px; }
</style>
