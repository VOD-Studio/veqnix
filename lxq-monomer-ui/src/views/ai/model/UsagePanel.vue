<template>
  <section class="usage" aria-label="用量与余额">
    <header>
      <strong>用量与余额</strong>
      <small v-if="data">账户更新于 {{ checked }}</small>
      <el-button text :loading="loading" icon="Refresh" @click="load(true)">刷新</el-button>
      <el-button type="primary" plain :disabled="!data" @click="open">统计与预算</el-button>
    </header>
    <div v-if="failed" role="alert">刷新失败，{{ data ? '以下为上次数据' : '请稍后重试' }}</div>
    <template v-if="data">
      <div class="summary">
        <div v-for="(b, i) in data.billing.balances" :key="i">
          <small>{{ b.account }} · 可用余额</small>
          <b>{{ b.error || money(b.total, b.currency) }}</b>
          <small v-if="!b.error">充值 {{ money(b.toppedUp, b.currency) }} · 赠金 {{ money(b.granted, b.currency) }}</small>
        </div>
        <div v-if="!data.billing.balances.length"><small>DeepSeek 余额</small><b>未配置官方密钥</b></div>
        <div>
          <small>OpenAI · 组织本月费用（UTC）</small>
          <b>{{ org.error || money(org.usd, 'USD', true) }}</b>
          <small v-if="!org.error">对话 {{ number(org.tokens) }} Token · </small>
          <a href="https://platform.openai.com/settings/organization/billing/overview" target="_blank" rel="noopener noreferrer">前往官方账单查余额 ↗</a>
        </div>
        <div>
          <small>站内本月 Token</small><b>{{ number(month.tokens) }}</b>
          <small>今日 {{ number(today.tokens) }} · 含历史未归属</small>
        </div>
        <div>
          <small>站内本月预估费用</small><b>{{ costs(month.cost) }}</b>
          <small>今日 {{ costs(today.cost) }}</small>
        </div>
      </div>
      <div v-for="line in data.alerts" :key="line" class="notice">{{ line }}</div>
    </template>
    <el-dialog v-model="visible" title="模型用量与预算" width="min(950px, 96vw)" append-to-body>
      <div v-if="data" class="detail">
        <header>
          <strong>站内用量</strong>
          <el-radio-group v-model="period" size="small" aria-label="统计周期">
            <el-radio-button v-for="(label, key) in periods" :key="key" :value="key">{{ label }}</el-radio-button>
          </el-radio-group>
        </header>
        <p>{{ number(stats.tokens) }} Token · 预估 {{ costs(stats.cost) }}</p>
        <el-table :data="stats.rows" size="small" empty-text="该时段暂无用量记录">
          <el-table-column label="模型" min-width="155">
            <template #default="{ row }">{{ row.provider === 'legacy' ? '' : row.provider }} {{ row.model }}</template>
          </el-table-column>
          <el-table-column v-for="(label, key) in fields" :key="key" :label="label" align="right" min-width="90">
            <template #default="{ row }">{{ row.provider === 'legacy' && key !== 'tokens' ? '—' : number(row[key]) }}</template>
          </el-table-column>
          <el-table-column label="预估费用" align="right" min-width="106">
            <template #default="{ row }">{{ row.cost == null ? '—' : money(row.cost, row.provider === 'OpenAI' ? 'USD' : 'CNY', true) }}</template>
          </el-table-column>
        </el-table>
        <small>北京时间 {{ data.since }} 起按模型统计。此前仅有回复总量，列入历史未归属。仅计返回用量的调用，缓存命中属于输入的一部分。工具多轮可能合并计数。</small>
        <header>
          <strong>每日 Token 趋势</strong>
          <el-radio-group v-model="days" size="small" aria-label="趋势天数">
            <el-radio-button :value="7">近 7 天</el-radio-button>
            <el-radio-button :value="30">近 30 天</el-radio-button>
          </el-radio-group>
        </header>
        <div class="bars">
          <el-tooltip v-for="point in points" :key="point.day" :content="point.day + ' · ' + number(point.tokens) + ' Token'" placement="top">
            <div tabindex="0" :aria-label="point.day + ' ' + point.tokens + ' Token'">
              <span :style="{ height: point.tokens / peak * 100 + '%' }" />
            </div>
          </el-tooltip>
        </div>
        <div class="scale"><small>{{ points[0].day }}</small><small>峰值 {{ number(peakValue) }}</small><small>{{ data.today }}</small></div>
        <header><strong>预算提醒</strong><el-button type="primary" size="small" :loading="saving" @click="save">保存提醒</el-button></header>
        <div class="limits">
          <label v-for="(title, key) in limitNames" :key="key">{{ title }}
            <el-input-number v-model="limits[key]" :min="0" :max="9999999999" :precision="2" :aria-label="title" controls-position="right" />
          </label>
        </div>
        <small>设为 0 关闭对应提醒。达到预算时提示，不中断调用。邮件提醒需在服务端配置收件人。</small>
        <small>预估仅覆盖 deepseek-flash 和 gpt-6.2-sol，按标准价和已知缓存计算，未计节假日、特殊计费档及附加费用。实际支出以官方账单为准。</small>
        <small>可向 AI 助手提问“DeepSeek 余额还有多少？”或“本月 GPT 用量和费用是多少？”</small>
      </div>
    </el-dialog>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { modelUsage, saveUsageLimits } from '@/api/ai/model'
