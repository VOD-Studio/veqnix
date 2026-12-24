/**
 * 筛选管理子页面（岗位管理/筛选规则/IP管理/提交记录）共用工具
 * 原单页 Tab 结构拆为二级菜单时抽出
 */

/** 时间格式化（LocalDateTime 的 T 分隔符替换为空格） */
export const fmt = t => (t ? String(t).replace('T', ' ').substring(0, 19) : '—')

/** 流程状态文案 */
export const statusText = s => ({
  RUNNING: '进行中', WAITING_HUMAN: '等待人工处理', FINISHED_PASSED: '已通过',
  FINISHED_REJECTED: '未通过', FAILED: '异常'
}[s] || '已提交')

/** 流程状态标签颜色 */
export const statusType = s => ({
  RUNNING: 'primary', WAITING_HUMAN: 'warning', FINISHED_PASSED: 'success',
  FINISHED_REJECTED: 'danger', FAILED: 'danger'
}[s] || 'info')
