<template>
  <aside v-if="wide && longArticle" class="article-rail" aria-label="文章阅读轨">
    <div class="article-rail__readout" aria-hidden="true">
      <span>阅读进度</span><strong>{{ percent }}%</strong>
    </div>
    <div class="article-rail__track" role="progressbar" aria-label="阅读进度" :aria-valuenow="percent">
      <span ref="progressBar"></span>
    </div>
    <nav v-if="items.length" class="article-rail__toc" aria-label="文章目录">
      <ol v-sliding-highlight="tocHighlight">
        <li v-for="item in items" :key="item.id" :class="{ 'article-rail__child': item.level === 'H3' }">
          <a :href="`#${item.id}`" :aria-current="activeId === item.id ? 'location' : undefined"
             @click="jumpToHeading($event, item.element)">{{ item.title }}</a>
        </li>
      </ol>
    </nav>
  </aside>
  <template v-if="showMobileToc">
    <button
      class="article-rail__toggle"
      type="button"
      aria-label="打开目录"
      aria-haspopup="dialog"
      :aria-expanded="tocOpen"
      :aria-controls="tocId"
      @click="openToc"
    >
      <AppIcon name="list-tree" :size="19" />
    </button>
    <AppModal v-model="tocOpen" :dialog-id="tocId" title="文章目录" placement="sheet" @closed="onTocClosed">
      <p class="article-rail__sheet-progress">阅读进度 <strong>{{ percent }}%</strong></p>
      <nav class="article-rail__toc article-rail__toc--sheet" aria-label="文章目录">
        <ol v-sliding-highlight="tocHighlight">
          <li v-for="item in items" :key="item.id" :class="{ 'article-rail__child': item.level === 'H3' }">
            <a :href="`#${item.id}`" :aria-current="activeId === item.id ? 'location' : undefined"
               @click="jumpToHeading($event, item.element)">{{ item.title }}</a>
          </li>
        </ol>
      </nav>
    </AppModal>
  </template>
</template>

<script setup>
import { computed, ref, shallowRef, useId, watch } from 'vue'
import { useMediaQuery, usePreferredReducedMotion } from '@vueuse/core'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'

const props = defineProps({ content: { type: Object, default: null } })

const MINIMUM_ARTICLE_PX = 400
const PROGRESS_RESPONSE_MS = 90
const SETTLE_DISTANCE = 0.12
const wide = useMediaQuery('(min-width: 1100px)')
const motion = usePreferredReducedMotion()
const progressBar = ref(null)
const headingPrefix = useId()
const tocId = useId()
const tocOpen = ref(false)
const longArticle = ref(false)
const items = shallowRef([])
const activeId = ref('')
const percent = ref(0)
const showMobileToc = computed(() => !wide.value && longArticle.value && items.value.length > 0)
const tocHighlight = { items: 'a', selected: 'a[aria-current="location"]' }

let refreshMotion
let progress = 0
let pendingHeading = null
watch(motion, () => refreshMotion?.())
watch(progressBar, paintProgress)
watch(showMobileToc, (visible) => {
  if (visible) return
  tocOpen.value = false
  pendingHeading = null
})

function paintProgress(node) {
  // 只更新进度条，避免每帧将自定义属性传给整棵目录。
  if (node) node.style.transform = `scaleX(${progress / 100})`
}

