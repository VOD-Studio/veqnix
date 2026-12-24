import { mountSlidingHighlight } from '@/shared/motion/slidingHighlight'

const tableBody = '.el-table__body-wrapper .el-scrollbar__view'
const fixedColumn = '.el-table-fixed-column--left, .el-table-fixed-column--right'
const highlights = new WeakMap()

export const vAdminTableHighlight = {
  mounted(layout) {
    const mounted = new Map()

    function syncTables() {
      const eligible = new Set()
      for (const body of layout.querySelectorAll(tableBody)) {
        const table = body.closest('.el-table')
        if (!table || !body.querySelector(':scope > .el-table__body') || table.classList.contains('el-table--striped')) continue
        if (table.classList.contains('el-table--scrollable-x') && table.querySelector(fixedColumn)) continue
        eligible.add(body)
        if (mounted.has(body)) continue
        body.classList.add('admin-sliding-table')
        mounted.set(body, mountSlidingHighlight(body, { items: '.el-table__body > tbody > .el-table__row' }))
      }

      for (const body of mounted.keys()) {
        if (!eligible.has(body)) remove(body)
      }
    }

    function remove(body) {
      mounted.get(body).destroy()
      mounted.delete(body)
      body.classList.remove('admin-sliding-table')
    }

    const observer = new MutationObserver((records) => {
      if (records.some(({ type, target }) => type === 'childList' || target.matches('.el-table'))) syncTables()
    })
    observer.observe(layout, { subtree: true, childList: true, attributes: true, attributeFilter: ['class'] })
    syncTables()

    highlights.set(layout, () => {
      observer.disconnect()
      for (const body of mounted.keys()) remove(body)
    })
  },
  beforeUnmount(layout) {
    highlights.get(layout)?.()
    highlights.delete(layout)
  },
}
