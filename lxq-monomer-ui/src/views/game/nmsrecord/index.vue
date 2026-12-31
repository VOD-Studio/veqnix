<template>
  <div class="app-container nms-record">
    <!-- 后台牛马杀对局记录（菜单 2129）：列表筛选 → 抽屉详情（全员身份 + 审计时间线） -->
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="玩家">
        <el-input v-model="queryParams.playerKeyword" placeholder="昵称/账号（任一座位）"
                  clearable style="width: 180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="人数">
        <el-select v-model="queryParams.playerMode" placeholder="全部" clearable style="width: 110px" @change="handleQuery">
          <el-option v-for="mode in [4, 5, 6, 7, 8]" :key="mode" :label="`${mode} 人局`" :value="mode" />
        </el-select>
      </el-form-item>
      <el-form-item label="结果">
        <el-select v-model="queryParams.result" placeholder="全部" clearable style="width: 150px" @change="handleQuery">
          <el-option label="公司方胜利" value="BOSS_WIN" />
          <el-option label="牛马员工胜利" value="WORKER_WIN" />
          <el-option label="商业间谍独胜" value="SPY_WIN" />
        </el-select>
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="queryParams.status" placeholder="全部" clearable style="width: 130px" @change="handleQuery">
          <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="创建时间">
        <el-date-picker v-model="dateRange" value-format="YYYY-MM-DD" type="daterange" range-separator="-"
                        start-placeholder="开始日期" end-placeholder="结束日期" style="width: 240px" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-table @row-click="previewYunduRow" v-loading="loading" :data="recordList">
      <el-table-column label="对局ID" prop="roomId" width="80" align="center" />
      <el-table-column label="房间号" prop="roomNo" width="170" show-overflow-tooltip />
      <el-table-column label="人数" prop="playerMode" width="60" align="center" />
      <el-table-column label="机器人" width="80" align="center">
        <template #default="{ row }">{{ botLabel(row.botLevel) }}</template>
      </el-table-column>
      <el-table-column label="轮数" prop="roundNo" width="60" align="center" />
      <el-table-column label="动作数" prop="moveCount" width="70" align="center" />
      <el-table-column label="结果" width="130" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.result" :type="resultTagType(row.result)" size="small">{{ row.resultLabel || row.result }}</el-tag>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100" align="center">
        <template #default="{ row }">
          <el-tag :type="statusTagType(row.status)" size="small" effect="plain">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="开始时间" width="150" align="center">
        <template #default="{ row }">{{ parseTime(row.startTime, '{y}-{m}-{d} {h}:{i}') || '—' }}</template>
      </el-table-column>
      <el-table-column label="结束时间" width="150" align="center">
        <template #default="{ row }">{{ parseTime(row.endTime, '{y}-{m}-{d} {h}:{i}') || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="100" align="center">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row.roomId)">详情</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize"
                :total="total" @pagination="getList" />

    <!-- 详情抽屉：全员身份 + 审计时间线 -->
    <el-drawer v-model="detailVisible" :direction="isMobile ? 'btt' : 'rtl'" :size="isMobile ? '100%' : '620px'"
               :title="`牛马杀对局 ${detail?.record?.roomNo || ''}`">
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="人数">{{ detail.record.playerMode }} 人局</el-descriptions-item>
          <el-descriptions-item label="机器人">{{ botLabel(detail.record.botLevel) }}</el-descriptions-item>
          <el-descriptions-item label="轮数">{{ detail.record.roundNo }}</el-descriptions-item>
          <el-descriptions-item label="结果">{{ detail.record.resultLabel || detail.record.result || '—' }}</el-descriptions-item>
        </el-descriptions>
        <h4>全员身份</h4>
        <el-table :data="detail.seats" size="small" border>
          <el-table-column label="座位" prop="seatNo" width="55" align="center" />
          <el-table-column label="玩家" min-width="110">
            <template #default="{ row }"><YunduAvatar :name="row.nickName || row.userName" :account="row.userName" :src="row.avatar" />{{ row.nickName || row.userName }}<template v-if="row.isBot">（AI）</template></template>
          </el-table-column>
          <el-table-column label="身份" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="roleTagType(row.role)" size="small">{{ roleLabel(row.role) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="存活" width="60" align="center">
            <template #default="{ row }">{{ row.alive ? '存活' : '出局' }}</template>
          </el-table-column>
          <el-table-column label="胜负" width="60" align="center">
            <template #default="{ row }">{{ row.isWinner === 1 ? '胜' : '负' }}</template>
          </el-table-column>
        </el-table>
        <h4>审计时间线（{{ detail.moves?.length || 0 }} 条）</h4>
        <el-timeline>
          <el-timeline-item v-for="move in detail.moves" :key="move.id"
                            :timestamp="`#${move.moveNo} ${move.nickName ?? '系统'} ${parseTime(move.createTime, '{h}:{i}:{s}') || ''}`">
            <b>{{ move.action }}</b>
            <span class="nms-move-detail">{{ move.detailJson }}</span>
          </el-timeline-item>
        </el-timeline>
      </template>
    </el-drawer>
  </div>
</template>

<script setup name="NmsRecord">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import { getCurrentInstance, reactive, ref } from 'vue'
import { getNmsRecordDetail, listNmsRecords } from '@/api/game/record'
import { useDevice } from '@/composables/useDevice'

const { proxy } = getCurrentInstance()
const { parseTime } = proxy
const { isMobile } = useDevice()

const loading = ref(false)
const recordList = ref([])
const total = ref(0)
const dateRange = ref([])
const detailVisible = ref(false)
const detail = ref(null)

const statusOptions = [
  { value: 'WAITING', label: '等待开局' },
  { value: 'PLAYING', label: '对局中' },
  { value: 'SETTLED', label: '已结算' },
  { value: 'CANCELED', label: '已取消' },
  { value: 'ABORTED', label: '已流局' },
  { value: 'EXPIRED', label: '已过期' }
]

const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  status: undefined,
  result: undefined,
  playerKeyword: undefined,
  playerMode: undefined
})

