import { mountSlidingHighlight } from '@/shared/motion/slidingHighlight'

export const adminMenuHighlight = {
  items: '.el-menu-item:not(.is-disabled), .el-sub-menu:not(.is-disabled) > .el-sub-menu__title',
  selected: '.el-menu-item.is-active, .el-sub-menu.is-active:not(:has(.el-menu--inline .el-menu-item.is-active)) > .el-sub-menu__title',
  focusWithin: 'a, .el-sub-menu',
}

export const adminDropdownHighlight = { items: '.el-dropdown-menu__item:not(.is-disabled)' }

const popups = new WeakMap()

// Element Plus owns the popup list. Its Vue-owned rows share one highlight on that list.
export const vAdminPopupHighlight = {
  mounted(row) {
    const popup = row.closest('.el-menu--popup')
    if (!popup) return
    let shared = popups.get(popup)
    if (!shared) {
      shared = { highlight: mountSlidingHighlight(popup, adminMenuHighlight), rows: 0 }
      popups.set(popup, shared)
    }
    shared.rows += 1
  },
  beforeUnmount(row) {
    const popup = row.closest('.el-menu--popup')
    const shared = popups.get(popup)
    if (!shared) return
    shared.rows -= 1
    if (shared.rows === 0) {
      shared.highlight.destroy()
      popups.delete(popup)
    }
  },
}
