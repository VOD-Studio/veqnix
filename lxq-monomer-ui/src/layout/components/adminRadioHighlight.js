import { mountSlidingHighlight } from '@/shared/motion/slidingHighlight'

const mounted = new WeakMap()
const options = {
  items: '.el-radio-button:not(.is-disabled)',
  selected: '.el-radio-button.is-active:not(.is-disabled)',
}

export const vAdminRadioHighlight = {
  mounted(group) {
    mounted.set(group, mountSlidingHighlight(group, options))
  },
  beforeUnmount(group) {
    mounted.get(group)?.destroy()
    mounted.delete(group)
  },
}
