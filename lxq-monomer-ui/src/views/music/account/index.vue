<template>
  <div class="app-container">
    <MusicStatusCard ref="statusRef" />

    <el-form ref="queryRef" :model="queryParams" :inline="true" @submit.prevent>
      <el-form-item label="所属平台" prop="provider">
        <el-select v-model="queryParams.provider" placeholder="全部平台" clearable style="width: 140px" @change="handleQuery">
          <el-option v-for="p in providerOptions" :key="p.code" :label="p.name" :value="p.code" />
        </el-select>
      </el-form-item>
      <el-form-item label="关键词" prop="keyword">
        <el-input v-model="queryParams.keyword" placeholder="平台账号 / 昵称" clearable style="width: 220px"
                  @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="状态" prop="status">
        <el-select v-model="queryParams.status" placeholder="全部" clearable style="width: 110px" @change="handleQuery">
          <el-option label="正常" value="0" />
          <el-option label="已失效" value="2" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button v-hasPermi="['music:account:remove']" type="danger" plain icon="Delete"
                   :disabled="!selectedIds.length" @click="handleUnbind()">强制解绑</el-button>
      </el-col>
    </el-row>

    <el-table @row-click="previewYunduRow" v-loading="loading" :data="list" row-key="id" @selection-change="(rows) => (selectedIds = rows.map((r) => r.id))">
      <el-table-column type="selection" width="50" align="center" />
      <el-table-column label="平台用户" min-width="160">
        <template #default="{ row }">
          <div><YunduAvatar :name="row.userNickName || row.userName" :src="row.userAvatar" :account="row.userName" />{{ row.userNickName || '—' }}</div>
          <small class="music-account-admin__sub">{{ row.userName }}（编号 {{ row.userId }}）</small>
        </template>
      </el-table-column>
      <el-table-column label="所属平台" width="100" align="center">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ providerName(row.provider) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="平台账号" min-width="200">
        <template #default="{ row }">
          <div class="music-account-admin__platform">
            <el-avatar v-if="row.avatarUrl" :src="musicPreview(row.avatarUrl, 64)" :size="30" />
            <div>
              <div>{{ row.nickname || '—' }}</div>
              <small class="music-account-admin__sub">用户编号 {{ row.providerUserId || '—' }}</small>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.status === '0' ? 'success' : 'warning'">{{ row.status === '0' ? '正常' : '已失效' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="绑定时间" width="170" align="center">
        <template #default="{ row }">{{ parseTime(row.bindTime) }}</template>
      </el-table-column>
      <el-table-column label="最近续期" width="170" align="center">
        <template #default="{ row }">{{ parseTime(row.lastRefreshTime) || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="110" align="center" fixed="right">
        <template #default="{ row }">
          <el-button v-hasPermi="['music:account:remove']" link type="danger" icon="Delete" @click="handleUnbind(row)">解绑</el-button>
        </template>
      </el-table-column>
    </el-table>

    <pagination v-show="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize"
                :total="total" @pagination="getList" />
  </div>
</template>

<script setup name="MusicAccount">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import { musicPreview } from '@/utils/adminImage'
import feedback from '@/utils/feedback'
import { ElMessageBox } from 'element-plus'
import MusicStatusCard from '../MusicStatusCard.vue'
import { listMusicAccounts, unbindMusicAccounts } from '@/api/music/admin'
import { fetchMusicProviders } from '@/screen/entities/music/api'

const { proxy } = getCurrentInstance()
const { parseTime } = proxy

const loading = ref(false)
const list = ref([])
const total = ref(0)
const selectedIds = ref([])
const queryRef = ref(null)
const statusRef = ref(null)
const providerOptions = ref([])
const queryParams = reactive({ pageNum: 1, pageSize: 10, keyword: undefined, status: undefined, provider: undefined })

onMounted(() => {
  getList()
  fetchMusicProviders().then((data) => { providerOptions.value = data || [] }).catch(() => {})
})

function providerName(code) {
  return providerOptions.value.find((p) => p.code === code)?.name || code
}

async function getList() {
  loading.value = true
  try {
    const response = await listMusicAccounts(queryParams)
    list.value = response.data?.records || []
    total.value = Number(response.data?.total || 0)
  } finally {
    loading.value = false
  }
}

function handleQuery() {
  queryParams.pageNum = 1
  getList()
}

function resetQuery() {
  queryRef.value?.resetFields()
  handleQuery()
}

function handleUnbind(row) {
  const ids = row ? [row.id] : selectedIds.value
  if (!ids.length) return
  ElMessageBox.confirm(`确认强制解绑选中的 ${ids.length} 个账号吗？本站保存的登录态会一并删除，用户需重新扫码。`, '强制解绑', {
    type: 'warning', confirmButtonText: '解绑', cancelButtonText: '取消'
  }).then(async () => {
    await unbindMusicAccounts(ids.join(','))
    feedback.success('已解绑')
    if (list.value.length === ids.length && queryParams.pageNum > 1) queryParams.pageNum -= 1
    await getList()
    statusRef.value?.reload()
  }).catch(() => {})
}

const previewYunduRow = useYunduRows({
  rows: () => list.value,
  fields: { 平台账号: 'userName', 编号: 'userId' },
  person: row => ({ name: row.userNickName || row.userName, src: row.userAvatar, account: row.userName }),
})
</script>

<style scoped>
.music-account-admin__sub { color:var(--el-text-color-secondary);font-size:12px; }
.music-account-admin__platform { display:flex;align-items:center;gap:10px; }
</style>
