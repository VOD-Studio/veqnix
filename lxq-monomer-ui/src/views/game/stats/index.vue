<template>
  <div class="app-container game-stats">
    <!-- 后台战绩排行（菜单 2127）：全平台用户 × 游戏类型的场次/胜场/胜率多维排序 -->
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="游戏类型">
        <el-select v-model="queryParams.gameType" placeholder="全部游戏" clearable style="width: 130px" @change="handleQuery">
          <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="排序">
        <el-select v-model="queryParams.sortBy" style="width: 130px" @change="handleQuery">
          <el-option label="按胜率" value="winRate" />
          <el-option label="按胜场" value="winGames" />
          <el-option label="按场次" value="totalGames" />
        </el-select>
      </el-form-item>
      <el-form-item label="用户">
        <el-input v-model="queryParams.keyword" placeholder="昵称/账号" clearable style="width: 160px"
                  @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-alert v-if="queryParams.sortBy === 'winRate' && !queryParams.gameType" class="stats-tip" type="info" :closable="false"
              title="跨游戏混合排序提示：各游戏独立统计，切换游戏类型可看该游戏的准确胜率榜（胜率榜需至少 3 场）" />

    <el-table @row-click="previewYunduRow" v-loading="loading" :data="statList">
      <el-table-column label="名次" prop="rank" width="70" align="center">
        <template #default="{ row }">
          <span class="rank-no" :class="{ 'is-top': row.rank <= 3 }">{{ row.rank }}</span>
        </template>
      </el-table-column>
      <el-table-column label="用户" min-width="160" show-overflow-tooltip>
        <template #default="{ row }">
          <div class="user-cell">
            <el-avatar :size="28" :src="adminAvatar(row.avatar)">{{ (row.nickName || row.userName || '?').slice(0, 1) }}</el-avatar>
            <span>{{ row.nickName || row.userName || '—' }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="游戏" width="130" align="center">
        <template #default="{ row }">
          <el-tag v-for="type in gameTypesOf(row)" :key="type" size="small" effect="plain" style="margin-right:4px">
            {{ gameLabel(type) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="对战场次" prop="totalGames" width="100" align="center" sortable />
      <el-table-column label="胜场数" prop="winGames" width="90" align="center" sortable />
      <el-table-column label="负场数" prop="loseGames" width="90" align="center" />
      <el-table-column label="胜率" width="110" align="center">
        <template #default="{ row }">
          <el-progress :percentage="winRatePercent(row)" :stroke-width="10" :color="rateColor(row)" />
        </template>
      </el-table-column>
      <el-table-column label="春天胜局" prop="springGames" width="90" align="center">
        <template #default="{ row }">{{ row.springGames || 0 }}</template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />
  </div>
</template>

<script setup name="GameStats">
import { useYunduRows } from '@/layout/components/useYunduRows'
import { adminAvatar } from '@/utils/adminImage'
import { listGameStats } from '@/api/game/ddz'

const loading = ref(false)
const statList = ref([])
const total = ref(0)
const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  gameType: undefined,
  keyword: undefined,
  sortBy: 'winRate'
})

const typeOptions = [
  { value: 'ddz', label: '斗地主' },
  { value: 'gomoku', label: '五子棋' }
]

function getList() {
  loading.value = true
  listGameStats(queryParams).then((res) => {
    statList.value = res.data?.records || []
    total.value = Number(res.data?.total || 0)
  }).finally(() => {
    loading.value = false
  })
}

function handleQuery() {
  queryParams.pageNum = 1
  getList()
}

function resetQuery() {
  queryParams.pageNum = 1
  queryParams.gameType = undefined
  queryParams.keyword = undefined
  queryParams.sortBy = 'winRate'
  getList()
}

const gameLabels = { ddz: '斗地主', gomoku: '五子棋' }

function gameLabel(type) {
  return gameLabels[type] || type
}

/** 跨游戏聚合时一人一行（gameTypes 逗号分隔）；指定游戏筛选时固定单标签 */
function gameTypesOf(row) {
  if (row.gameTypes) return row.gameTypes.split(',').filter(Boolean)
  return [queryParams.gameType].filter(Boolean)
}

function winRatePercent(row) {
  if (!row.totalGames) return 0
  return Math.round((row.winRate || 0) * 100)
}

function rateColor(row) {
  const percent = winRatePercent(row)
  if (percent >= 60) return 'var(--game-rate-high, #b3342a)'
  if (percent >= 40) return 'var(--game-rate-medium, #e6a23c)'
  return 'var(--game-rate-low, #909399)'
}

getList()

const previewYunduRow = useYunduRows({
  rows: () => statList.value,
  fields: { 名次: 'rank', 对战场次: 'totalGames', 胜场: 'winGames', 负场: 'loseGames' },
  person: row => ({ name: row.nickName || row.userName, src: row.avatar, account: row.userName }),
})
</script>

<style scoped>
html[data-portal-theme='porcelain'] .game-stats {
  --game-rate-high: var(--portal-success);
  --game-rate-medium: var(--admin-accent);
  --game-rate-low: var(--admin-muted);
}
.game-stats .stats-tip { margin-bottom: 12px; }
.game-stats .rank-no { color:var(--admin-muted);font-weight:700; }
.game-stats .rank-no.is-top { color:var(--admin-accent); }
.game-stats .user-cell { display:flex;align-items:center;gap:8px; }
</style>
