<template>
  <div class="app-container resume-admin">
    <div class="panel">
      <div class="toolbar"><span class="count">初筛阈值 / 评分权重 / 等级映射<span v-if="canManageRules">，修改后即时生效</span></span></div>
      <div class="table-wrap">
        <table>
          <thead><tr><th>规则键</th><th>规则值</th><th>说明</th><th>启用</th><th v-if="canManageRules">操作</th></tr></thead>
          <tbody>
            <tr v-for="r in rules" :key="r.id">
              <td class="cell-mono">{{ r.ruleKey }}</td>
              <td><el-input v-if="canManageRules" v-model="r.ruleValue" size="small" class="rule-input"/><span v-else>{{ r.ruleValue }}</span></td>
              <td class="cell-desc">{{ r.description }}</td>
              <td><el-switch :model-value="!!r.enabled" :disabled="!canManageRules" @change="v => { r.enabled = v; saveRule(r); }"/></td>
              <td v-if="canManageRules"><button class="op-btn" @click="saveRule(r)">保存</button></td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </div>
</template>

<script setup name="ResumeRules">
import feedback from '@/utils/feedback'
import { listRules, updateRule } from '@/api/resume'
import auth from '@/plugins/auth'

const canManageRules = computed(() => auth.hasRoleOr(['hr', 'admin']))
const rules = ref([])

async function loadRules() {
  try { rules.value = await listRules() } catch (e) { /* 拦截器已提示 */ }
}

async function saveRule(r) {
  try {
    await updateRule(r.ruleKey, r)
    feedback.success('规则已保存')
  } catch (e) { /* 拦截器已提示 */ }
}

onMounted(loadRules)
</script>

<style scoped>
.resume-admin {
  --ink: var(--admin-text);
  --muted: var(--admin-muted);
  --line: var(--admin-divider);
  --accent: var(--admin-accent);
  --surface: var(--admin-surface);
  --row-line: var(--admin-divider);
}


.panel { background: var(--surface); border: 1px solid var(--line); border-radius: 16px; padding: 20px 22px;
}

.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; flex-wrap: wrap; gap: 8px; }
.count { font-size: 12.5px; color: var(--muted); }

.table-wrap { overflow-x: auto; }
table { width: 100%; border-collapse: collapse; font-size: 13px; min-width: 640px; color: var(--ink); }
th { text-align: left; font-size: 11px; letter-spacing: 1px; color: var(--muted); font-weight: 600;
     padding: 8px 10px; border-bottom: 1px solid var(--line); background: var(--admin-header); white-space: nowrap; }
td { padding: 11px 10px; border-bottom: 1px solid var(--row-line); vertical-align: top; word-break: break-all; }
tbody tr:nth-child(even):not(.banned-row) { background: var(--el-fill-color-lighter); }
tbody tr:hover:not(.banned-row) { background: var(--admin-hover); }
tr:last-child td { border-bottom: none; }
.cell-desc { font-size: 12px; color: var(--muted); }
.cell-mono { font-family: var(--admin-mono); font-size: 12px; }
.rule-input { max-width: 220px; }

.op-btn { border: none; background: none; cursor: pointer; font-size: 12.5px; padding: 2px 6px; color: var(--accent); }

/* ===== 移动端适配 ===== */
@media (max-width: 640px) {
  .panel { padding: 14px 12px; }
  .rule-input { max-width: 100%; }
}
</style>
