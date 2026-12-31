<template>
  <div class="app-container game-record">
    <!-- 后台对局记录（菜单 2125）：五子棋/斗地主双数据源，列表筛选 → 抽屉详情（棋盘回放或牌局时间线） -->
    <el-form :inline="true" @submit.prevent>
      <el-form-item label="游戏类型">
        <el-select v-model="queryParams.typeCode" placeholder="五子棋" style="width: 130px" @change="handleTypeChange">
          <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="玩家">
        <el-input v-model="queryParams.playerKeyword" :placeholder="isDdz ? '昵称/账号（任一座位）' : '昵称/账号（黑或白）'"
                  clearable style="width: 180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item v-if="isDdz" label="人数">
        <el-select v-model="queryParams.playerMode" placeholder="全部" clearable style="width: 110px" @change="handleQuery">
          <el-option label="3 人局" :value="3" />
          <el-option label="4 人局" :value="4" />
        </el-select>
      </el-form-item>
      <el-form-item label="结果">
        <el-select v-model="queryParams.result" placeholder="全部" clearable style="width: 150px" @change="handleQuery">
          <el-option v-for="item in resultOptions" :key="item.value" :label="item.label" :value="item.value" />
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

    <!-- 五子棋列表（双人模型） -->
    <el-table @row-click="previewYunduRow" v-if="!isDdz" v-loading="loading" :data="recordList">
      <el-table-column label="对局ID" prop="roomId" width="80" align="center" />
      <el-table-column label="游戏" width="80" align="center">
        <template #default="{ row }">{{ typeName(row.gameType) }}</template>
      </el-table-column>
      <el-table-column label="房间号" prop="roomNo" width="160" show-overflow-tooltip />
      <el-table-column label="黑方" min-width="120" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="stone-dot is-black"></span><YunduAvatar v-if="row.blackNickName || row.blackUserName" :name="row.blackNickName || row.blackUserName" :account="row.blackUserName" :src="row.blackAvatar" />{{ row.blackNickName || row.blackUserName || '—' }}
        </template>
      </el-table-column>
      <el-table-column label="白方" min-width="120" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="stone-dot is-white"></span><YunduAvatar v-if="row.whiteNickName || row.whiteUserName" :name="row.whiteNickName || row.whiteUserName" :account="row.whiteUserName" :src="row.whiteAvatar" />{{ row.whiteNickName || row.whiteUserName || '—' }}
        </template>
      </el-table-column>
      <el-table-column label="胜者" min-width="110" show-overflow-tooltip>
        <template #default="{ row }">
          <el-tag v-if="row.winnerNickName" type="success" size="small" effect="plain"><YunduAvatar v-if="row.winnerNickName || row.winnerUserName" :name="row.winnerNickName || row.winnerUserName" :account="row.winnerUserName" :src="row.winnerAvatar" />{{ row.winnerNickName }}</el-tag>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="结果" width="120" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.result" :type="resultTagType(row.result)" size="small">{{ resultLabel(row.result) }}</el-tag>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="步数" prop="moveCount" width="70" align="center" />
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
      <el-table-column label="操作" width="90" fixed="right" align="center">
        <template #default="{ row }">
          <el-button link type="primary" v-hasPermi="['game:record:query']" @click="openDetail(row)">详情</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 斗地主列表（多人座位模型） -->
    <el-table @row-click="previewYunduRow" v-else v-loading="loading" :data="recordList">
      <el-table-column label="对局ID" prop="roomId" width="80" align="center" />
      <el-table-column label="游戏" width="80" align="center">
        <template #default>斗地主</template>
      </el-table-column>
      <el-table-column label="房间号" prop="roomNo" width="160" show-overflow-tooltip />
      <el-table-column label="人数" width="70" align="center">
        <template #default="{ row }">{{ row.playerMode }} 人</template>
      </el-table-column>
      <el-table-column label="玩家（座位顺序）" min-width="220" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-for="(seat, index) in row.seats || []" :key="seat.seatNo">
            <template v-if="index > 0">、</template>
            <i class="ddz-role" :class="{ 'is-landlord': seat.role === 1 }">{{ seat.role === 1 ? '地主' : seat.role === 2 ? '农民' : '未定' }}</i>
            <YunduAvatar :name="seat.nickName || seat.userName" :account="seat.userName" :src="seat.avatar" />{{ seat.nickName || seat.userName || '?' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="结果" width="110" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.result" :type="resultTagType(row.result)" size="small">{{ resultLabel(row.result) }}</el-tag>
          <span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="倍数" width="70" align="center">
        <template #default="{ row }">{{ row.multiplier ? `×${row.multiplier}` : '—' }}</template>
      </el-table-column>
      <el-table-column label="发牌轮" prop="roundNo" width="70" align="center" />
      <el-table-column label="动作数" prop="moveCount" width="70" align="center" />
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
      <el-table-column label="操作" width="90" fixed="right" align="center">
        <template #default="{ row }">
          <el-button link type="primary" v-hasPermi="['game:record:query']" @click="openDetail(row)">详情</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <!-- 五子棋详情抽屉：信息 + 最终棋盘 + 按步回放 + 原始数据 -->
    <el-drawer v-if="!isDdz" v-model="drawerVisible" :direction="isMobile ? 'btt' : 'rtl'"
               :size="isMobile ? '100%' : '860px'" class="game-record-drawer">
      <template #header>
        <div class="drawer-head">
          <div class="head-title">{{ typeName(detail.gameType) }} · 房间 {{ detail.roomNo }}</div>
          <div class="head-sub">
            对局 #{{ detail.roomId }} · {{ statusLabel(detail.status) }}
            <template v-if="detail.result"> · {{ resultLabel(detail.result) }}</template>
            · {{ detail.moveCount || 0 }} 手
          </div>
        </div>
      </template>

      <el-descriptions :column="isMobile ? 1 : 2" border size="small" class="detail-desc">
        <el-descriptions-item label="黑方">
          <YunduAvatar v-if="detail.blackNickName || detail.blackUserName" :name="detail.blackNickName || detail.blackUserName" :account="detail.blackUserName" :src="detail.blackAvatar" />{{ detail.blackNickName || detail.blackUserName || '—' }}（编号 {{ detail.blackPlayerId || '—' }}）
        </el-descriptions-item>
        <el-descriptions-item label="白方">
          <YunduAvatar v-if="detail.whiteNickName || detail.whiteUserName" :name="detail.whiteNickName || detail.whiteUserName" :account="detail.whiteUserName" :src="detail.whiteAvatar" />{{ detail.whiteNickName || detail.whiteUserName || '—' }}（编号 {{ detail.whitePlayerId || '—' }}）
        </el-descriptions-item>
        <el-descriptions-item label="胜者"><YunduAvatar v-if="detail.winnerNickName || detail.winnerUserName" :name="detail.winnerNickName || detail.winnerUserName" :account="detail.winnerUserName" :src="detail.winnerAvatar" />{{ detail.winnerNickName || '—（平局/未终局）' }}</el-descriptions-item>
        <el-descriptions-item label="结束原因">{{ detail.result ? resultLabel(detail.result) : '—' }}</el-descriptions-item>
        <el-descriptions-item label="开始时间">{{ parseTime(detail.startTime) || '—' }}</el-descriptions-item>
        <el-descriptions-item label="结束时间">{{ parseTime(detail.endTime) || '—' }}</el-descriptions-item>
      </el-descriptions>

      <div v-if="detail.finalBoard?.length" class="board-block">
        <div class="board-block__title">
          {{ replayStep >= 0 && replayStep < (detail.moves?.length || 0) ? '回放棋盘' : '最终棋盘' }}
          <span v-if="replayStep > 0 && replayStep < (detail.moves || []).length">（第 {{ replayStep }} / {{ detail.moves.length }} 手）</span>
        </div>
        <div class="board-block__wrap">
          <GomokuBoard :board="replayBoard" :last-move="replayLastMove" :size-px="isMobile ? 300 : 420" />
        </div>
        <div class="board-block__acts">
          <el-button size="small" @click="replayStep = 0">开局</el-button>
          <el-button size="small" :disabled="replayStep <= 0" @click="replayStep -= 1">上一手</el-button>
          <el-button size="small" :disabled="replayStep >= (detail.moves?.length || 0)" @click="replayStep += 1">下一手</el-button>
          <el-button size="small" @click="replayStep = detail.moves?.length || 0">终局</el-button>
          <el-slider v-model="replayStep" :min="0" :max="detail.moves?.length || 0" :step="1"
                     style="flex:1; margin: 0 6px 0 14px" />
        </div>
      </div>
      <el-empty v-else description="无棋盘数据（未开局/流局）" :image-size="70" />

      <el-collapse class="raw-collapse">
        <el-collapse-item title="落子记录（game_move）" name="moves">
          <el-table :data="detail.moves" size="small" max-height="320">
            <el-table-column label="步" prop="moveNo" width="60" align="center" />
            <el-table-column label="颜色" width="70" align="center">
              <template #default="{ row }">
                <span class="stone-dot" :class="row.color === 1 ? 'is-black' : 'is-white'"></span>{{ row.color === 1 ? '黑' : '白' }}
              </template>
            </el-table-column>
            <el-table-column label="坐标" width="110" align="center">
              <template #default="{ row }">({{ row.x + 1 }}, {{ row.y + 1 }})</template>
            </el-table-column>
            <el-table-column label="玩家ID" prop="playerId" width="90" align="center" />
            <el-table-column label="时间">
              <template #default="{ row }">{{ parseTime(row.createTime) }}</template>
            </el-table-column>
          </el-table>
        </el-collapse-item>
        <el-collapse-item title="原始 final_board_json" name="raw">
          <pre class="raw-json">{{ detail.finalBoardJson || '（无）' }}</pre>
        </el-collapse-item>
      </el-collapse>
    </el-drawer>

    <!-- 斗地主详情抽屉：座位/角色/胜负 + 牌局动作时间线 + 原始发牌数据 -->
    <el-drawer v-else v-model="drawerVisible" :direction="isMobile ? 'btt' : 'rtl'"
               :size="isMobile ? '100%' : '860px'" class="game-record-drawer">
      <template #header>
        <div class="drawer-head">
          <div class="head-title">斗地主 · 房间 {{ detail.roomNo }}</div>
          <div class="head-sub">
            对局 #{{ detail.roomId }} · {{ detail.playerMode }} 人局 · {{ statusLabel(detail.status) }}
            <template v-if="detail.result"> · {{ resultLabel(detail.result) }}</template>
            <template v-if="detail.multiplier"> · {{ detail.multiplier }} 倍</template>
            · {{ detail.moveCount || 0 }} 个动作
          </div>
        </div>
      </template>

      <el-descriptions :column="isMobile ? 1 : 2" border size="small" class="detail-desc">
        <el-descriptions-item v-for="seat in detail.seats || []" :key="seat.seatNo"
                              :label="`座位 ${seat.seatNo}${seat.seatNo === detail.landlordSeat ? '（地主）' : ''}`">
          <span :class="{ 'ddz-winner': seat.isWinner === 1 }">
            <YunduAvatar :name="seat.nickName || seat.userName" :account="seat.userName" :src="seat.avatar" />{{ seat.nickName || seat.userName || '—' }}
          </span>
          （编号 {{ seat.userId }} · {{ seat.role === 1 ? '地主' : seat.role === 2 ? '农民' : '未定' }}
          <template v-if="seat.bidScore != null"> · 叫 {{ seat.bidScore === 0 ? '不叫' : seat.bidScore + ' 分' }}</template>
          <template v-if="seat.isWinner === 1"> · 胜</template>）
        </el-descriptions-item>
        <el-descriptions-item label="最终倍数">{{ detail.multiplier ? `${detail.multiplier} 倍${detail.springFlag === 1 ? '（含春天/反春天）' : ''}` : '—' }}</el-descriptions-item>
        <el-descriptions-item label="发牌轮次">第 {{ detail.roundNo || 1 }} 轮</el-descriptions-item>
        <el-descriptions-item label="开始时间">{{ parseTime(detail.startTime) || '—' }}</el-descriptions-item>
        <el-descriptions-item label="结束时间">{{ parseTime(detail.endTime) || '—' }}</el-descriptions-item>
      </el-descriptions>

      <el-collapse class="raw-collapse" model-value="moves">
        <el-collapse-item title="动作时间线（game_ddz_move）" name="moves">
          <div class="ddz-timeline">
            <div v-for="move in detail.moves || []" :key="move.moveNo" class="ddz-timeline__item">
              <span class="ddz-timeline__no">{{ move.moveNo }}</span>
              <span class="ddz-timeline__label">{{ ddzMoveLabel(move) }}</span>
              <DdzCards v-if="move.action === 'PLAY' && move.cards?.length" :cards="move.cards" size="mini" />
              <span v-else-if="move.action === 'DEAL' && move.dealHands" class="ddz-timeline__deal">
                <span v-for="(hand, seatNo) in move.dealHands" :key="seatNo" class="ddz-timeline__deal-seat">
                  <small>{{ seatNick(detail, Number(seatNo)) }}（{{ Number(seatNo) === detail.landlordSeat ? '地主' : '农民' }}）：</small>
                  <DdzCards :cards="hand" size="mini" />
                </span>
              </span>
              <span v-if="move.multiplierAfter" class="ddz-timeline__mult">×{{ move.multiplierAfter }}</span>
            </div>
          </div>
        </el-collapse-item>
        <el-collapse-item title="原始发牌数据（deal cards_json）" name="raw">
          <pre class="raw-json">{{ detail.dealJson || '（无）' }}</pre>
        </el-collapse-item>
      </el-collapse>
    </el-drawer>
  </div>
</template>

<script setup name="GameRecord">
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import ydAuth from '@/plugins/auth'
import { useYunduRows } from '@/layout/components/useYunduRows'
import { listGameRecords, getGameRecordDetail } from '@/api/game/record'
import { listDdzRecords, getDdzRecordDetail } from '@/api/game/ddz'
import { useDevice } from '@/composables/useDevice'
import { parseTime } from '@/utils/lxq'
import GomokuBoard from '@/components/GomokuBoard/index.vue'
import DdzCards from '@/components/DdzCards/index.vue'
import { applyMoves, cloneBoard, emptyBoard } from '@/screen/features/game/replay'

const { isMobile } = useDevice()

const loading = ref(false)
const recordList = ref([])
const total = ref(0)
const dateRange = ref([])
const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  typeCode: 'gomoku',
  playerKeyword: undefined,
  result: undefined,
  status: undefined,
  playerMode: undefined
})

