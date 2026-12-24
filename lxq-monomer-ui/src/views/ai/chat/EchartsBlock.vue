<template>
  <div ref="chartRef" class="echarts-block"></div>
</template>

<script setup name="EchartsBlock">
import * as echarts from 'echarts'
import { useThemeStore } from '@/screen/app/store/theme'
import { readAdminChartPalette, themeAdminChart } from '@/utils/adminChartTheme'

const props = defineProps({
  // ECharts option 对象
  option: { type: Object, required: true }
})

const theme = useThemeStore()
const chartRef = ref(null)
let chart = null
let observer = null

function mountChart() {
  chart = echarts.init(chartRef.value)
  syncChart()
  // 容器尺寸变化（弹窗打开动画、抽屉开合、窗口缩放）时自动重绘，
  // 解决在 el-dialog/el-drawer 中初始化时宽度未就绪导致图表压缩的问题
  if (window.ResizeObserver) {
    observer = new ResizeObserver(() => chart && chart.resize())
    observer.observe(chartRef.value)
  }
  window.addEventListener('resize', resize)
  nextTick(() => chart && chart.resize())
  setTimeout(() => chart && chart.resize(), 250)
}

onMounted(mountChart)

watch([() => theme.theme, () => theme.theme === 'porcelain' && theme.resolvedAppearance], () => syncChart(), { flush: 'post' })
watch(() => props.option, () => syncChart(true), { flush: 'post' })

function syncChart(replace = false) {
  if (!chart) return
  const colors = readAdminChartPalette(chartRef.value)
  chart.setOption(themeAdminChart(props.option, colors), { notMerge: replace })
}

onBeforeUnmount(() => {
  observer && observer.disconnect()
  window.removeEventListener('resize', resize)
  chart && chart.dispose()
})

function resize() {
  chart && chart.resize()
}
</script>

<style scoped>
.echarts-block {
  width: 100%;
  height: 320px;
  margin: 8px 0;
}
</style>
