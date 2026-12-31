export function readAdminChartPalette(element) {
  const style = getComputedStyle(element)
  const token = (name) => style.getPropertyValue(`--portal-${name}`).trim()
  if (element.ownerDocument?.documentElement.hasAttribute('data-yundu')) {
    const ink = name => style.getPropertyValue('--yd-' + name).trim()
    return {
      text: ink('ink'), font: token('sans'), muted: ink('muted'), border: ink('line'), divider: ink('line'),
      surface: ink('sheet'), soft: ink('paper'), accent: ink('jade'),
      series: [ink('jade'), ink('red'), ink('muted'), token('warning'), ink('ink')],
    }
  }
  return {
    text: token('text'),
    font: token('sans'),
    muted: token('muted'),
    border: token('border'),
    divider: token('hairline'),
    surface: token('surface'),
    soft: token('soft'),
    accent: token('accent'),
    series: ['accent', 'info', 'success', 'warning', 'danger'].map(token)
  }
}

export function observeChartSizes(getChart) {
  if (typeof ResizeObserver === 'undefined') return null
  return new ResizeObserver((entries) => {
    for (const { target, contentRect } of entries) {
      if (contentRect.width && contentRect.height) getChart(target)?.resize()
    }
  })
}

export function themeAdminChart(option, palette) {
  const themed = { ...option,
    backgroundColor: 'transparent',
    color: palette.series,
    animation: option.animation !== false && !window.matchMedia('(prefers-reduced-motion: reduce)').matches,
    textStyle: { ...option.textStyle, color: palette.text, fontFamily: palette.font }
  }

  for (const name of ['xAxis', 'yAxis']) {
    if (!option[name]) continue
    themed[name] = styleComponents(option[name], (axis) => ({
      ...axis,
      axisLabel: { ...axis.axisLabel, color: palette.muted },
      nameTextStyle: { ...axis.nameTextStyle, color: palette.muted },
      axisLine: { ...axis.axisLine, lineStyle: { ...axis.axisLine?.lineStyle, color: palette.border } },
      axisTick: { ...axis.axisTick, lineStyle: { ...axis.axisTick?.lineStyle, color: palette.border } },
      splitLine: { ...axis.splitLine, lineStyle: { ...axis.splitLine?.lineStyle, color: palette.divider } }
    }))
  }

  if (option.legend) {
    themed.legend = styleComponents(option.legend, (legend) => ({
      ...legend,
      inactiveColor: palette.muted,
      borderColor: palette.border,
      textStyle: { ...legend.textStyle, color: palette.text }
    }))
  }

  if (option.title) {
    themed.title = styleComponents(option.title, (title) => ({
      ...title,
      textStyle: { ...title.textStyle, color: palette.text },
      subtextStyle: { ...title.subtextStyle, color: palette.muted }
    }))
  }

  if (option.tooltip) {
    themed.tooltip = {
      ...option.tooltip,
      backgroundColor: palette.soft,
      borderColor: palette.border,
      textStyle: { ...option.tooltip.textStyle, color: palette.text },
      axisPointer: {
        ...option.tooltip.axisPointer,
        lineStyle: { ...option.tooltip.axisPointer?.lineStyle, color: palette.border },
        label: { ...option.tooltip.axisPointer?.label, backgroundColor: palette.soft, color: palette.text }
      }
    }
  }
  return themed
}

function styleComponents(component, style) {
  if (Array.isArray(component)) return component.map((item) => styleComponents(item, style))
  return component && typeof component === 'object' ? style(component) : component
}
