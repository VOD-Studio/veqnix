import { onBeforeUnmount, onMounted } from 'vue'
import { usePopperContainer } from 'element-plus'
import { mountSlidingHighlight } from '@/shared/motion/slidingHighlight'

const listSelector = '.el-select-dropdown__list:not(.el-vl__window)'
const optionSelector = '.el-select-dropdown__item[role="option"]'
const options = {
  items: `${optionSelector}:not([aria-disabled="true"])`,
  active: `${optionSelector}.is-hovering:not([aria-disabled="true"])`,
  pointer: false,
}

export function useAdminSelectHighlights() {
  const { id } = usePopperContainer()
  const mounted = new Map()
  let observer

  onMounted(() => {
    const container = document.getElementById(id.value)
    if (!container) return

    function syncLists() {
      const lists = new Set([...container.querySelectorAll(listSelector)].filter(list =>
        list.querySelector(optionSelector) && !list.querySelector('.el-tree, .el-cascader-panel'),
      ))
      for (const [list, highlight] of mounted) {
        if (lists.has(list)) continue
        highlight.destroy()
        mounted.delete(list)
      }
      for (const list of lists) {
        if (!mounted.has(list)) mounted.set(list, mountSlidingHighlight(list, options))
      }
    }

    observer = new MutationObserver(records => {
      if (records.some(record => record.type === 'childList')) syncLists()
      const changedLists = new Set(records.flatMap(({ target, type }) =>
        type === 'attributes' && target.matches(optionSelector) ? [target.closest(listSelector)] : [],
      ))
      for (const list of changedLists) mounted.get(list)?.update(options)
    })
    observer.observe(container, { subtree: true, childList: true, attributeFilter: ['class'] })
    syncLists()
  })

  onBeforeUnmount(() => {
    observer?.disconnect()
    for (const highlight of mounted.values()) highlight.destroy()
    mounted.clear()
  })
}
