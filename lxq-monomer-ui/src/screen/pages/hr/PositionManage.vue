<template>
  <div class="hr-page hr-page--article position-manage">
    <header class="position-manage__masthead">
      <YunduArt v-if="yundu" class="yd-page-art" scene="bridge" />
      <div class="position-manage__masthead-row">
        <h1>职位管理</h1>
        <AppButton v-if="auth.isHrOperable" @click="openCreate">
          <AppIcon name="plus" :size="15" /> 发布职位
        </AppButton>
      </div>
      <p class="position-manage__lede">管理候选人门户中的职位信息和投递状态</p>
    </header>

    <div v-if="loading" class="position-manage__skeletons">
      <SkeletonBlock v-for="n in 4" :key="n" height="76px" />
    </div>

    <EmptyState v-else-if="loadError" title="职位列表加载失败" description="请检查连接后重试。">
      <template #action><AppButton @click="load">重新加载</AppButton></template>
    </EmptyState>
    <EmptyState
      v-else-if="!positions.length"
      title="暂无职位"
      :description="auth.isHrOperable ? '发布职位后，候选人可以在门户中浏览并投递。' : '发布后的职位会显示在这里。'"
    />

    <!-- 编辑式列表行 -->
    <div v-else class="position-manage__list" v-sliding-highlight="{ items: '.position-manage__row' }">
      <article v-for="p in positions" :key="p.id" class="position-manage__row">
        <div class="position-manage__row-main">
          <h3 class="position-manage__row-name">
            {{ p.name }}
            <span class="hr-status" :class="p.enabled ? 'is-passed' : ''">{{ p.enabled ? '招聘中' : '已下线' }}</span>
          </h3>
          <p class="position-manage__row-meta">
            {{ [p.company, p.city, p.category, p.minWorkYears != null ? p.minWorkYears + ' 年以上' : '', p.salaryRange, p.headcount ? '招 ' + p.headcount + ' 人' : ''].filter(Boolean).join(' · ') }}
          </p>
          <p v-if="p.requiredSkills" class="position-manage__row-skills">{{ p.requiredSkills }}</p>
        </div>
        <div v-if="auth.isHrOperable" class="position-manage__row-actions">
          <button type="button" class="position-manage__action" :disabled="actionPending" @click="toggleEnabled(p)">{{ p.enabled ? '下线' : '上线' }}</button>
          <button type="button" class="position-manage__action" :disabled="actionPending" @click="openEdit(p)">编辑</button>
          <button type="button" class="position-manage__action is-danger" :disabled="actionPending" @click="onRemove(p)">删除</button>
        </div>
      </article>
    </div>

    <!-- 编辑/新建弹窗 -->
    <AppModal placement="center" v-model="dialogVisible" :title="editing ? '编辑职位' : '发布职位'" :dismissible="!saving">
      <form id="position-management-form" class="hr-form" @submit.prevent="onSave">
        <div class="hr-form__field">
          <label class="hr-form__label" for="pm-name">职位名称 <i>*</i></label>
          <input id="pm-name" v-model.trim="form.name" class="hr-form__input" placeholder="如 Java 高级开发" required autofocus />
        </div>
        <div class="hr-form__row">
          <div class="hr-form__field">
            <label class="hr-form__label" for="pm-category">类别</label>
            <input id="pm-category" v-model.trim="form.category" class="hr-form__input" placeholder="如：IT" />
          </div>
          <div class="hr-form__field">
            <label class="hr-form__label" for="pm-salary">薪资范围</label>
            <input id="pm-salary" v-model.trim="form.salaryRange" class="hr-form__input" placeholder="如：20K-35K·13薪" />
          </div>
        </div>
        <div class="hr-form__row">
          <div class="hr-form__field">
            <label class="hr-form__label" for="pm-years">经验要求（年）</label>
            <input id="pm-years" v-model.number="form.minWorkYears" class="hr-form__input" type="number" min="0" max="30" />
          </div>
          <div class="hr-form__field">
            <label class="hr-form__label" for="pm-headcount">招聘人数</label>
            <input id="pm-headcount" v-model.number="form.headcount" class="hr-form__input" type="number" min="1" max="99" />
          </div>
        </div>
        <div class="hr-form__row">
          <div class="hr-form__field">
            <label class="hr-form__label" for="pm-company">公司名称</label>
            <input id="pm-company" v-model.trim="form.company" class="hr-form__input" maxlength="64" />
          </div>
          <div class="hr-form__field">
            <label class="hr-form__label" for="pm-company-size">公司规模</label>
            <input id="pm-company-size" v-model.trim="form.companySize" class="hr-form__input" maxlength="32" placeholder="如：100-499 人" />
          </div>
        </div>
        <div class="hr-form__row">
          <div class="hr-form__field">
            <label class="hr-form__label" for="pm-city">工作城市</label>
            <input id="pm-city" v-model.trim="form.city" class="hr-form__input" maxlength="32" placeholder="如：杭州" />
          </div>
          <div class="hr-form__field">
            <label class="hr-form__label" for="pm-work-mode">办公方式</label>
            <select id="pm-work-mode" v-model="form.workMode" class="hr-form__input">
              <option value="">未填写</option>
              <option v-for="(label, value) in WORK_MODE_TEXT" :key="value" :value="value">{{ label }}</option>
            </select>
          </div>
        </div>
        <div class="hr-form__field">
          <label class="hr-form__label" for="pm-skills">技能要求</label>
          <input id="pm-skills" v-model.trim="form.requiredSkills" class="hr-form__input" placeholder="逗号分隔，如：Java, Spring, MySQL" />
        </div>
        <div class="hr-form__field">
          <label class="hr-form__label" for="pm-req">职位描述</label>
          <textarea id="pm-req" v-model="form.requirements" class="hr-form__textarea" rows="4" placeholder="岗位职责与任职要求"></textarea>
        </div>
        <p v-if="formError" class="hr-form__error" role="alert">{{ formError }}</p>
      </form>
      <template #footer>
        <AppButton plain :disabled="saving" @click="dialogVisible = false">取消</AppButton>
        <AppButton :loading="saving" native-type="submit" form="position-management-form">{{ editing ? '保存修改' : '发布' }}</AppButton>
      </template>
    </AppModal>

    <AppConfirm :state="confirmState" @settle="settle" />
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const yundu = useYundu()