watch(() => props.content, (content, _, onCleanup) => {
  longArticle.value = false
  items.value = []
  activeId.value = ''
  percent.value = 0
  progress = 0
  if (!content) return

  let frame = null
  let measureLayout = true
  let readHeadings = true
  let readScroll = true
  let bounds
  let headings = []
  let displayed = null
  let target = 0
  let previousTime = 0
  const inReadingArea = new Set()

  const headingObserver = typeof IntersectionObserver === 'function' ? new IntersectionObserver((entries) => {
    for (const entry of entries) {
      if (entry.isIntersecting) inReadingArea.add(entry.target)
      else inReadingArea.delete(entry.target)
    }
    scheduleScroll()
  }, { rootMargin: '0px 0px -65% 0px' }) : null

  function queueFrame() {
    if (frame === null && !document.hidden) frame = window.requestAnimationFrame(renderArticleRail)
  }

  function scheduleScroll() {
    readScroll = true
    queueFrame()
  }

  function scheduleMeasure() {
    measureLayout = true
    scheduleScroll()
  }

  function measure(scrollTop) {
    const { top, height } = content.getBoundingClientRect()
    bounds = { top: top + scrollTop, height, viewport: window.innerHeight }
    if (readHeadings) {
      readHeadings = false
      headingObserver?.disconnect()
      inReadingArea.clear()
      items.value = [...content.querySelectorAll('h2, h3')].map((element, index) => {
        if (!element.id) element.id = `${headingPrefix}-section-${index + 1}`
        if (!element.hasAttribute('tabindex')) element.tabIndex = -1
        headingObserver?.observe(element)
        return { element, id: element.id, title: element.textContent.trim(), level: element.tagName }
      })
    }
    headings = items.value.map((item) => ({ ...item, top: item.element.getBoundingClientRect().top + scrollTop }))
    longArticle.value = height >= MINIMUM_ARTICLE_PX || headings.length >= 2
  }

  function read(scrollTop) {
    const { top, height, viewport } = bounds
    const readingLine = scrollTop + viewport * 0.35
    let passed
    for (const heading of headings) {
      if (heading.top > readingLine + 0.5) break
      passed = heading
    }
    activeId.value = (passed || headings.find(({ element }) => inReadingArea.has(element)) || headings[0])?.id || ''
    const viewportTravel = Math.min(scrollTop, viewport)
    const position = (scrollTop - top + viewportTravel) / Math.max(height, 1)
    target = Math.max(0, Math.min(100, position * 100))
  }

  function renderArticleRail(time) {
    frame = null
    if (document.hidden) return
    if (readScroll) {
      readScroll = false
      const scrollTop = Math.max(0, window.scrollY)
      if (measureLayout) {
        measureLayout = false
        measure(scrollTop)
      }
      if (!longArticle.value) {
        displayed = null
        return
      }
      read(scrollTop)
    }

    if (displayed === null || motion.value === 'reduce') displayed = target
    else {
      const elapsed = previousTime ? Math.min(time - previousTime, 64) : 16.7
      displayed += (target - displayed) * (1 - Math.exp(-elapsed / PROGRESS_RESPONSE_MS))
      if (Math.abs(target - displayed) < SETTLE_DISTANCE) displayed = target
    }

    progress = displayed
    percent.value = Math.round(displayed)
    paintProgress(progressBar.value)
    previousTime = displayed === target ? 0 : time
    if (displayed !== target) queueFrame()
  }

  function stopFrame() {
    if (frame !== null) window.cancelAnimationFrame(frame)
    frame = null
    previousTime = 0
  }

  function onVisibilityChange() {
    if (document.hidden) stopFrame()
    else scheduleMeasure()
  }

  const resizeObserver = typeof ResizeObserver === 'function' ? new ResizeObserver(scheduleMeasure) : null
  resizeObserver?.observe(content)
  const mutationObserver = new MutationObserver(() => {
    readHeadings = true
    scheduleMeasure()
  })
  mutationObserver.observe(content, { childList: true, characterData: true, subtree: true })
  window.addEventListener('scroll', scheduleScroll, { passive: true })
  window.addEventListener('resize', scheduleMeasure, { passive: true })
  document.addEventListener('visibilitychange', onVisibilityChange)
  refreshMotion = queueFrame
  scheduleMeasure()

  onCleanup(() => {
    refreshMotion = undefined
    stopFrame()
    resizeObserver?.disconnect()
    mutationObserver.disconnect()
    headingObserver?.disconnect()
    window.removeEventListener('scroll', scheduleScroll)
    window.removeEventListener('resize', scheduleMeasure)
    document.removeEventListener('visibilitychange', onVisibilityChange)
  })
}, { immediate: true, flush: 'post' })

