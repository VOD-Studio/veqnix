<template>
  <div class="hr-page hr-page--article rule-manage">
    <header class="rule-manage__masthead">
      <YunduArt v-if="yundu" class="yd-page-art" scene="bamboo" />
      <h1>筛选规则</h1>
      <p class="rule-manage__lede">管理新发起的简历筛选流程所使用的规则</p>
    </header>

    <div v-if="loading" class="rule-manage__skeletons">
      <SkeletonBlock v-for="n in 3" :key="n" height="72px" />
    </div>

    <EmptyState v-else-if="loadError" title="筛选规则加载失败" description="请检查连接后重试。">
      <template #action><AppButton @click="load">重新加载</AppButton></template>
    </EmptyState>
    <EmptyState v-else-if="!rules.length" title="暂无筛选规则" description="配置后的规则会显示在这里。" />

    <!-- 定义式列表行 -->
    <div v-else class="rule-manage__list" v-sliding-highlight="{ items: '.rule-manage__row' }">
      <article v-for="rule in rules" :key="rule.ruleKey" class="rule-manage__row">
        <div class="rule-manage__row-main">
          <h3 class="rule-manage__row-key">{{ rule.ruleKey }}</h3>
          <p class="rule-manage__row-desc">{{ rule.description || '暂无说明' }}</p>
          <p class="rule-manage__row-value">当前值 <code>{{ rule.ruleValue }}</code></p>
        </div>
        <div class="rule-manage__row-side">
          <span class="hr-status" :class="rule.enabled ? 'is-passed' : ''">{{ rule.enabled ? '已启用' : '已停用' }}</span>
          <button
            v-if="auth.isHrOperable"
            type="button"
            class="rule-manage__switch"
            :class="{ 'is-on': rule.enabled }"
            role="switch"
            :aria-checked="Boolean(rule.enabled)"
            :aria-label="`启用规则 ${rule.ruleKey}`"
            :disabled="actionPending"
            @click="onToggle(rule)"
          >
            <span class="rule-manage__switch-dot"></span>
          </button>
          <button v-if="auth.isHrOperable" type="button" class="rule-manage__edit" :disabled="actionPending" @click="openEdit(rule)">编辑</button>
        </div>
      </article>
    </div>

    <AppModal placement="center" v-model="dialogVisible" title="编辑规则" width="480px" :dismissible="!saving">
      <form id="rule-management-form" class="hr-form" @submit.prevent="onSave">
        <div class="hr-form__field">
          <label class="hr-form__label" for="rm-key">规则键</label>
          <input id="rm-key" class="hr-form__input" :value="editing?.ruleKey" readonly />
        </div>
        <div class="hr-form__field">
          <label class="hr-form__label" for="rm-value">规则值 <i>*</i></label>
          <textarea id="rm-value" v-model.trim="form.ruleValue" class="hr-form__textarea" rows="3" required autofocus></textarea>
        </div>
        <p v-if="formError" class="hr-form__error" role="alert">{{ formError }}</p>
      </form>
      <template #footer>
        <AppButton plain :disabled="saving" @click="dialogVisible = false">取消</AppButton>
        <AppButton :loading="saving" native-type="submit" form="rule-management-form">保存</AppButton>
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
import { fetchRules, updateRule } from '@/screen/entities/rule/api'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import './hr-management.css'

const rules = ref([])
const loading = ref(true)
const loadError = ref(false)
const saving = ref(false)
const dialogVisible = ref(false)
const editing = ref(null)
const formError = ref('')
const actionPending = ref(false)
const form = reactive({ ruleValue: '' })

const auth = useAuthStore()
const { confirmState, confirm, settle } = useConfirm()