function botLabel(level) {
  return { SIMPLE: '简单', NORMAL: '普通', HARD: '困难' }[level] || level || '—'
}

function roleLabel(role) {
  return { BOSS: '老板', LOYAL_STAFF: '忠臣', SLAVE_WORKER: '牛马', SPY: '间谍' }[role] || role || '—'
}

function roleTagType(role) {
  return { BOSS: 'warning', LOYAL_STAFF: 'success', SLAVE_WORKER: 'danger', SPY: 'info' }[role] || 'info'
}

function statusLabel(status) {
  return statusOptions.find((item) => item.value === status)?.label || status
}

function statusTagType(status) {
  return { WAITING: 'info', PLAYING: 'primary', SETTLED: 'success', CANCELED: 'info', ABORTED: 'warning', EXPIRED: 'info' }[status] || 'info'
}

function resultTagType(result) {
  return { BOSS_WIN: 'warning', WORKER_WIN: 'danger', SPY_WIN: 'info' }[result] || 'info'
}

function getList() {
  loading.value = true
  const [beginTime, endTime] = dateRange.value || []
  listNmsRecords({ ...queryParams, beginTime, endTime }).then((response) => {
    recordList.value = response.records || []
    total.value = response.total || 0
  }).finally(() => {
    loading.value = false
  })
}

function handleQuery() {
  queryParams.pageNum = 1
  getList()
}

function resetQuery() {
  queryParams.status = undefined
  queryParams.result = undefined
  queryParams.playerKeyword = undefined
  queryParams.playerMode = undefined
  dateRange.value = []
  handleQuery()
}

function openDetail(roomId) {
  getNmsRecordDetail(roomId).then((response) => {
    detail.value = response
    detailVisible.value = true
  })
}

getList()

const previewYunduRow = useYunduRows({
  rows: () => recordList.value,
  fields: { 对局编号: 'roomId', 房间号: 'roomNo', 动作数: 'moveCount', 结果: 'resultLabel', 开始时间: 'startTime', 结束时间: 'endTime' },
  detail: () => item => openDetail(item.roomId),
})
</script>

<style scoped>
.nms-move-detail { display:block;color:var(--admin-muted);font-size:12px;word-break:break-all; }
.el-drawer h4 { margin:16px 0 8px; }
</style>
