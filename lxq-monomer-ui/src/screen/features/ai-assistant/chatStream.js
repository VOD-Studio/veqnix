import { ensureDeviceAccess, deviceSession } from '@/screen/shared/api/token'
import { handleUnauthorized } from '@/screen/shared/api/request'
import { chatCompletionsUrl } from '@/screen/entities/ai/api'

/**
 * AI 对话 SSE 流（POST + fetch getReader，带平台 JWT；接口是 text/event-stream）
 * 事件协议（与后端 AiChatService 约定）：
 *   message   → 文本增量（多行 data 用 \n 拼接）
 *   session   → JSON { sessionId, sessionName }（新会话首帧）
 *   status    → 思考/执行步骤文本
 *   reasoning → 深度思考增量（reasoning_content / <think> 块剥离结果，进思考框不进正文气泡）
 *   action    → JSON 操作预览
 *   done      → JSON { tokenUsage }
 *   error     → 错误文本
 * 附件（多模态）：attachments = [{kind:image|file, name, url, size}]，
 *   url 为文件服务返回的 /statics/... 相对路径（图片走视觉模型，文档服务端抽文本注入）
 */
export async function streamChat({ sessionId, question, scope, attachments, signal }, handlers = {}) {
  const token = await ensureDeviceAccess()
  const resp = await fetch(chatCompletionsUrl(), {
    method: 'POST',
    signal,
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      Authorization: `Bearer ${token}`
    },
    body: JSON.stringify({
      sessionId: sessionId || null,
      question,
      datasource: scope || 'all',
      attachments: Array.isArray(attachments) ? attachments : []
    })
  })
  if (!resp.ok || !resp.body || !resp.headers.get('Content-Type')?.includes('text/event-stream')) {
    const body = await resp.json().catch(() => null)
    const code = body?.code || resp.status
    if (code === 401) {
      if (deviceSession(token)) await ensureDeviceAccess(token, { force: true })
      else handleUnauthorized(token)
    }
    const fallback = resp.ok ? '服务未返回有效的生成流' : `请求失败（${resp.status}）`
    throw new Error(body?.msg || body?.message || fallback)
  }

  const reader = resp.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let completed = false

  const dispatch = (raw) => {
    let name = 'message'
    const dataLines = []
    raw.split(/\r\n|[\r\n]/).forEach((line) => {
      if (line.startsWith('event:')) name = line.slice(6).trim()
      else if (line.startsWith('data:')) dataLines.push(line.slice(5).replace(/^ /, ''))
    })
    if (!dataLines.length) return
    const data = dataLines.join('\n')
    // 服务端错误可以先于 done、也可以跟在 done 同批到达。
    if (name === 'error') throw new Error(data || '服务未能完成回复')
    if (completed) return
    if (name === 'message') handlers.onMessage?.(data)
    else if (name === 'session') {
      let info
      try { info = JSON.parse(data) }
      catch { info = data }
      handlers.onSession?.(typeof info === 'object' && info !== null ? info : { sessionId: info, sessionName: '' })
    } else if (name === 'status') handlers.onStatus?.(data)
    else if (name === 'reasoning') handlers.onReasoning?.(data)
    else if (name === 'action') {
      let action
      try { action = JSON.parse(data) }
      catch { throw new Error('收到的操作预览格式无效') }
      if (!action?.actionToken) throw new Error('收到的操作预览缺少操作标识')
      handlers.onAction?.(action)
    } else if (name === 'done') completed = true
  }

  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      let match
      while ((match = buffer.match(/\r?\n\r?\n|\r\r/))) {
        const idx = match.index
        dispatch(buffer.slice(0, idx))
        buffer = buffer.slice(idx + match[0].length)
      }
    }
    buffer += decoder.decode()
    if (buffer.trim()) dispatch(buffer)
    if (!completed) throw new Error('连接在收到完成事件前中断，可检查网络后重试')
  } catch (error) {
    await reader.cancel().catch(() => {})
    throw error
  } finally {
    reader.releaseLock()
  }
}