async function load() {
  loading.value = true
  loadError.value = false
  try {
    rules.value = (await fetchRules()) || []
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

function openEdit(row) {
  formError.value = ''
  editing.value = row
  form.ruleValue = row.ruleValue
  dialogVisible.value = true
}

async function onToggle(rule) {
  if (!auth.isHrOperable || actionPending.value) return
  const next = !rule.enabled
  if (!(await confirm({
    title: next ? '启用规则' : '停用规则',
    message: `确定${next ? '启用' : '停用'}规则「${rule.ruleKey}」吗？将影响新发起的简历筛选流程。`,
    confirmText: next ? '启用' : '停用'
  }))) return
  actionPending.value = true
  try {
    await updateRule(rule.ruleKey, { ruleValue: rule.ruleValue, enabled: next })
    rule.enabled = next
    feedback.success(next ? '筛选规则已启用' : '筛选规则已停用')
  } catch {
    feedback.error('规则状态更新失败，请重试。')
  } finally {
    actionPending.value = false
  }
}

async function onSave() {
  if (!auth.isHrOperable || saving.value || !editing.value) return
  formError.value = ''
  if (!form.ruleValue) {
    formError.value = '请输入规则值。'
    return
  }
  saving.value = true
  try {
    await updateRule(editing.value.ruleKey, { ruleValue: form.ruleValue, enabled: editing.value.enabled })
    feedback.success('筛选规则已保存')
    dialogVisible.value = false
    await load()
  } catch {
    feedback.error('规则保存失败，请重试。')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.rule-manage__masthead {
  padding-bottom: 24px;
  border-bottom: 1px solid var(--hr-line-strong);
}

.rule-manage { max-width: 960px; font-family: var(--hr-font-sans); }
.rule-manage__masthead h1 { font-family: var(--hr-font-serif); font-size: clamp(29px, 4.1vw, 44px); line-height: 1.2; letter-spacing: -.035em; }

.rule-manage__lede {
  margin-top: 12px;
  color: var(--hr-ink-soft);
  font-size: 14px;
}

.rule-manage__skeletons {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 24px;
}

.rule-manage__list {
  --sliding-highlight-background: var(--screen-bg-hover);
  margin-top: 8px;
}

.rule-manage__row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 20px 8px;
  border-bottom: 1px solid var(--hr-line);
}

.rule-manage__row-main {
  min-width: 0;
}

.rule-manage__row-key {
  overflow-wrap: anywhere;
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 14px;
  font-weight: 600;
  color: var(--hr-ink);
}

.rule-manage__row-desc {
  margin-top: 3px;
  color: var(--hr-muted);
  font-size: 13px;
}

.rule-manage__row-value {
  margin-top: 6px;
  font-size: 12px;
  color: var(--hr-muted);
}

.rule-manage__row-value code {
  padding: 2px 8px;
  background: var(--hr-card);
  border: 1px solid var(--hr-line);
  border-radius: 3px;
  font-family: 'JetBrains Mono', Consolas, monospace;
  color: var(--hr-ink-soft);
  overflow-wrap: anywhere;
}

.rule-manage__row-side {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-shrink: 0;
}

/* 平滑滑动开关 */
.rule-manage__switch {
  position: relative;
  width: 44px;
  height: 44px;
  background: transparent;
}

.rule-manage__switch::before {
  content: '';
  position: absolute;
  inset: 10px 0;
  border-radius: 999px;
  background: var(--hr-line-strong);
  transition: background 250ms ease;
}

.rule-manage__switch.is-on::before {
  background: var(--hr-sage);
}

.rule-manage__switch-dot {
  position: absolute;
  top: 13px;
  left: 3px;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: var(--hr-card);
  box-shadow: var(--screen-shadow-subtle);
  transition: transform 250ms ease;
}

.rule-manage__switch.is-on .rule-manage__switch-dot {
  transform: translateX(20px);
}

.rule-manage__edit {
  min-height: 44px;
  padding: 0 10px;
  color: var(--hr-muted);
  font-size: 13px;
  border-radius: 4px;
}

.rule-manage__edit:hover {
  color: var(--hr-ink);
  background: var(--hr-bg);
}

@media (max-width: 540px) {
  .rule-manage__row { display: block; padding: 12px 0; }
  .rule-manage__row-side { margin-top: 4px; }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.rule-manage__list) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}
@media(min-width: 780px) {
  html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.rule-manage__list) { padding: 22px 26px; }
}
</style>
