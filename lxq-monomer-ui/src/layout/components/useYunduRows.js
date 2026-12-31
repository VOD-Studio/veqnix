import { inject } from 'vue'
import { useYundu } from '@/screen/shared/theme/yundu'

// 只投影当前列表声明的可见字段。单击控件保留其原始行为，详情继续经过业务页的权限判断。
export function useYunduRows(options) {
  const yundu = useYundu()
  const drawer = inject('yundu-row-preview', null)
  return function previewRow(row, column, event) {
    if (!yundu.value || !drawer?.value || column?.type === 'selection') return
    if (event?.target?.closest('button, a, input, textarea, select, label, summary, [role=button], [role=switch], .el-switch, .el-checkbox, .el-dropdown, .el-table__expand-icon')) return
    if (event && window.getSelection()?.toString()) return
    drawer.value.open(options, row)
  }
}