const typeOptions = [
  { value: 'gomoku', label: '五子棋' },
  { value: 'ddz', label: '斗地主' }
]
const gomokuStatusOptions = [
  { value: 'WAITING', label: '等待邀请' },
  { value: 'INVITING', label: '等待响应' },
  { value: 'PLAYING', label: '进行中' },
  { value: 'FINISHED', label: '已结束' },
  { value: 'CANCELED', label: '已取消' },
  { value: 'EXPIRED', label: '已过期' }
]
const ddzStatusOptions = [
  { value: 'WAITING', label: '等待入座' },
  { value: 'BIDDING', label: '叫分中' },
  { value: 'PLAYING', label: '出牌中' },
  { value: 'SETTLED', label: '已结算' },
  { value: 'CANCELED', label: '已取消' },
  { value: 'ABORTED', label: '已流局' },
  { value: 'EXPIRED', label: '已过期' }
]
const gomokuResultOptions = [
  { value: 'BLACK_WIN', label: '黑方获胜' },
  { value: 'WHITE_WIN', label: '白方获胜' },
  { value: 'DRAW', label: '平局' },
  { value: 'BLACK_RESIGN', label: '黑方认输' },
  { value: 'WHITE_RESIGN', label: '白方认输' },
  { value: 'BLACK_TIMEOUT', label: '黑方断线判负' },
  { value: 'WHITE_TIMEOUT', label: '白方断线判负' },
  { value: 'ABORTED', label: '流局' }
]
const ddzResultOptions = [
  { value: 'LANDLORD_WIN', label: '地主获胜' },
  { value: 'FARMER_WIN', label: '农民获胜' }
]

