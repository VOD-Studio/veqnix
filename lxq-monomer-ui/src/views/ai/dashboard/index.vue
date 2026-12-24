<template>
  <div class="app-container">
    <el-row :gutter="16" class="admin-panel-row">
      <el-col :xs="24" :md="12">
        <el-card shadow="never" header="各用户 词元消耗总量前十名">
          <div ref="tokenChartRef" class="chart" />
        </el-card>
      </el-col>
      <el-col :xs="24" :md="12">
        <el-card shadow="never" header="各用户调用次数前十名">
          <div ref="callsChartRef" class="chart" />
        </el-card>
      </el-col>
    </el-row>
    <el-row :gutter="16" class="admin-panel-row" style="margin-top: 16px">
      <el-col :xs="24" :md="12">
        <el-card shadow="never">
          <template #header>
            <span>系统调用趋势</span>
            <el-radio-group v-model="trendDays" v-admin-radio-highlight size="small" style="float: right" @change="loadTrends">
              <el-radio-button :value="7">近7天</el-radio-button>
              <el-radio-button :value="30">近30天</el-radio-button>
            </el-radio-group>
          </template>
          <div ref="callTrendRef" class="chart" />
        </el-card>
      </el-col>
      <el-col :xs="24" :md="12">
        <el-card shadow="never" header="词元消耗趋势">
          <div ref="tokenTrendRef" class="chart" />
        </el-card>
      </el-col>
    </el-row>
    <el-card shadow="never" header="热门问题词云" style="margin-top: 16px">
      <div class="word-cloud">
        <span v-for="w in words" :key="w.word" class="word"
              :style="{ fontSize: wordSize(w.weight) + 'px', color: wordColor(w.weight) }">
          {{ w.word }}
        </span>
        <el-empty v-if="!words.length" description="暂无数据（技能命中后生成）" :image-size="60" />
      </div>
    </el-card>
  </div>
</template>

<script setup name="AiDashboard">
import * as echarts from 'echarts'
import { vAdminRadioHighlight } from '@/layout/components/adminRadioHighlight'
import { tokenByUser, callsByUser, callTrend, tokenTrend, hotWords } from '@/api/ai/dashboard'
import { useThemeStore } from '@/screen/app/store/theme'
import { observeChartSizes, readAdminChartPalette, themeAdminChart } from '@/utils/adminChartTheme'

const theme = useThemeStore()
const tokenChartRef = ref(null)
const callsChartRef = ref(null)
const callTrendRef = ref(null)
const tokenTrendRef = ref(null)
const trendDays = ref(30)
const words = ref([])
const charts = new Map()
let chartSizes

onMounted(async () => {
  await nextTick()
  chartSizes = observeChartSizes(echarts.getInstanceByDom)
  loadUserCharts()
  loadTrends()
  loadWords()
  window.addEventListener('resize', resizeAll)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resizeAll)
  chartSizes?.disconnect()
  charts.forEach(({ chart }) => chart.dispose())
  charts.clear()
})

watch([() => theme.theme, () => theme.theme === 'porcelain' && theme.resolvedAppearance], () => {
  charts.forEach(({ chart, option }, element) => {
    chart.setOption(themeAdminChart(option, readAdminChartPalette(element)))
  })
}, { flush: 'post' })

function renderChart(el, option) {
  if (!el?.isConnected) return
  const chart = echarts.getInstanceByDom(el) || echarts.init(el)
  chart.setOption(themeAdminChart(option, readAdminChartPalette(el)), { notMerge: true })
  if (!charts.has(el)) chartSizes?.observe(el)
  charts.set(el, { chart, option })
  // 首屏渲染时容器可能尚未完成布局（宽度为 0），延迟补一次 resize
  nextTick(() => { if (!chart.isDisposed()) chart.resize() })
  setTimeout(() => { if (!chart.isDisposed()) chart.resize() }, 120)
}

async function loadUserCharts() {
  const [tokens, calls] = await Promise.all([tokenByUser(10), callsByUser(10)])
  renderChart(tokenChartRef.value, barOption(tokens.data, 'totalTokens', '词元'))
  renderChart(callsChartRef.value, barOption(calls.data, 'callCount', '调用次数'))
}

async function loadTrends() {
  const [calls, tokens] = await Promise.all([callTrend(trendDays.value), tokenTrend(trendDays.value)])
  renderTrend(callTrendRef.value, fillTrendDays(calls.data, trendDays.value), '调用次数')
  renderTrend(tokenTrendRef.value, fillTrendDays(tokens.data, trendDays.value), '词元')
}

/** 后端只返回有数据的日期，前端补齐完整日期范围（缺失补 0），保证单日数据也能正常渲染 */
function fillTrendDays(list, days) {
  const map = {}
  ;(list || []).forEach(i => { map[i.day] = Number(i.count || 0) })
  const result = []
  for (let i = days - 1; i >= 0; i--) {
    const d = new Date(Date.now() - i * 86400000)
    const key = d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0')
    result.push({ day: key, count: map[key] || 0 })
  }
  return result
}

async function loadWords() {
  const res = await hotWords(50)
  words.value = res.data || []
}

function barOption(list, field, name) {
  return {
    tooltip: {},
    grid: { left: 60, right: 20, top: 30, bottom: 30 },
    xAxis: { type: 'category', data: list.map(i => i.userName), axisLabel: { rotate: 30 } },
    yAxis: { type: 'value' },
    series: [{ name, type: 'bar', data: list.map(i => i[field]) }]
  }
}

function renderTrend(el, list, name) {
  renderChart(el, {
    tooltip: { trigger: 'axis' },
    grid: { left: 60, right: 20, top: 30, bottom: 30 },
    xAxis: { type: 'category', boundaryGap: false, data: list.map(i => i.day) },
    yAxis: { type: 'value', minInterval: 1 },
    series: [{
      name, type: 'line', smooth: true, areaStyle: {},
      showSymbol: true, symbolSize: 6,
      data: list.map(i => i.count)
    }]
  })
}

const maxWeight = computed(() => Math.max(1, ...words.value.map(w => w.weight)))
function wordSize(weight) { return 14 + Math.round((weight / maxWeight.value) * 22) }
function wordColor(weight) {
  const ratio = weight / maxWeight.value
  return ratio > 0.66 ? 'var(--el-color-danger)' : ratio > 0.33 ? 'var(--el-color-warning)' : 'var(--admin-accent)'
}
function resizeAll() { charts.forEach(({ chart }) => chart.resize()) }
</script>

<style scoped>
.chart { width: 100%; height: 320px; }
.word-cloud { padding: 16px; line-height: 2.4; text-align: center; }
.word { margin: 0 12px; cursor: default; font-weight: 600; }
</style>
