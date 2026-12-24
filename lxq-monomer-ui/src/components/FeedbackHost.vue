<template>
  <Teleport :to="target">
    <section class="feedback-stack" role="region" aria-label="操作提示" data-quiet-motion
             :aria-hidden="messages.length ? undefined : true" @focusin="rememberFocus"
             :data-compact="compact || undefined" :data-short="short || undefined" :style="viewport">
      <TransitionGroup name="feedback" appear :css="!ownerDocument" @before-leave="disableLeaving">
        <div v-for="item in messages" :key="item.id" class="feedback-card" :data-tone="item.type"
             :data-paused="item.paused || undefined" :style="{ '--lifetime': item.duration + 'ms' }"
             @pointermove="holdMouse($event, item)" @pointerleave="item.resume('hover')"
             @focusin="item.pause('focus')" @focusout="releaseFocus($event, item)"
             @keydown.esc.stop.prevent="dismiss($event, item)">
          <span class="feedback-mark" aria-hidden="true">
            <AppIcon :name="icons[item.type]" :size="22" :stroke-width="item.type === 'warning' ? 2 : 2.7" />
            <svg v-if="item.duration > 0" :key="item.revision" class="feedback-clock" viewBox="0 0 44 44">
              <circle cx="22" cy="22" r="21" pathLength="1" />
            </svg>
          </span>
          <div class="feedback-copy" :data-feedback-id="item.id" :role="item.type === 'error' ? 'alert' : 'status'"
               aria-atomic="true" :aria-label="labels[item.type]" tabindex="0" @pointerdown="holdLongText">
            <component v-if="isVNode(item.message)" :is="item.message" />
            <template v-else>{{ item.message }}</template>
          </div>
          <button class="feedback-close" type="button" aria-label="关闭提示" @mousedown.prevent @click.stop="dismiss($event, item)">
            <AppIcon name="close" :size="17" />
          </button>
        </div>
      </TransitionGroup>
    </section>
  </Teleport>
</template>

