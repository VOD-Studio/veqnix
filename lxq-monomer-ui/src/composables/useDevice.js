import { computed } from 'vue'
import useAppStore from '@/store/modules/app'

/**
 * 设备类型判定（与 layout 的 device 状态同源，断点 992px）
 *
 * 用法：
 *   const { isMobile } = useDevice()
 *   <el-dialog :width="isMobile ? '90%' : '500px'">
 *   <el-table-column :fixed="isMobile ? 'right' : false">
 *
 * 全站统一使用本 composable，替代各页面重复声明
 * `computed(() => appStore.device === 'mobile')`。
 */
export function useDevice() {
  const appStore = useAppStore()

  /** 是否移动端（视口宽度 ≤ 991px） */
  const isMobile = computed(() => appStore.device === 'mobile')

  return { isMobile, device: appStore.device }
}
