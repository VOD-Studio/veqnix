<template>
  <section class="chart-card" aria-label="AI 数据图表">
    <header class="chart-card__header">
      <AppIcon v-if="appPhone" name="chart" /><i v-else class="fa-solid fa-chart-column" aria-hidden="true"></i> 数据图表
    </header>
    <div ref="host" class="chart-card__canvas" role="img" :aria-label="chartLabel"></div>
  </section>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import * as echarts from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import {
  GridComponent, LegendComponent, TitleComponent, TooltipComponent
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { usePreferredReducedMotion, useResizeObserver } from '@vueuse/core'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useThemeStore } from '@/screen/app/store/theme'

echarts.use([
  BarChart, LineChart, PieChart,
  GridComponent, LegendComponent, TitleComponent, TooltipComponent, CanvasRenderer
])

const appPhone = useAppPhone()
const props = defineProps({
  option: { type: Object, required: true }
})

const theme = useThemeStore()
const motion = usePreferredReducedMotion()
const host = ref(null)
let chart
let compact

function mapOption(option, transform) {
  if (Array.isArray(option)) return option.map((item) => mapOption(item, transform))
  return option && typeof option === 'object' ? transform(option) : option
}

const chartLabel = computed(() => {
  const list = Array.isArray(props.option.title) ? props.option.title : [props.option.title]
  const title = list.map((entry) => entry?.text).filter(Boolean).join('、')
  return title ? `图表：${title}` : 'AI 根据统计数据生成的图表'
})

function draw() {
  if (!host.value?.clientWidth) return
  chart ||= echarts.init(host.value, null, { renderer: 'canvas' })
  compact = host.value.clientWidth < 480
  const option = props.option
  const styles = getComputedStyle(host.value)
  const token = (name) => styles.getPropertyValue(`--portal-${name}`).trim()
  const primary = token('text')
  const secondary = token('muted')
  const border = token('border')
  const divider = token('hairline')
  const surface = token('surface')
  const font = token('sans')
  const titleWidth = compact ? 234 : undefined
  const series = Array.isArray(option.series) ? option.series : [option.series]
  const cartesian = series.some((item) => item?.type !== 'pie')
  const themed = {
    ...option,
    backgroundColor: 'transparent',
    color: ['accent', 'info', 'success', 'warning', 'danger'].map(token),
    animation: motion.value !== 'reduce' && option.animation !== false,
    textStyle: { ...option.textStyle, color: primary, fontFamily: font },
    title: mapOption(option.title, (item) => ({
      ...item,
      left: item.left ?? 8,
      textStyle: {
        ...item.textStyle,
        color: primary,
        fontSize: compact ? 14 : 16,
        overflow: 'truncate',
        width: titleWidth ?? item.textStyle?.width
      },
      subtextStyle: { ...item.subtextStyle, color: secondary, overflow: 'truncate', width: titleWidth ?? item.subtextStyle?.width }
    })),
    legend: mapOption(option.legend, (item) => ({
      ...item,
      type: compact ? 'scroll' : item.type,
      ...(compact && option.title && item.top == null && item.bottom == null ? { top: 28, left: item.left ?? 8 } : {}),
      pageIconColor: secondary,
      pageIconInactiveColor: border,
      pageTextStyle: { ...item.pageTextStyle, color: secondary },
      textStyle: { ...item.textStyle, color: secondary }
    })),
    tooltip: {
      ...option.tooltip,
      trigger: option.tooltip?.trigger || (cartesian ? 'axis' : 'item'),
      renderMode: 'richText',
      confine: true,
      backgroundColor: surface,
      borderColor: border,
      textStyle: { ...option.tooltip?.textStyle, color: primary }
    },
    series: mapOption(option.series, (item) => ({
      ...item,
      label: { ...item.label, color: primary },
      ...(item.type === 'pie' && {
        labelLine: { ...item.labelLine, lineStyle: { ...item.labelLine?.lineStyle, color: border } }
      })
    }))
  }

  if (cartesian) {
    themed.grid = mapOption(option.grid ?? {}, (grid) => ({
      ...grid,
      containLabel: grid.containLabel ?? true,
      ...(compact && option.title && grid.top == null ? { top: option.legend ? 62 : 42 } : {})
    }))
  }

  for (const name of ['xAxis', 'yAxis']) {
    themed[name] = mapOption(option[name], (axis) => ({
      ...axis,
      nameTextStyle: { ...axis.nameTextStyle, color: secondary },
      axisLine: { ...axis.axisLine, lineStyle: { ...axis.axisLine?.lineStyle, color: border } },
      axisTick: { ...axis.axisTick, lineStyle: { ...axis.axisTick?.lineStyle, color: border } },
      axisLabel: {
        ...axis.axisLabel,
        color: secondary,
        hideOverlap: compact || axis.axisLabel?.hideOverlap,
        ...(compact && name === 'xAxis' && axis.type !== 'value' && {
          width: axis.axisLabel?.width ?? 86,
          overflow: axis.axisLabel?.overflow ?? 'truncate'
        })
      },
      splitLine: { ...axis.splitLine, lineStyle: { ...axis.splitLine?.lineStyle, color: divider } }
    }))
  }
  chart.setOption(themed, { notMerge: true })
}

onMounted(draw)
watch([() => props.option, () => theme.theme, motion], draw, { flush: 'post' })

useResizeObserver(host, ([entry]) => {
  if (!entry?.contentRect.width) return
  if (compact !== (entry.contentRect.width < 480)) draw()
  chart?.resize()
})

onBeforeUnmount(() => chart?.dispose())
</script>

<style scoped>
.chart-card {
  min-width: 0;
  margin-block: 20px;
  overflow: hidden;
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--portal-hairline, var(--screen-border-color-light));
  border-radius: 12px;
}

.chart-card__header {
  display: flex;
  min-height: 38px;
  align-items: center;
  gap: 7px;
  padding-inline: 13px;
  color: var(--screen-text-secondary);
  border-block-end: 1px solid var(--portal-hairline, var(--screen-border-color-light));
  font-size: 12px;
}

.chart-card__header i { color: var(--portal-accent, var(--screen-color-accent)); }

.chart-card__canvas {
  width: 100%;
  height: clamp(250px, 43vw, 360px);
  margin-block-start: 8px;
}
</style>