function openToc(event) {
  event.currentTarget.focus({ preventScroll: true })
  tocOpen.value = true
}

function jumpToHeading(event, heading) {
  if (event.metaKey || event.ctrlKey || event.altKey || event.shiftKey) return
  event.preventDefault()
  if (wide.value) {
    focusHeading(heading)
  } else if (tocOpen.value) {
    pendingHeading = heading
    tocOpen.value = false
  }
}

function onTocClosed() {
  const heading = pendingHeading
  pendingHeading = null
  if (heading?.isConnected) focusHeading(heading)
}

function focusHeading(heading) {
  heading.focus({ preventScroll: true })
  heading.scrollIntoView({ block: 'start', behavior: motion.value === 'reduce' ? 'instant' : 'smooth' })
}
</script>

<style scoped>
.article-rail {
  position: fixed;
  z-index: 3;
  top: max(calc(var(--screen-nav-height) + 30px), 15vh);
  left: calc(50% + 416px);
  width: min(185px, calc(50vw - 432px));
  max-height: min(62dvh, 480px);
  overflow: auto;
  overscroll-behavior: contain;
  padding: 8px 5px;
  color: var(--portal-muted);
  font-size: var(--screen-font-xs);
}

.article-rail__readout {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 8px;
  padding-inline: 3px;
}

.article-rail__readout strong {
  color: var(--portal-text);
  font-family: var(--portal-mono);
  font-size: 15px;
  font-variant-numeric: tabular-nums;
}

.article-rail__track {
  height: 2px;
  margin: 6px 3px 12px;
  background: var(--portal-border);
}

.article-rail__track span {
  display: block;
  height: 100%;
  background: var(--portal-accent);
  transform: scaleX(0);
  transform-origin: left;
}

.article-rail__toc ol {
  --sliding-highlight-background: var(--portal-soft);
  --sliding-highlight-radius: 2px;
  --sliding-selected-background: var(--portal-accent-soft);
  --sliding-selected-radius: 2px;
  --sliding-selected-shadow: inset 1px 0 var(--portal-accent);
  margin-inline: 3px;
}

.article-rail__toc a {
  display: block;
  padding: 5px 7px;
  border-inline-start: 1px solid var(--portal-border);
  color: var(--portal-muted);
  line-height: 1.45;
  overflow-wrap: anywhere;
}

.article-rail__toc a:is(:hover, :focus-visible, [aria-current='location']) { color: var(--portal-text); }
.article-rail__toc a[aria-current='location'] { border-inline-start-color: transparent; }
.article-rail__child a { padding-inline-start: 16px; }

.article-rail__toggle {
  position: fixed;
  z-index: 4;
  right: 16px;
  bottom: calc(16px + var(--portal-dock-space, 0px) + env(safe-area-inset-bottom, 0px));
  display: grid;
  width: 44px;
  height: 44px;
  place-items: center;
  border: 1px solid var(--portal-control-border);
  border-radius: 50%;
  background: var(--portal-surface);
  color: var(--portal-text);
  box-shadow: var(--screen-shadow-subtle);
}

.article-rail__toggle:hover {
  border-color: var(--portal-accent);
  background: var(--portal-soft);
}

.article-rail__toggle:focus-visible {
  outline: 2px solid var(--portal-accent);
  outline-offset: 3px;
}

.article-rail__sheet-progress {
  margin: 0 3px 10px;
  color: var(--portal-muted);
  font-size: var(--screen-font-xs);
}

.article-rail__sheet-progress strong {
  color: var(--portal-text);
  font-variant-numeric: tabular-nums;
}

.article-rail__toc--sheet a {
  display: flex;
  min-height: 44px;
  align-items: center;
  border-radius: 2px;
}

</style>