const isDdz = computed(() => queryParams.typeCode === 'ddz')
const statusOptions = computed(() => (isDdz.value ? ddzStatusOptions : gomokuStatusOptions))
const resultOptions = computed(() => (isDdz.value ? ddzResultOptions : gomokuResultOptions))

const drawerVisible = ref(false)
const detail = ref({})
const replayStep = ref(0)

/** 回放棋盘：终局棋盘清空后按前 N 手重建（与门户历史页同一套 replay 工具） */
const replayBoard = computed(() => {
  const moves = detail.value.moves || []
  if (!moves.length || replayStep.value >= moves.length) {
    return cloneBoard(detail.value.finalBoard?.length ? detail.value.finalBoard : emptyBoard(detail.value.boardSize || 15))
  }
  const empty = emptyBoard(detail.value.boardSize || 15)
  return applyMoves(empty, moves, replayStep.value)
})

const replayLastMove = computed(() => {
  const moves = detail.value.moves || []
  if (replayStep.value > 0 && replayStep.value <= moves.length) return moves[replayStep.value - 1]
  return moves.length ? moves[moves.length - 1] : null
})

function getList() {
  loading.value = true
  const params = {
    ...queryParams,
    beginTime: dateRange.value?.[0],
    endTime: dateRange.value?.[1]
  }
  if (isDdz.value) {
    listDdzRecords(params).then((res) => {
      recordList.value = res.data?.records || []
      total.value = Number(res.data?.total || 0)
    }).finally(() => {
      loading.value = false
    })
    return
  }
  listGameRecords(params).then((res) => {
    recordList.value = res.data?.records || []
    total.value = Number(res.data?.total || 0)
  }).finally(() => {
    loading.value = false
  })
}