import feedback from '@/utils/feedback'
import { rangeStart, summarize, trend } from './usage.mjs'

const data = ref(null)
const loading = ref(false)
const failed = ref(false)
const visible = ref(false)
const saving = ref(false)
const limits = ref({})
const period = ref('month')
const days = ref(7)
const periods = { 1: '今日', 7: '近7天', 30: '近30天', month: '本月', all: '累计' }
const fields = { calls: '调用', input: '输入', cached: '缓存命中', output: '输出', tokens: '总 Token' }
const limitNames = { lowCny: 'DeepSeek 低余额（元）', budgetCny: 'DeepSeek 月预算（元）', budgetUsd: 'OpenAI 月预算（美元）' }
const org = computed(() => data.value.billing.openai)
const checked = computed(() => new Date(data.value.billing.checked).toLocaleString('zh-CN', { hour12: false }))
const summary = range => summarize(data.value.entries, rangeStart(data.value.today, range))
const month = computed(() => summary('month'))
const today = computed(() => summary(1))
const stats = computed(() => summary(period.value))
const points = computed(() => trend(data.value.entries, data.value.today, days.value))
const peakValue = computed(() => Math.max(...points.value.map(p => p.tokens)))
const peak = computed(() => Math.max(1, peakValue.value))
const number = value => Number(value).toLocaleString('zh-CN')
function money(amount, currency, detailed = false) {
  const sign = currency === 'USD' ? '$' : '¥'
  if (detailed && amount > 0 && amount < 0.000001) return '<' + sign + '0.000001'
  return sign + Number(amount).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: detailed ? 6 : 2 })
}
function costs(cost) {
  return Object.entries(cost).map(([name, value]) => money(value, name === 'OpenAI' ? 'USD' : 'CNY', true)).join(' / ') || '暂无计价记录'
}
function open() {
  limits.value = { ...data.value.limits }
  visible.value = true
}
async function load(refresh) {
  loading.value = true
  try {
    data.value = (await modelUsage(refresh)).data
    failed.value = false
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}
async function save() {
  saving.value = true
  try {
    await saveUsageLimits(limits.value)
    feedback.success('预算提醒已保存')
    await load(false)
  } finally {
    saving.value = false
  }
}
onMounted(() => load(false))
</script>

<style scoped>
.usage { border: 1px solid var(--el-border-color-light); border-radius: 10px; padding: 12px 16px; margin-bottom: 14px; background: var(--el-bg-color); }
header, .scale { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
header strong { margin-right: auto; color: var(--el-text-color-primary); }
header .el-button { margin-left: 0; }
.summary, .limits { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(205px, 100%), 1fr)); gap: 14px; margin: 12px 0; }
.summary b { display: block; font-size: 18px; line-height: 1.65; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
small { font-size: 12px; color: var(--el-text-color-secondary); line-height: 1.7; }
a { color: var(--el-color-primary); font-size: 12px; }
.notice, [role=alert] { color: var(--el-color-warning-dark-2); font-size: 13px; margin-top: 6px; }
.detail header { margin: 20px 0 10px; }
.detail header:first-child { margin-top: 0; }
.detail > small { display: block; margin-top: 8px; }
.limits label { display: grid; gap: 8px; }
.bars { display: flex; height: 100px; gap: 3px; border-bottom: 1px solid var(--el-border-color); }
.bars div { flex: 1; display: flex; justify-content: center; align-items: flex-end; }
.bars span { background: var(--el-color-primary); border-radius: 3px 3px 0 0; width: min(72%, 40px); }
.bars div:hover { background: var(--el-fill-color-light); }
.scale { justify-content: space-between; }
</style>
