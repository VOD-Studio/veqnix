<template>
  <div class="app-container resume-admin">
    <div class="panel">
      <div class="filter-bar">
        <el-select v-model="ipFilterBanned" placeholder="封禁状态" clearable class="filter-banned">
          <el-option label="启用" :value="false"></el-option>
          <el-option label="已封禁" :value="true"></el-option>
        </el-select>
        <button class="filter-btn" @click="searchIps">🔍 查询</button>
        <button class="filter-btn ghost" @click="resetIpFilter">重置</button>
      </div>
      <div class="toolbar">
        <span class="count">共 {{ ipTotal }} 个来访 IP · 被封禁的 IP 将无法使用本系统</span>
        <a href="javascript:void(0)" class="refresh-link" @click="loadIps">⟳ 刷新</a>
      </div>
      <div v-if="ipRows.length === 0" class="empty">暂无符合条件的 IP 记录</div>
      <div class="table-wrap" v-else>
        <table>
          <thead><tr><th>IP 地址</th><th>提交次数</th><th>求职者</th><th>首次提交</th><th>最近提交</th><th>状态</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="r in ipRows" :key="r.ip" :class="{ 'banned-row': r.banned }">
              <td><span class="ip-text">{{ r.ip }}</span></td>
              <td>{{ r.submitCount }}</td>
              <td><span class="names">{{ r.candidateNames.join('、') || '—' }}<template v-if="r.candidateCount > 5"> 等 {{ r.candidateCount }} 人</template></span></td>
              <td class="cell-time">{{ fmt(r.firstSeenAt) }}</td>
              <td class="cell-time">{{ fmt(r.lastSeenAt) }}</td>
              <td>
                <el-tag v-if="r.banned" type="danger" size="small" effect="light" round>已封禁</el-tag>
                <el-tag v-else type="success" size="small" effect="light" round>启用</el-tag>
                <div v-if="r.banned && r.banReason" class="reason">{{ r.banReason }}</div>
              </td>
              <td class="cell-nowrap">
                <button class="op-btn" @click="showIpCandidates(r)">查看求职者</button>
                <button v-if="!r.banned" class="op-btn danger" @click="banIp(r)">封禁</button>
                <button v-else class="op-btn success" @click="unbanIp(r)">解封</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="pager">
        <el-pagination v-model:current-page="ipPage" v-model:page-size="ipSize" :total="ipTotal"
                       :page-sizes="[5, 10, 20, 50]" layout="total, sizes, prev, pager, next"
                       background @current-change="loadIps" @size-change="searchIps"/>
      </div>
    </div>

    <!-- 某 IP 的求职者明细弹窗 -->
    <el-dialog v-model="ipCandDialog" :title="'IP ' + currentIp + ' 的求职者'" width="720px">
      <div v-if="ipCandidates.length === 0" class="empty">该 IP 下暂无求职者记录</div>
      <div class="table-wrap" v-else>
        <table>
          <thead><tr><th>姓名</th><th>联系方式</th><th>意向岗位</th><th>提交时间</th><th>流程状态</th><th>评定</th><th></th></tr></thead>
          <tbody>
            <tr v-for="c in ipCandidates" :key="c.candidateId">
              <td class="cell-strong">{{ c.name }}</td>
              <td class="cell-small">{{ c.phone }}<br>{{ c.email }}</td>
              <td>{{ c.targetPosition || '—' }}</td>
              <td class="cell-time">{{ fmt(c.createdAt) }}</td>
              <td><el-tag size="small" effect="light" round :type="statusType(c.status)">{{ statusText(c.status) }}</el-tag></td>
              <td><template v-if="c.finalGrade"><b class="r-grade">{{ c.finalGrade }}</b> 级 · {{ c.finalScore }} 分</template><template v-else>—</template></td>
              <td><a v-if="c.flowId" href="javascript:void(0)" class="link" @click="goBoard(c.flowId)">详情 →</a></td>
            </tr>
          </tbody>
        </table>
      </div>
    </el-dialog>
  </div>
</template>

<script setup name="ResumeIps">
import feedback from '@/utils/feedback'
import { ElMessageBox } from 'element-plus'
import { listIps, listIpCandidates, banIp as banIpApi, unbanIp as unbanIpApi } from '@/api/resume'
import { fmt, statusText, statusType } from './common'

const router = useRouter()

const ipRows = ref([])
const ipCandDialog = ref(false)
const currentIp = ref('')
const ipCandidates = ref([])
const ipPage = ref(1)
const ipSize = ref(10)
const ipTotal = ref(0)
const ipFilterBanned = ref('')

/** 查看详情：候选人看板详情模式（与「启动智能筛选」同一页面，?flowId= 加载历史流程；常量隐藏路由注册在 /admin/resume/board，见 router/index.js） */
function goBoard(flowId) {
  if (flowId) router.push({ path: '/admin/resume/board', query: { flowId } })
}

async function loadIps() {
  try {
    const data = await listIps({ page: ipPage.value, size: ipSize.value, banned: ipFilterBanned.value === '' ? undefined : ipFilterBanned.value })
    ipRows.value = data.records
    ipTotal.value = data.total
  } catch (e) { /* 拦截器已提示 */ }
}

