import { nativeRequest, supports } from './native'
import { validateAttachmentFile } from '@/screen/entities/im/attachmentFiles'
import { getToken } from './api/token'

const resumeTypes = new Map([
  ['application/pdf', 'pdf'],
  ['application/msword', 'doc'],
  ['application/vnd.openxmlformats-officedocument.wordprocessingml.document', 'docx']
])
const chunkSize = 96 * 1024
let busy = false

export function encodeChunk(blob) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(reader.result.split(',')[1])
    reader.onerror = () => reject(new Error('读取附件失败'))
    reader.readAsDataURL(blob)
  })
}

export async function saveResume(blob, name, account) {
  const extension = resumeTypes.get(blob.type)
  if (!extension || blob.size > 10 * 1024 * 1024) throw new Error('简历附件格式或大小异常')
  const filename = name || '简历附件.' + extension
  if (!filename.toLowerCase().endsWith('.' + extension)) throw new Error('简历类型与文件名不符')
  await savePrivateFile(blob, filename, blob.size, account)
}

// 沿用业务接口的 Bearer / 分享解锁头。桥只能接收已校验的内容，不接收 URL、Cookie 或路径。
export async function savePrivateFile(blob, name, size, account = getToken(), { album, chat, audio } = {}) {
  if (busy) throw new Error('请等待上一个文件保存完成')
  if (typeof name !== 'string' || /[\\/:*?"<>|\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]/.test(name)
    || name.length > 320 || name.endsWith('.') || name !== name.trim() || validateAttachmentFile({ name, size })
    || size !== blob.size || (!resumeTypes.has(blob.type) && blob.type !== 'application/octet-stream')) {
    throw new Error('附件名称、大小或格式异常，请重新获取')
  }
  return transferFile(blob, account, chat ? 'chatSave' : 'saveBegin', {
    name, size, mime: 'application/octet-stream', ...(album ? { album } : {}), ...(audio ? { audio } : {})
  })
}

export function copyNativeImage(file, account) {
  return transferFile(file, account, 'clipBegin', { ext: file.name.split('.').pop(), size: file.size })
}

async function transferFile(blob, account, method, params) {
  if (busy) throw new Error('请等待上一个文件保存完成')
  const size = blob.size
  busy = true
  let started = false
  try {
    const name = params.name || ''
    const prefix = await blob.slice(0, 4096).text()
    if ((!/\.html?$/i.test(name) && /^\s*(?:<!doctype\s+html|<html[\s>])/i.test(prefix))
      || (!/\.jsonl?$/i.test(name) && /^\s*\{/.test(prefix) && /"(?:code|error|status)"\s*:/.test(prefix))) {
      throw new Error('服务器返回错误信息，请确认登录状态后重试')
    }
    if (!await supports('saveFile')) throw new Error('请升级客户端或在浏览器中登录下载附件')
    const checkAccount = () => {
      if (account !== getToken()) throw new Error('登录状态已改变，已停止保存')
    }
    checkAccount()
    await nativeRequest(method, params, 120000)
    started = true
    for (let offset = 0; offset < size; offset += chunkSize) {
      checkAccount()
      const base64 = await encodeChunk(blob.slice(offset, offset + chunkSize))
      await nativeRequest('saveChunk', { offset, base64 }, 15000)
    }
    checkAccount()
    return await nativeRequest('saveEnd', {}, 30000)
  } catch (error) {
    if (started) await nativeRequest('saveCancel').catch(() => {})
    throw error
  } finally {
    busy = false
  }
}