/** 切换游戏类型：状态/结果筛选取值集不同，先清空再查询 */
function handleTypeChange() {
  queryParams.result = undefined
  queryParams.status = undefined
  queryParams.playerMode = undefined
  handleQuery()
}

function handleQuery() {
  queryParams.pageNum = 1
  getList()
}

function resetQuery() {
  dateRange.value = []
  queryParams.pageNum = 1
  queryParams.playerKeyword = undefined
  queryParams.result = undefined
  queryParams.status = undefined
  queryParams.playerMode = undefined
  getList()
}

function openDetail(row) {
  if (isDdz.value) {
    getDdzRecordDetail(row.roomId).then((res) => {
      detail.value = res.data || {}
      drawerVisible.value = true
    })
    return
  }
  getGameRecordDetail(row.roomId).then((res) => {
    detail.value = res.data || {}
    replayStep.value = (detail.value.moves || []).length
    drawerVisible.value = true
  })
}

function typeName(code) {
  return typeOptions.find((item) => item.value === code)?.label || code || '—'
}

function resultLabel(code) {
  return resultOptions.value.find((item) => item.value === code)?.label || code
}

function statusLabel(code) {
  return statusOptions.value.find((item) => item.value === code)?.label || code
}

function seatNick(detailRow, seatNo) {
  const seat = detailRow.seats?.find((item) => item.seatNo === seatNo)
  return seat?.nickName || seat?.userName || `${seatNo} 号`
}

