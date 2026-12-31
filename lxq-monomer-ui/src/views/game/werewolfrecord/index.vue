<template>
  <div class="app-container werewolf-record">
    <!-- 后台狼人杀对局记录（菜单 2148）：列表筛选 → 抽屉详情（四家手牌全亮 + 审计时间线） -->
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="玩家">
        <el-input v-model="queryParams.playerKeyword" placeholder="昵称/账号（任一座位）"
                  clearable style="width: 180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="人数">
        <el-select v-model="queryParams.playerCount" placeholder="全部" clearable style="width: 130px" @change="handleQuery">
          <el-option v-for="count in [6, 7, 8, 9, 10, 11, 12]" :key="count" :label="`${count} 人局`" :value="count" />
        </el-select>
      </el-form-item>
      <el-form-item label="结果">
        <el-select v-model="queryParams.result" placeholder="全部" clearable style="width: 130px" @change="handleQuery">
          <el-option label="有人胡牌" value="WIN" />
          <el-option label="流局" value="DRAW" />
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
      <el-table-column label="人数" width="80" align="center">
        <template #default="{ row }">{{ row.playerCount }} 人</template>
      </el-table-column>
      <el-table-column label="规则" prop="ruleSummary" min-width="220" show-overflow-tooltip />
      <el-table-column label="天数" prop="dayNo" width="60" align="center" />
      <el-table-column label="动作数" prop="moveCount" width="70" align="center" />
      <el-table-column label="结果" width="110" align="center">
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

    <!-- 详情抽屉：全员亮身份 + 审计时间线 -->
    <el-drawer v-model="detailVisible" :direction="isMobile ? 'btt' : 'rtl'" :size="isMobile ? '100%' : '680px'"
               :title="`狼人杀对局 ${detail?.record?.roomNo || ''}`">
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="人数">{{ detail.record.playerCount }} 人局</el-descriptions-item>
          <el-descriptions-item label="天数">{{ detail.record.dayNo }}</el-descriptions-item>
          <el-descriptions-item label="结果">{{ detail.record.resultLabel || detail.record.result || '—' }}</el-descriptions-item>
          <el-descriptions-item label="板子">{{ detail.record.ruleSummary }}</el-descriptions-item>
          <el-descriptions-item v-if="detail.endReason" label="终局" :span="2">{{ detail.endReason }}</el-descriptions-item>
        </el-descriptions>
        <h4>全员身份（审计全亮）</h4>
        <div v-for="seat in detail.seats" :key="seat.seatNo" class="werewolf-record__seat">
          <div class="werewolf-record__seat-head">
            <b>{{ seat.seatNo + 1 }}号 <YunduAvatar :name="seat.nickName || seat.userName" :account="seat.userName" :src="seat.avatar" />{{ seat.nickName || seat.userName }}<template v-if="seat.isBot">（AI）</template></b>
            <el-tag v-if="seat.isWinner === 1" type="success" size="small">胜方</el-tag>
            <el-tag v-if="seat.role" :type="seat.role === 'WEREWOLF' ? 'danger' : 'info'" size="small">{{ roleLabel(seat.role) }}</el-tag>
            <small v-if="seat.deathDay">{{ seat.deathDay === 0 ? '存活' : `第${seat.deathDay}天出局` }}<template v-if="seat.deathCause">（{{ causeLabel(seat.deathCause) }}）</template></small>
          </div>
        </div>
        <h4>审计时间线（{{ detail.moves?.length || 0 }} 条）</h4>
        <el-timeline>
          <el-timeline-item v-for="move in detail.moves" :key="move.id"
                            :timestamp="`#${move.moveNo} ${move.nickName ?? '系统'} ${parseTime(move.createTime, '{h}:{i}:{s}') || ''}`">
            <b>{{ move.actionLabel || move.action }}</b><i v-if="move.autoFlag === 1" class="werewolf-record__auto">自动</i>
            <span class="werewolf-record__detail">{{ move.detailJson }}</span>
          </el-timeline-item>
        </el-timeline>
      </template>
    </el-drawer>
  </div>
</template>

<script setup name="WerewolfRecord">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import { getCurrentInstance, reactive, ref } from 'vue'
import { getWerewolfRecordDetail, listWerewolfRecords } from '@/api/game/record'
import { useDevice } from '@/composables/useDevice'

const ROLE_LABELS = { WEREWOLF: '狼人', SEER: '预言家', WITCH: '女巫', HUNTER: '猎人', GUARD: '守卫', VILLAGER: '平民' }
const CAUSE_LABELS = { WOLF_KILL: '夜间遇袭', POISON: '毒杀', EXILE: '投票放逐', SHOT: '猎人枪杀' }

function roleLabel(role) {
  return ROLE_LABELS[role] || role
}

function causeLabel(cause) {
  return CAUSE_LABELS[cause] || cause || ''
}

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
  playerCount: undefined,
  playerKeyword: undefined
})

function statusLabel(status) {
  return statusOptions.find((item) => item.value === status)?.label || status
}

function statusTagType(status) {
  return { WAITING: 'info', PLAYING: 'primary', SETTLED: 'success', CANCELED: 'info', ABORTED: 'warning', EXPIRED: 'info' }[status] || 'info'
}

function resultTagType(result) {
  return { WIN: 'danger', DRAW: 'info' }[result] || 'info'
}

function getList() {
  loading.value = true
  const [beginTime, endTime] = dateRange.value || []
  listWerewolfRecords({ ...queryParams, beginTime, endTime }).then((response) => {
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
  queryParams.playerCount = undefined
  queryParams.playerKeyword = undefined
  dateRange.value = []
  handleQuery()
}

function openDetail(roomId) {
  getWerewolfRecordDetail(roomId).then((response) => {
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
.werewolf-record__seat { margin-bottom:10px;padding:8px 10px;border:1px solid var(--el-border-color-lighter);border-radius:8px; }
.werewolf-record__seat-head { display:flex;align-items:center;gap:8px;margin-bottom:6px;font-size:13px; }
.werewolf-record__delta { margin-left:auto;font-weight:700; }
.werewolf-record__delta.is-plus { color:var(--el-color-danger); }
.werewolf-record__melds { display:flex;flex-wrap:wrap;gap:6px;margin-top:6px;color:var(--admin-muted);font-size:12px; }
.werewolf-record__auto { margin-left:6px;padding:0 5px;color:var(--el-color-warning);border:1px solid currentColor;border-radius:4px;font-size:11px;font-style:normal; }
.werewolf-record__detail { display:block;color:var(--admin-muted);font-size:12px;word-break:break-all; }
.el-drawer h4 { margin:16px 0 8px; }
</style>
