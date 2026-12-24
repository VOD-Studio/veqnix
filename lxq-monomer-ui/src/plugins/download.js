import feedback from '@/utils/feedback'
import axios from 'axios'
import { saveAs } from 'file-saver'
import { getToken } from '@/utils/auth'
import errorCode from '@/utils/errorCode'
import { blobValidate } from '@/utils/lxq'
import modal from './modal'

const baseURL = import.meta.env.VITE_APP_BASE_API

export default {
  zip(url, name) {
    var url = baseURL + url
    const closeLoading = modal.loading('正在下载数据，请稍候', { lock: false })
    axios({
      method: 'get',
      url: url,
      responseType: 'blob',
      headers: { 'Authorization': 'Bearer ' + getToken() }
    }).then((res) => {
      const isBlob = blobValidate(res.data)
      if (isBlob) {
        const blob = new Blob([res.data], { type: 'application/zip' })
        this.saveAs(blob, name)
      } else {
        this.printErrMsg(res.data)
      }
    }).catch((r) => {
      console.error(r)
      feedback.error('下载文件出现错误，请联系管理员！')
    }).finally(closeLoading)
  },
  saveAs(text, name, opts) {
    saveAs(text, name, opts)
  },
  async printErrMsg(data) {
    const resText = await data.text()
    const rspObj = JSON.parse(resText)
    const errMsg = errorCode[rspObj.code] || rspObj.msg || errorCode['default']
    feedback.error(errMsg)
  }
}