function ddzMoveLabel(move) {
  const name = move.nickName || `${move.seatNo} 号座位`
  const autoMark = (isBid3) => (move.auto ? (isBid3 ? '（系统指定地主）' : '（超时）') : '')
  if (move.action === 'DEAL') return '发牌'
  if (move.action === 'BID') return `${name}：${move.bidScore === 0 ? '不叫' : `${move.bidScore} 分`}${autoMark(move.bidScore === 3)}`
  if (move.action === 'PASS') return `${name}：不出${autoMark(false)}`
  if (move.action === 'SETTLE') return '结算'
  return `${name} 出牌`
}

function resultTagType(code) {
  if (code === 'DRAW' || code === 'ABORTED') return 'info'
  if (code?.endsWith('RESIGN') || code?.endsWith('TIMEOUT')) return 'warning'
  return 'success'
}

function statusTagType(code) {
  return { PLAYING: 'primary', BIDDING: 'primary', FINISHED: 'success', SETTLED: 'success', CANCELED: 'info', EXPIRED: 'info', ABORTED: 'info' }[code] || 'info'
}

getList()

const previewYunduRow = useYunduRows({
  rows: () => recordList.value,
  fields: { 对局编号: 'roomId', 房间号: 'roomNo', 动作数: 'moveCount', 开始时间: 'startTime' },
  detail: () => ydAuth.hasPermi('game:record:query') ? openDetail : null,
})
</script>

