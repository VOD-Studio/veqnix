// 流程节点定义：与后端 graph/FlowNodes.java 保持一致（key + 中文名 + 执行顺序）
// 后端改动节点时需同步此文件

export const FLOW_NODES = [
  { key: 'extract', name: '简历上传与信息提取' },
  { key: 'confirmExtract', name: '信息确认', hitl: true },
  { key: 'filter', name: '硬性条件初筛' },
  { key: 'evaluate', name: '深度评估（AI 匹配）' },
  { key: 'route', name: '岗位路由' },
  { key: 'parallelScore', name: '五维并行评分' },
  { key: 'aggregate', name: '评分汇总与排名' },
  { key: 'genQuestions', name: '生成个性化面试题' },
  { key: 'writtenExam', name: '笔试作答', hitl: true },
  { key: 'gradeExam', name: '笔试 AI 评分' },
  { key: 'decision', name: '面试等级判定' },
  { key: 'backgroundCheck', name: '背景调查' },
  { key: 'offer', name: '生成 Offer 并发送' },
  { key: 'reject', name: '发送淘汰通知' }
]

/** HITL 节点 key：提取信息人工确认 / 候选人笔试作答 */
export const HITL_CONFIRM_EXTRACT = 'confirmExtract'
export const HITL_WRITTEN_EXAM = 'writtenExam'

/** 节点状态 → 展示文案（PENDING/RUNNING/PASSED/FAILED/WAITING_HUMAN） */
export const NODE_STATUS_TEXT = {
  PENDING: '等待中',
  RUNNING: '进行中',
  PASSED: '已通过',
  FAILED: '未通过',
  WAITING_HUMAN: '等待你的操作'
}

/** 流程状态 → 展示文案 */
export const FLOW_STATUS_TEXT = {
  RUNNING: '筛选进行中',
  WAITING_HUMAN: '等待你的操作',
  FINISHED_PASSED: '恭喜，筛选通过',
  FINISHED_REJECTED: '很遗憾，未通过筛选',
  FAILED: '流程异常'
}

export const FLOW_REVIEW_STATUS_TEXT = {
  RUNNING: '筛选进行中',
  WAITING_HUMAN: '待人工处理',
  FINISHED_PASSED: '已通过',
  FINISHED_REJECTED: '未通过',
  FAILED: '流程异常'
}