function searchIps() { ipPage.value = 1; loadIps() }
function resetIpFilter() { ipFilterBanned.value = ''; searchIps() }

async function showIpCandidates(r) {
  currentIp.value = r.ip
  ipCandidates.value = []
  ipCandDialog.value = true
  try { ipCandidates.value = await listIpCandidates(r.ip) } catch (e) { /* 拦截器已提示 */ }
}

async function banIp(r) {
  let reason = ''
  try {
    const res = await ElMessageBox.prompt(
      '封禁后该 IP 将无法使用本系统（所有页面与接口均返回 403）', '封禁 ' + r.ip,
      { confirmButtonText: '确认封禁', cancelButtonText: '取消', inputPlaceholder: '封禁原因（可选）' })
    reason = res.value || ''
  } catch (e) { return }
  try {
    await banIpApi({ ip: r.ip, reason })
    feedback.success('已封禁 ' + r.ip)
    await loadIps()
  } catch (e) { /* 拦截器已提示 */ }
}

async function unbanIp(r) {
  try {
    await ElMessageBox.confirm('解封 IP「' + r.ip + '」？', '提示', { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' })
  } catch (e) { return }
  try {
    await unbanIpApi({ ip: r.ip })
    feedback.success('已解封 ' + r.ip)
    await loadIps()
  } catch (e) { /* 拦截器已提示 */ }
}

onMounted(loadIps)
</script>

<style scoped>
.resume-admin {
  --ink: var(--admin-text);
  --muted: var(--admin-muted);
  --line: var(--admin-divider);
  --accent: var(--admin-accent);
  --success: var(--el-color-success);
  --danger: var(--el-color-danger);
  --surface: var(--admin-surface);
  --surface-soft: var(--el-fill-color-extra-light);
  --fail-text: var(--el-color-danger);
  --accent-bg: var(--admin-selected);
  --accent-line: var(--el-color-primary-light-5);
  --row-line: var(--admin-divider);
  --ban-bg: var(--el-color-danger-light-9);
}


.panel { background: var(--surface); border: 1px solid var(--line); border-radius: 16px; padding: 20px 22px;
}

.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; flex-wrap: wrap; gap: 8px; }
.count { font-size: 12.5px; color: var(--muted); }
.refresh-link { font-size: 12.5px; color: var(--accent); text-decoration: none; }
.refresh-link:hover { text-decoration: underline; }

.table-wrap { overflow-x: auto; }
table { width: 100%; border-collapse: collapse; font-size: 13px; min-width: 640px; color: var(--ink); }
th { text-align: left; font-size: 11px; letter-spacing: 1px; color: var(--muted); font-weight: 600;
     padding: 8px 10px; border-bottom: 1px solid var(--line); background: var(--admin-header); white-space: nowrap; }
td { padding: 11px 10px; border-bottom: 1px solid var(--row-line); vertical-align: top; word-break: break-all; }
tbody tr:nth-child(even):not(.banned-row) { background: var(--el-fill-color-lighter); }
tbody tr:hover:not(.banned-row) { background: var(--admin-hover); }
tr:last-child td { border-bottom: none; }
.cell-strong { font-weight: 700; }
.cell-small { font-size: 12px; }
.cell-time { font-size: 12px; color: var(--muted); }
.cell-nowrap { white-space: nowrap; }

.op-btn { border: none; background: none; cursor: pointer; font-size: 12.5px; padding: 2px 6px; color: var(--accent); }
.op-btn.danger { color: var(--danger); }
.op-btn.success { color: var(--success); }

tr.banned-row { background: var(--ban-bg); }
.ip-text { font-family: var(--admin-mono); font-weight: 700; }
.names { font-size: 12px; color: var(--muted); }
.reason { font-size: 12px; color: var(--fail-text); }
.r-grade { font-weight: 800; color: var(--accent); font-size: 16px; }

.empty { text-align: center; color: var(--muted); padding: 50px 0; font-size: 14px; }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; }

.filter-bar { display: flex; gap: 10px; flex-wrap: wrap; align-items: center; background: var(--surface-soft);
              border: 1px solid var(--line); border-radius: 12px; padding: 12px 14px; margin-bottom: 14px; }
.filter-banned { width: 140px; }
.filter-btn { border: none; cursor: pointer; border-radius: 8px; padding: 8px 18px; font-size: 12.5px;
              font-weight: 700; color: var(--portal-on-primary); background: var(--portal-primary);
              transition: transform .2s; }
.filter-btn:hover { transform: translateY(-1px); }
.filter-btn.ghost { background: var(--accent-bg); color: var(--accent); border: 1px solid var(--accent-line); }

.link { color: var(--accent); text-decoration: none; font-size: 12.5px; }
.link:hover { text-decoration: underline; }

/* ===== 移动端适配 ===== */
@media (max-width: 640px) {
  .panel { padding: 14px 12px; }
  .resume-admin :deep(.el-dialog) { width: 94% !important; }
  .filter-banned { width: 100%; }
  .filter-btn { flex: 1; }
  .pager { justify-content: center; overflow-x: auto; }
}
</style>