<script setup>
import { isVNode, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { feedbackFor } from '@/utils/feedback'

const props = defineProps({ ownerDocument: Object })
const doc = props.ownerDocument || document
const view = doc.defaultView
const visual = view.visualViewport
const feedback = feedbackFor(doc)
const { messages } = feedback
const icons = { success: 'check', warning: 'warning', error: 'exclamation', info: 'info-small' }
const labels = { success: '成功', warning: '注意', error: '出错了', info: '提示' }
const target = shallowRef(doc.body)
const viewport = shallowRef({})
const compact = ref(false)
const short = ref(false)
let returnFocus

// 原生 showModal 会使弹窗外的节点不可交互。关闭或切换弹窗后将提示移回当前可用层。
function syncLayer() {
  target.value = doc.activeElement?.closest('dialog:modal') || [...doc.querySelectorAll('dialog:modal')].at(-1) || doc.body
}

function syncViewport() {
  const { width, height, offsetLeft, offsetTop } = visual || {
    width: view.innerWidth, height: view.innerHeight, offsetLeft: 0, offsetTop: 0,
  }
  compact.value = height < 460 || messages.length > 1
  short.value = height <= 300
  viewport.value = {
    left: offsetLeft + width / 2 + 'px',
    top: offsetTop + height / 2 + 'px',
    '--available-width': width + 'px',
    '--available-height': height + 'px',
    '--count': messages.length,
  }
}

function syncVisibility() {
  for (const item of messages) {
    if (doc.hidden) item.pause('hidden')
    else item.resume('hidden')
  }
}

watch(() => [...messages], (items, _, onCleanup) => {
  if (!items.length) {
    target.value = doc.body
    return
  }
  syncLayer()
  syncViewport()
  syncVisibility()
  const observer = new MutationObserver(records => {
    if (!target.value.isConnected || records.some(record => record.type === 'attributes')) syncLayer()
  })
  observer.observe(doc.body, { subtree: true, childList: true, attributeFilter: ['open'] })
  doc.addEventListener('close', syncLayer, true)
  doc.addEventListener('visibilitychange', syncVisibility)
  const viewportEvents = visual || view
  viewportEvents.addEventListener('resize', syncViewport)
  viewportEvents.addEventListener('scroll', syncViewport)
  onCleanup(() => {
    observer.disconnect()
    doc.removeEventListener('close', syncLayer, true)
    doc.removeEventListener('visibilitychange', syncVisibility)
    viewportEvents.removeEventListener('resize', syncViewport)
    viewportEvents.removeEventListener('scroll', syncViewport)
  })
}, { immediate: true })

onBeforeUnmount(feedback.closeAll)

// 在鼠标下方出现时不能无限停留。触屏点击也不会产生粘滞悬停。
function holdMouse(event, item) {
  if (event.pointerType === 'mouse') item.pause('hover')
}

function holdLongText(event) {
  const text = event.currentTarget
  if (text.scrollHeight > text.clientHeight) text.focus({ preventScroll: true })
}

function rememberFocus(event) {
  if (!event.currentTarget.contains(event.relatedTarget)) returnFocus = event.relatedTarget
}

function releaseFocus(event, item) {
  if (!event.currentTarget.contains(event.relatedTarget)) item.resume('focus')
  if (!event.relatedTarget?.closest?.('.feedback-stack')) returnFocus = null
}

function dismiss(event, item) {
  // 在 Teleport 切回页面前还原键盘焦点，鼠标关闭不打断当前输入。
  if (event.currentTarget.closest('.feedback-card').contains(doc.activeElement) && returnFocus?.isConnected) {
    returnFocus.focus({ preventScroll: true })
  }
  item.close()
}

function disableLeaving(element) {
  element.inert = true
  element.setAttribute('aria-hidden', 'true')
}
</script>

<style scoped>
.feedback-stack {
  --gutter: max(16px, env(safe-area-inset-left), env(safe-area-inset-right));
  --available-height: 100dvh;
  --available-width: 100vw;
  position: fixed;
  z-index: 2147483000;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  width: max-content;
  max-width: min(30rem, calc(var(--available-width) - 2 * var(--gutter)));
  transform: translate(-50%, -50%);
  pointer-events: none;
  font-family: var(--portal-sans);
  text-align: start;
}

.feedback-card {
  --tone: var(--portal-info);
  --mark: 36px;
  --radius: 18px;
  --shadow: rgb(18 21 37 / 16%);
  display: flex;
  position: relative;
  align-items: center;
  box-sizing: border-box;
  gap: 14px;
  max-width: 100%;
  padding: 16px 12px 16px 20px;
  color: var(--portal-text);
  background: var(--portal-surface) var(--portal-paper-texture);
  border: 1px solid color-mix(in srgb, var(--tone) 24%, var(--portal-surface));
  border-radius: var(--radius);
  box-shadow: 0 14px 42px -8px var(--shadow), 0 3px 10px rgb(0 0 0 / 8%);
  pointer-events: auto;
}

.feedback-card[data-tone='success'] { --tone: var(--portal-success); }
.feedback-card[data-tone='error'] { --tone: var(--portal-danger); }
.feedback-card[data-tone='warning'] { --tone: var(--portal-warning); }
.feedback-card[inert] { pointer-events: none; }
/* 新提示到达时，退出中的旧卡片不能再占据屏幕中心。 */
.feedback-stack:has(.feedback-card:not([inert])) .feedback-card[inert] { display: none; }
html[data-resolved-appearance='dark'] .feedback-card { --shadow: rgb(0 0 0 / 55%); }

.feedback-mark {
  display: grid;
  place-items: center;
  position: relative;
  flex: none;
  width: var(--mark);
  height: var(--mark);
  border-radius: 50%;
  background-color: var(--tone);
  color: var(--portal-surface);
  box-shadow: 0 0 0 5px color-mix(in srgb, var(--tone) 10%, transparent);
}

.feedback-clock {
  position: absolute;
  inset: -5px;
  width: calc(100% + 10px);
  height: calc(100% + 10px);
  stroke: var(--tone);
  stroke-width: 1.6;
  stroke-linecap: round;
  fill: none;
  opacity: .65;
  transform: rotate(-90deg);
}

.feedback-copy {
  min-width: 0;
  max-height: clamp(24px, calc((var(--available-height) - 40px) / var(--count) - 52px), 16rem);
  overflow: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  font-size: 16px;
  font-weight: 600;
  line-height: 1.55;
  white-space: pre-line;
  overflow-wrap: anywhere;
}

.feedback-close {
  display: grid;
  flex: none;
  place-items: center;
  width: 32px;
  height: 32px;
  padding: 0;
  background: transparent;
  border: 0;
  border-radius: 50%;
  color: var(--portal-muted);
  cursor: pointer;
  touch-action: manipulation;
}

.feedback-close:is(:hover, :focus-visible) { color: var(--portal-text); background: var(--portal-soft); }
.feedback-close:active { background: color-mix(in srgb, var(--tone) 14%, transparent); }
.feedback-card :focus-visible { outline: 2px solid var(--tone); outline-offset: 2px; }

/* 后台与 HR 保持紧凑，给列表与表单多留一些可视空间。 */
html:is(.admin-editorial-shell, .hr-editorial) .feedback-card {
  --radius: 14px;
  --mark: 32px;
  padding-block: 14px;
}

html.hr-editorial .feedback-card { border-inline-start: 3px solid var(--tone); }

/* 水墨沿用宣纸与印章，科技沿用夜色面板和仪表刻度。 */
html:not([data-portal-theme]) .feedback-card {
  --radius: 7px;
  font-family: var(--portal-serif);
  letter-spacing: .02em;
  border-color: var(--portal-border);
}

html:not([data-portal-theme]) .feedback-mark {
  border-radius: 6px 4px 7px 5px;
  box-shadow: inset 0 0 0 2px var(--tone), inset 0 0 0 3px var(--portal-surface);
  transform: rotate(-5deg);
}

html:not([data-portal-theme]) .feedback-clock { display: none; }
html[data-portal-theme='tech'] .feedback-card {
  --radius: 8px;
  background-color: color-mix(in srgb, var(--tone) 5%, var(--portal-surface));
  border-color: color-mix(in srgb, var(--tone) 55%, var(--portal-surface));
  font-family: var(--portal-mono), var(--portal-sans);
}
html[data-portal-theme='tech'] .feedback-mark {
  background-color: color-mix(in srgb, var(--tone) 12%, var(--portal-surface));
  color: var(--tone);
  box-shadow: 0 0 18px color-mix(in srgb, var(--tone) 20%, transparent);
}
html[data-portal-theme='tech'] .feedback-clock { opacity: 1; }

@media (max-width: 600px), (pointer: coarse) {
  .feedback-close { width: 44px; height: 44px; }
  .feedback-card { gap: 12px; padding: 8px 4px 8px 16px; }
}

@media (max-width: 600px) {
  .feedback-stack:not([data-compact]) {
    min-width: min(184px, calc(var(--available-width) - 2 * var(--gutter)));
  }
  .feedback-stack:not([data-compact]) .feedback-card {
    --mark: 42px;
    flex-direction: column;
    gap: 16px;
    min-width: 100%;
    padding: 24px 22px 18px;
    text-align: center;
    text-wrap: balance;
  }
  .feedback-stack:not([data-compact]) .feedback-close { position: absolute; inset: 3px 3px auto auto; }
  .feedback-stack:not([data-compact]) .feedback-copy { max-height: min(16rem, var(--available-height) - 152px); }
}

.feedback-stack[data-short] { gap: 4px; }
html .feedback-stack[data-short] .feedback-card { padding-block: 2px; }

@media (prefers-reduced-motion: no-preference) {
  .feedback-enter-active { transition: transform var(--motion-float-in) var(--motion-ease), opacity var(--motion-float-in); }
  .feedback-leave-active { transition: transform var(--motion-float-out) var(--motion-ease-out), opacity var(--motion-float-out); }
  .feedback-enter-from { transform: translateY(var(--motion-toast-rise)) scale(.96); opacity: 0; }
  .feedback-leave-to { transform: scale(.97); opacity: 0; }
  .feedback-clock circle { stroke-dasharray: 1; animation: feedback-time var(--lifetime) linear forwards; }
  .feedback-card[data-paused] .feedback-clock circle { animation-play-state: paused; }
  .feedback-card[data-tone='success'] .feedback-mark :deep(.app-icon path) {
    stroke-dasharray: 24;
    animation: feedback-check var(--motion-duration-300ms) var(--motion-ease) backwards;
  }
}

@keyframes feedback-time { to { stroke-dashoffset: 1; } }
@keyframes feedback-check { from { stroke-dashoffset: 24; } }
</style>
