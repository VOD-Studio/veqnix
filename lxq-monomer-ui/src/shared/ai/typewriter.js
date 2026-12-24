/**
 * 后台 AI 回答打字机状态机：
 * - 30ms 节拍匀速释放缓冲，约 60 字/秒；积压越大每帧释放越多（分档提速），
 *   吸收 Kimi 端点整段一次性返回的突发，避免长时间无输出后内容一次性蹦出；
 * - ```echarts 图表 JSON 期间瞬时并入（fastForwardChart）：围栏闭合即挂载图表、
 *   后续文本继续正常流式；
 * - end() 后队列排空回调 onDrained（供收尾 finalize）；flush() 立即排空（卸载防泄漏）。
 */
export function createTypewriter({ initialContent = '', intervalMs = 30, onRender, onDrained }) {
  let content = initialContent
  let buffer = ''
  let ended = false
  let ticker = null
  let drainedFired = false

  const fireDrained = () => {
    if (!drainedFired) {
      drainedFired = true
      onDrained?.()
    }
  }

  /** 已渲染内容正处于未闭合 echarts 块内（或正跨入块开头）时，把缓冲区中直到闭合围栏（含）的部分瞬间并入 */
  function fastForwardChart() {
    const b = buffer
    if (!b) return
    const open = content.lastIndexOf('```echarts')
    const insideBlock = open !== -1 && content.indexOf('```', open + 10) === -1
    const atFenceHead = b.startsWith('\n```echarts') || b.startsWith('```echarts')
    if (insideBlock || atFenceHead || endsWithPartialFence(content)) {
      const closeIdx = b.indexOf('```')
      const take = closeIdx === -1 ? b.length : Math.min(closeIdx + 3, b.length)
      content += b.slice(0, take)
      buffer = b.slice(take)
    }
  }

  /** 内容末尾是否是尚未打完的 ```echarts 围栏开头（含消息开头直接是图表的情形） */
  function endsWithPartialFence(c) {
    if (c.length <= 10 && c.includes('`') && '```echarts'.startsWith(c)) return true
    const fence = '\n```echarts'
    for (let k = 4; k <= 10; k++) {
      if (c.length >= k && c.endsWith(fence.slice(0, k))) return true
    }
    return false
  }

  function start() {
    if (ticker) return
    ticker = setInterval(() => {
      if (buffer.length) {
        fastForwardChart()
        if (buffer.length) {
          // 基准 2 字/30ms ≈ 66 字/秒；积压过大时分档提速消化，避免无限滞后
          const len = buffer.length
          const n = len > 800 ? 14 : len > 400 ? 8 : len > 200 ? 4 : 2
          content += buffer.slice(0, n)
          buffer = buffer.slice(n)
        }
        onRender?.(content)
      } else if (ended) {
        clearInterval(ticker)
        ticker = null
        fireDrained()
      }
    }, intervalMs)
  }

  return {
    /** 追加一片上游输出（空片忽略） */
    push(chunk) {
      if (chunk) {
        buffer += chunk
        start()
      }
    },
    /** 上游流结束：队列排空后触发 onDrained（从未启动过节拍则立即触发） */
    end() {
      ended = true
      if (!ticker && !buffer.length) fireDrained()
    },
    /** 立即排空剩余内容并停表（组件卸载/强制收尾用） */
    flush() {
      if (buffer.length) {
        content += buffer
        buffer = ''
        onRender?.(content)
      }
      if (ticker) {
        clearInterval(ticker)
        ticker = null
      }
      ended = true
      fireDrained()
    },
    get content() {
      return content
    },
    get idle() {
      return ticker === null && !buffer.length
    }
  }
}