import feedback from '@/utils/feedback'
import { onMounted, reactive, ref } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import {
  createPosition, fetchAllPositions, removePosition, updatePosition
} from '@/screen/entities/position/api'
import { WORK_MODE_TEXT } from '@/screen/entities/position/workMode'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import './hr-management.css'

const positions = ref([])
const loading = ref(true)
const loadError = ref(false)
const saving = ref(false)
const dialogVisible = ref(false)
const editing = ref(null)
const formError = ref('')
const actionPending = ref(false)

const emptyForm = { name: '', category: '', requiredSkills: '', minWorkYears: 3, salaryRange: '', headcount: 1, requirements: '', company: '', companySize: '', city: '', workMode: '' }
const form = reactive({ ...emptyForm })

const auth = useAuthStore()
const { confirmState, confirm, settle } = useConfirm()

async function load() {
  loading.value = true
  loadError.value = false
  try {
    positions.value = (await fetchAllPositions()) || []
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

function openCreate() {
  formError.value = ''
  editing.value = null
  Object.assign(form, emptyForm)
  dialogVisible.value = true
}

function openEdit(row) {
  formError.value = ''
  editing.value = row
  Object.assign(form, {
    name: row.name, category: row.category, requiredSkills: row.requiredSkills,
    minWorkYears: row.minWorkYears, salaryRange: row.salaryRange,
    headcount: row.headcount, requirements: row.requirements, company: row.company || '',
    companySize: row.companySize || '', city: row.city || '', workMode: row.workMode || ''
  })
  dialogVisible.value = true
}

async function onSave() {
  if (!auth.isHrOperable || saving.value) return
  formError.value = ''
  if (!form.name) {
    formError.value = '请输入职位名称。'
    return
  }
  saving.value = true
  try {
    if (editing.value) {
      await updatePosition(editing.value.id, { ...form, enabled: editing.value.enabled })
    } else {
      await createPosition({ ...form, enabled: true })
    }
    feedback.success(editing.value ? '职位已更新' : '职位已发布')
    dialogVisible.value = false
    await load()
  } catch {
    feedback.error('职位保存失败，请重试。')
  } finally {
    saving.value = false
  }
}

async function toggleEnabled(row) {
  if (!auth.isHrOperable || actionPending.value) return
  const action = row.enabled ? '下线' : '上线'
  if (!(await confirm({
    title: `${action}职位`,
    message: `确定${action}职位「${row.name}」吗？${row.enabled ? '下线后候选人将无法投递该职位。' : '上线后候选人即可看到并投递。'}`,
    confirmText: action
  }))) return
  actionPending.value = true
  try {
    await updatePosition(row.id, { ...row, enabled: !row.enabled })
    row.enabled = !row.enabled
    feedback.success('职位已' + action)
  } catch {
    feedback.error(`未能${action}该职位，请重试。`)
  } finally {
    actionPending.value = false
  }
}

async function onRemove(row) {
  if (!auth.isHrOperable || actionPending.value) return
  if (!(await confirm({
    title: '删除职位',
    message: `确定删除职位「${row.name}」吗？该操作不可恢复。`,
    danger: true,
    confirmText: '删除'
  }))) return
  actionPending.value = true
  try {
    await removePosition(row.id)
    feedback.success('职位已删除')
    await load()
  } catch {
    feedback.error('职位删除失败，请重试。')
  } finally {
    actionPending.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.position-manage__masthead {
  padding-bottom: 24px;
  border-bottom: 1px solid var(--hr-line-strong);
}

.position-manage__masthead-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;

}

.position-manage__lede {
  margin-top: 12px;
  color: var(--hr-ink-soft);
  font-size: 14px;
}

.position-manage__skeletons {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 24px;
}

/* 编辑式列表行：发丝线分隔，悬停浮现操作 */
.position-manage__list {
  --sliding-highlight-background: var(--screen-bg-hover);
  margin-top: 8px;
}

.position-manage__row {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 20px 8px;
  border-bottom: 1px solid var(--hr-line);
}

.position-manage__row-main {
  flex: 1;
  min-width: 0;
}

.position-manage__row-name {
  flex-wrap: wrap;
  overflow-wrap: anywhere;
  font-family: inherit;
  font-size: 17px;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 10px;
}

.position-manage__row-meta {
  margin-top: 4px;
  color: var(--hr-ink-soft);
  font-size: 13px;
}

.position-manage__row-skills {
  margin-top: 4px;
  color: var(--hr-muted);
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.position-manage__row-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.position-manage__action {
  min-height: 44px;
  padding: 0 10px;
  color: var(--hr-muted);
  font-size: 13px;
  border-radius: 4px;
}

.position-manage__action:hover {
  color: var(--hr-ink);
  background: var(--hr-bg);
}

.position-manage__action.is-danger:hover {
  color: var(--hr-clay);
}

.position-manage { font-family: var(--hr-font-sans); max-width: 960px; }
.position-manage__masthead h1 { font-family: var(--hr-font-serif); font-size: clamp(29px, 4.1vw, 44px); line-height: 1.2; letter-spacing: -.035em; }
.position-manage__row { padding-block: 12px; }
.position-manage__row-actions .is-danger { color: var(--screen-color-danger); }
.position-manage__action:disabled { opacity: .5; }
@media (max-width: 540px) {
  .position-manage__row { display: block; padding-inline: 0; }
  .position-manage__row-actions { margin-top: 5px; }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.position-manage__list) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}
@media(min-width: 780px) {
  html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.position-manage__list) { padding: 22px 26px; }
}
</style>
