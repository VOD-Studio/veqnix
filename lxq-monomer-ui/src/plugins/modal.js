import feedback from '@/utils/feedback'
import { ElMessageBox, ElLoading } from 'element-plus'

let loadingInstance

function closeLoading(instance = loadingInstance) {
  if (!instance || instance !== loadingInstance) return
  loadingInstance = undefined
  instance.close()
}

export default {
  // 操作结果统一进入居中提示。需要用户确认或输入的对话框仍由 MessageBox 负责。
  msg: feedback.info,
  msgError: feedback.error,
  msgSuccess: feedback.success,
  msgWarning: feedback.warning,
  notify: feedback.info,
  notifyError: feedback.error,
  notifySuccess: feedback.success,
  notifyWarning: feedback.warning,
  alert(content) {
    return ElMessageBox.alert(content, "系统提示")
  },
  alertError: feedback.error,
  alertSuccess: feedback.success,
  alertWarning: feedback.warning,
  // 确认窗体
  confirm(content) {
    return ElMessageBox.confirm(content, "系统提示", {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: "warning",
    })
  },
  // 提交内容
  prompt(content) {
    return ElMessageBox.prompt(content, "系统提示", {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: "warning",
    })
  },
  // 打开遮罩层
  loading(content, { lock = true } = {}) {
    const instance = ElLoading.service({
      lock,
      text: content,
    })
    loadingInstance = instance
    return () => closeLoading(instance)
  },
  // 关闭遮罩层
  closeLoading,
  closeAll() {
    closeLoading()
    ElMessageBox.close()
    feedback.closeAll()
  }
}
