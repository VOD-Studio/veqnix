<template>
  <div class="app-container resume-admin">
    <div class="panel">
      <div class="toolbar">
        <span class="count">共 {{ positions.length }} 个岗位</span>
        <button v-if="canManagePositions" class="add-btn" @click="openPositionDialog(null)">＋ 新增岗位</button>
      </div>
      <div class="table-wrap">
        <table>
          <thead><tr><th>岗位名称</th><th>公司 / 城市</th><th>类别</th><th>必需技能</th><th>最低年限</th><th>薪资范围</th><th>岗位要求</th><th>启用</th><th v-if="canManagePositions">操作</th></tr></thead>
          <tbody>
            <tr v-for="p in positions" :key="p.id">
              <td class="cell-strong">{{ p.name }}</td>
              <td>{{ [p.company, p.city].filter(Boolean).join(' · ') || '—' }}</td>
              <td>{{ p.category || '—' }}</td>
              <td class="cell-small">{{ p.requiredSkills || '—' }}</td>
              <td>{{ p.minWorkYears != null ? p.minWorkYears + ' 年' : '—' }}</td>
              <td>{{ p.salaryRange || '—' }}</td>
              <td><span class="req-text">{{ p.requirements || '—' }}</span></td>
              <td><el-switch :model-value="!!p.enabled" :disabled="!canManagePositions" @change="togglePosition(p)"/></td>
              <td v-if="canManagePositions" class="cell-nowrap">
                <button class="op-btn" @click="openPositionDialog(p)">编辑</button>
                <button class="op-btn danger" @click="deletePosition(p)">删除</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <!-- 岗位编辑弹窗 -->
    <el-dialog v-model="positionDialog" :title="positionForm.id ? '编辑岗位' : '新增岗位'" width="560px">
      <el-form label-position="top">
        <el-form-item label="岗位名称 *"><el-input v-model="positionForm.name" placeholder="如 Java高级开发"/></el-form-item>
        <el-form-item label="岗位类别">
          <el-select v-model="positionForm.category" class="full-width" filterable allow-create
                     default-first-option placeholder="选择内置类别，或直接输入自定义类别后回车">
            <el-option label="IT 技术" value="IT"/>
            <el-option label="产品" value="PRODUCT"/>
            <el-option label="设计" value="DESIGN"/>
            <el-option label="运营" value="OPERATION"/>
            <el-option label="市场营销" value="MARKETING"/>
            <el-option label="销售商务" value="SALES"/>
            <el-option label="人事/行政/职能" value="HR"/>
            <el-option label="其他" value="OTHER"/>
          </el-select>
        </el-form-item>
        <el-form-item label="必需技能（逗号分隔，初筛技能匹配用）"><el-input v-model="positionForm.requiredSkills" placeholder="Java,Spring,MySQL"/></el-form-item>
        <div class="form-row3">
          <el-form-item label="最低年限"><el-input-number v-model="positionForm.minWorkYears" :min="0" :max="30" class="full-width"/></el-form-item>
          <el-form-item label="薪资范围"><el-input v-model="positionForm.salaryRange" placeholder="20K-35K·13薪"/></el-form-item>
          <el-form-item label="招聘人数"><el-input-number v-model="positionForm.headcount" :min="1" :max="99" class="full-width"/></el-form-item>
        </div>
        <div class="form-row3">
          <el-form-item label="公司名称"><el-input v-model="positionForm.company" maxlength="64"/></el-form-item>
          <el-form-item label="公司规模"><el-input v-model="positionForm.companySize" maxlength="32" placeholder="100-499 人"/></el-form-item>
          <el-form-item label="工作城市"><el-input v-model="positionForm.city" maxlength="32" placeholder="杭州"/></el-form-item>
        </div>
        <el-form-item label="办公方式">
          <el-select v-model="positionForm.workMode" class="full-width" placeholder="未填写">
            <el-option label="未填写" value=""/>
            <el-option v-for="(label, value) in WORK_MODE_TEXT" :key="value" :label="label" :value="value"/>
          </el-select>
        </el-form-item>
        <el-form-item label="岗位要求（JD）"><el-input v-model="positionForm.requirements" type="textarea" :rows="3"/></el-form-item>
      </el-form>
      <template #footer>
        <button class="add-btn" @click="savePosition">保存</button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ResumePositions">
import feedback from '@/utils/feedback'
import { ElMessageBox } from 'element-plus'
import { listAllPositions, addPosition, updatePosition, delPosition } from '@/api/resume'
import { WORK_MODE_TEXT } from '@/screen/entities/position/workMode'
import auth from '@/plugins/auth'

const canManagePositions = computed(() => auth.hasRoleOr(['hr', 'admin']))
const positions = ref([])
const positionDialog = ref(false)
const positionForm = ref({})

async function loadPositions() {
  try { positions.value = await listAllPositions() } catch (e) { /* 拦截器已提示 */ }
}

function openPositionDialog(p) {
  positionForm.value = p ? { ...p } : { name: '', category: 'IT', requiredSkills: '', minWorkYears: 1, salaryRange: '', headcount: 1, requirements: '', enabled: true }
  positionDialog.value = true
}

async function savePosition() {
  const f = positionForm.value
  if (!f.name || !f.name.trim()) { feedback.warning('岗位名称必填'); return }
  try {
    if (f.id) await updatePosition(f.id, f)
    else await addPosition(f)
    feedback.success('已保存')
    positionDialog.value = false
    await loadPositions()
  } catch (e) { /* 拦截器已提示 */ }
}

async function togglePosition(p) {
  try {
    await updatePosition(p.id, { enabled: !p.enabled })
    feedback.success(p.enabled ? '已停用' : '已启用')
    await loadPositions()
  } catch (e) { /* 拦截器已提示 */ }
}

async function deletePosition(p) {
  try {
    await ElMessageBox.confirm('删除岗位「' + p.name + '」？', '提示', { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' })
  } catch (e) { return }
  try {
    await delPosition(p.id)
    feedback.success('已删除')
    await loadPositions()
  } catch (e) { /* 拦截器已提示 */ }
}

onMounted(loadPositions)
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
  --row-line: var(--admin-divider);
}


.panel { background: var(--surface); border: 1px solid var(--line); border-radius: 16px; padding: 20px 22px;
}

.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; flex-wrap: wrap; gap: 8px; }
.count { font-size: 12.5px; color: var(--muted); }
.add-btn { border: none; cursor: pointer; border-radius: 9px; padding: 9px 18px; font-size: 13px; font-weight: 700;
           color: var(--portal-on-primary); background: var(--portal-primary);
           transition: transform .2s; }
.add-btn:hover { transform: translateY(-2px); }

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
.cell-nowrap { white-space: nowrap; }
.req-text { color: var(--muted); font-size: 12px; max-width: 260px; display: inline-block; }

.op-btn { border: none; background: none; cursor: pointer; font-size: 12.5px; padding: 2px 6px; color: var(--accent); }
.op-btn.danger { color: var(--danger); }
.op-btn.success { color: var(--success); }

.full-width { width: 100%; }
.form-row3 { display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 12px; }

/* ===== 移动端适配 ===== */
@media (max-width: 640px) {
  .panel { padding: 14px 12px; }
  .resume-admin :deep(.el-dialog) { width: 94% !important; }
  .form-row3 { grid-template-columns: 1fr; }
}
</style>
