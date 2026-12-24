/**
 * AI 对话 SSE 协议解析（门户 AiAssistant 与后台 ai/chat 共用；后端 AiChatService 事件协议）：
 *   message   → 文本增量（多行 data 用 \n 拼接）
 *   session   → JSON { sessionId, sessionName }（新会话首帧）
 *   status    → 思考/执行步骤文本
 *   reasoning → 深度思考增量（reasoning_content / <think> 块剥离结果，进思考框不进正文气泡）
 *   action    → JSON AgentActionView（两阶段确认卡片）
 *   done      → JSON { tokenUsage }
 *   error     → 错误文本
 * 注意：POST + fetch getReader（EventSource 不支持 POST/自定义头）；\r\n 归一化由本模块负责。
 */

/** 解析单个 SSE 事件块（不含空行分隔符）→ { event, data } */
export function parseSseEvent(raw) {
  let name = 'message'
  const dataLines = []
  String(raw).replace(/\r\n/g, '\n').split('\n').forEach((line) => {
    if (line.startsWith('event:')) name = line.slice(6).trim()
    else if (line.startsWith('data:')) dataLines.push(line.slice(5).replace(/^ /, ''))
  })
  return { event: name, data: dataLines.join('\n') }
}

/**
 * 消费 fetch Response.body 的 reader，按空行分帧派发到 handlers：
 * { onSession, onStatus, onReasoning, onMessage, onAction, onDone, onStreamError }
 * resp 须已通过 ok/body 校验；流自然结束时残留尾部块也会派发。
 */
export async function readSseStream(resp, handlers = {}) {
  const reader = resp.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  const dispatch = (raw) => {
    const { event: name, data } = parseSseEvent(raw)
    if (name === 'message') handlers.onMessage?.(data)
    else if (name === 'session') {
      try { handlers.onSession?.(JSON.parse(data)) }
      catch { handlers.onSession?.({ sessionId: Number(data) || null, sessionName: '' }) }
    } else if (name === 'status') handlers.onStatus?.(data)
    else if (name === 'reasoning') handlers.onReasoning?.(data)
    else if (name === 'action') {
      try { handlers.onAction?.(JSON.parse(data)) }
      catch { handlers.onStreamError?.('收到的操作预览格式无效') }
    } else if (name === 'done') {
      try { handlers.onDone?.(JSON.parse(data)) } catch { handlers.onDone?.({}) }
    } else if (name === 'error') handlers.onStreamError?.(data)
  }

  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true }).replace(/\r\n/g, '\n')
    let match
    while ((match = buffer.match(/\n\n/))) {
      const idx = match.index
      dispatch(buffer.slice(0, idx))
      buffer = buffer.slice(idx + match[0].length)
    }
  }
  buffer += decoder.decode()
  if (buffer.trim()) dispatch(buffer)
}