<style scoped>
.game-record .stone-dot { display:inline-block;width:10px;height:10px;margin-right:5px;border:1px solid #999;border-radius:50%;vertical-align:-1px; }
.game-record .stone-dot.is-black { background:#1a1a1a; }
.game-record .stone-dot.is-white { background:#fff; }
.game-record .ddz-role { font-size:11px;font-style:normal;color:var(--admin-muted); }
.game-record .ddz-role.is-landlord { color:var(--el-color-danger);font-weight:700; }
.game-record .ddz-winner { color:var(--el-color-success);font-weight:700; }
.drawer-head { display:flex;flex-direction:column;gap:2px; }
.drawer-head .head-title { font-size:15px;font-weight:700; }
.drawer-head .head-sub { color:var(--admin-muted);font-size:12px; }
.detail-desc { margin-bottom:16px; }
.board-block { display:flex;flex-direction:column;gap:10px;align-items:flex-start; }
.board-block__title { color:var(--admin-text);font-size:13px;font-weight:700; }
.board-block__title span { color:var(--admin-muted);font-weight:400;font-size:12px; }
.board-block__wrap { max-width:100%;overflow:auto;padding-bottom:4px; }
.board-block__acts { display:flex;width:100%;align-items:center;gap:0; }
.raw-collapse { margin-top:18px; }
.raw-json { max-height:260px;margin:0;padding:10px;overflow:auto;color:var(--el-text-color-regular);background:var(--admin-header);border-radius:6px;font-size:11px;white-space:pre-wrap;word-break:break-all; }
.ddz-timeline { display:flex;flex-direction:column;gap:2px; }
.ddz-timeline__item { display:flex;align-items:center;gap:10px;padding:7px 0;border-bottom:1px dashed #ebeef5; }
.ddz-timeline__no { flex:0 0 28px;color:var(--admin-muted);font-size:11px;text-align:right; }
.ddz-timeline__label { flex:0 0 auto;color:var(--admin-text);font-size:12px; }
.ddz-timeline__deal { display:flex;flex-direction:column;gap:6px; }
.ddz-timeline__deal-seat { display:flex;align-items:center;gap:5px;flex-wrap:wrap; }
.ddz-timeline__deal-seat small { color:var(--admin-muted);font-size:11px; }
.ddz-timeline__mult { color:var(--el-color-danger);font-size:11px;font-weight:700; }
</style>
