<template>
  <div class="app-container mahjong-record">
    <!-- 后台红中麻将对局记录（菜单 2148）：列表筛选 → 抽屉详情（四家手牌全亮 + 审计时间线） -->
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="玩家">
        <el-input v-model="queryParams.playerKeyword" placeholder="昵称/账号（任一座位）"
                  clearable style="width: 180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="牌池">
        <el-select v-model="queryParams.includeHonors" placeholder="全部" clearable style="width: 130px" @change="handleQuery">
          <el-option label="仅数牌 112 张" :value="0" />
          <el-option label="含字牌 136 张" :value="1" />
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
      <el-table-column label="牌池" width="110" align="center">
        <template #default="{ row }">{{ row.includeHonors === 1 ? '含字牌 136' : '仅数牌 112' }}</template>
      </el-table-column>
      <el-table-column label="规则" prop="ruleSummary" min-width="220" show-overflow-tooltip />
      <el-table-column label="巡数" prop="turnNo" width="60" align="center" />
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

    <!-- 详情抽屉：四家手牌全亮 + 审计时间线 -->
    <el-drawer v-model="detailVisible" :direction="isMobile ? 'btt' : 'rtl'" :size="isMobile ? '100%' : '680px'"
               :title="`红中麻将对局 ${detail?.record?.roomNo || ''}`">
      <template v-if="detail">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="牌池">{{ detail.record.includeHonors === 1 ? '含字牌 136 张' : '仅数牌 112 张' }}</el-descriptions-item>
          <el-descriptions-item label="巡数">{{ detail.record.turnNo }}</el-descriptions-item>
          <el-descriptions-item label="结果">{{ detail.record.resultLabel || detail.record.result || '—' }}</el-descriptions-item>
          <el-descriptions-item label="规则">{{ detail.record.ruleSummary }}</el-descriptions-item>
          <el-descriptions-item v-if="detail.endReason" label="终局" :span="2">{{ detail.endReason }}</el-descriptions-item>
        </el-descriptions>
        <h4>四家手牌（审计全亮）</h4>
        <div v-for="(seat, idx) in detail.seats" :key="seat.seatNo" class="mahjong-record__seat">
          <div class="mahjong-record__seat-head">
            <b><YunduAvatar :name="seat.nickName || seat.userName" :account="seat.userName" :src="seat.avatar" />{{ seat.nickName || seat.userName }}<template v-if="seat.isBot">（AI）</template><template v-if="seat.isDealer"> 庄</template></b>
            <el-tag v-if="seat.isWinner === 1" type="danger" size="small">胡牌</el-tag>
            <span v-if="detail.deltas" class="mahjong-record__delta" :class="{ 'is-plus': detail.deltas[idx] > 0 }">
              {{ detail.deltas[idx] > 0 ? '+' : '' }}{{ detail.deltas[idx] }}
            </span>
            <small v-if="seat.fanTotal">共 {{ seat.fanTotal }} 番</small>
          </div>
          <MahjongTiles :tiles="seat.hand || []" size="mini" />
          <div v-if="seat.melds?.length" class="mahjong-record__melds">
            <span v-for="(meld, mi) in seat.melds" :key="mi">
              <MahjongTiles :tiles="Array.from({ length: meld.count || 3 }, (_, i) => meld.kind === 'CHI' ? (Number(meld.tile[0]) + i) + meld.tile[1] : meld.tile)" size="tiny" />{{ meld.kindLabel }}
            </span>
          </div>
        </div>
        <h4>审计时间线（{{ detail.moves?.length || 0 }} 条）</h4>
        <el-timeline>
          <el-timeline-item v-for="move in detail.moves" :key="move.id"
                            :timestamp="`#${move.moveNo} ${move.nickName ?? '系统'} ${parseTime(move.createTime, '{h}:{i}:{s}') || ''}`">
            <b>{{ move.actionLabel || move.action }}</b><i v-if="move.autoFlag === 1" class="mahjong-record__auto">自动</i>
            <span class="mahjong-record__detail">{{ move.detailJson }}</span>
          </el-timeline-item>
        </el-timeline>
      </template>
    </el-drawer>
  </div>
</template>

<script setup name="MahjongRecord">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { useYunduRows } from '@/layout/components/useYunduRows'
import { getCurrentInstance, reactive, ref } from 'vue'
import { getMahjongRecordDetail, listMahjongRecords } from '@/api/game/record'
import { useDevice } from '@/composables/useDevice'
import MahjongTiles from '@/components/MahjongTiles/index.vue'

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
  includeHonors: undefined,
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
  listMahjongRecords({ ...queryParams, beginTime, endTime }).then((response) => {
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
  queryParams.includeHonors = undefined
  queryParams.playerKeyword = undefined
  dateRange.value = []
  handleQuery()
}

function openDetail(roomId) {
  getMahjongRecordDetail(roomId).then((response) => {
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
.mahjong-record__seat { margin-bottom:10px;padding:8px 10px;border:1px solid var(--el-border-color-lighter);border-radius:8px; }
.mahjong-record__seat-head { display:flex;align-items:center;gap:8px;margin-bottom:6px;font-size:13px; }
.mahjong-record__delta { margin-left:auto;font-weight:700; }
.mahjong-record__delta.is-plus { color:var(--el-color-danger); }
.mahjong-record__melds { display:flex;flex-wrap:wrap;gap:6px;margin-top:6px;color:var(--admin-muted);font-size:12px; }
.mahjong-record__auto { margin-left:6px;padding:0 5px;color:var(--el-color-warning);border:1px solid currentColor;border-radius:4px;font-size:11px;font-style:normal; }
.mahjong-record__detail { display:block;color:var(--admin-muted);font-size:12px;word-break:break-all; }
.el-drawer h4 { margin:16px 0 8px; }
</style>
