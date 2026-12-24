import { defineStore } from 'pinia'
import { computed, reactive, ref } from 'vue'

// 语音消息全站只有一路播放：同一时刻只出一条声，播完自动接下一条（与微信一致）。
const EARPIECE_KEY = 'lxq-chat-voice-earpiece:v1'
// 已听记录按账号隔离：换账号登录后，别人在这台设备上没听过的语音不应被标成已听。
const HEARD_PREFIX = 'lxq-chat-voice-heard:v1:'
const HEARD_LIMIT = 2000
const CHAIN_GAP_MS = 260
// 听筒回环在最后一次播放结束后再保留一会儿，连播和手动切换线路时不必重建。
const ROUTE_IDLE_MS = 2500
const GATHER_TIMEOUT_MS = 800
const ROUTE_TIMEOUT_MS = 2000
const SINK_TIMEOUT_MS = 1500

function readEarpiece() {
  try { return localStorage.getItem(EARPIECE_KEY) === '1' } catch { return false }
}

function parseTime(value) {
  const time = new Date(String(value || '').replace(' ', 'T')).getTime()
  return Number.isFinite(time) ? time : 0
}

function readHeard(accountId) {
  try {
    const data = JSON.parse(localStorage.getItem(HEARD_PREFIX + accountId) || 'null')
    if (data && Array.isArray(data.ids)) return { since: Number(data.since) || 0, ids: new Set(data.ids.map(String)) }
  } catch { /* 损坏的记录在下次标记已听时重建 */ }
  // 首次启用时把当前时间当作起点：此前收到的历史语音不再逐条标红点。
  return { since: Date.now(), ids: new Set() }
}

function sameOriginAsPage(url) {
  const page = globalThis.location
  try { return Boolean(page) && new URL(url, page.href).origin === page.origin } catch { return false }
}

/** 等 ICE 收集完或连接建立；超时/失败都拒绝，由调用方退回外放。 */
function waitFor(pc, done, timeout) {
  return new Promise((resolve, reject) => {
    const finish = (error) => {
      clearTimeout(timer)
      pc.removeEventListener('connectionstatechange', check)
      pc.removeEventListener('icegatheringstatechange', check)
      error ? reject(error) : resolve()
    }
    const check = () => {
      if (done()) finish()
      else if (pc.connectionState === 'failed') finish(new Error('failed'))
    }
    const timer = setTimeout(() => finish(new Error('timeout')), timeout)
    pc.addEventListener('connectionstatechange', check)
    pc.addEventListener('icegatheringstatechange', check)
    check()
  })
}

export const useVoicePlaybackStore = defineStore('voicePlayback', () => {
  /** 当前选中的语音（播放中或暂停待续播），值为气泡所在行的 key */
  const current = ref('')
  const playing = ref(false)
  const failed = reactive(new Set())
  const durations = reactive(new Map())
  /** 听筒播放：在长按菜单里切换并记住，默认外放 */
  const earpiece = ref(readEarpiece())
  const heard = reactive(new Map())
  const earpieceSupported = computed(() => typeof globalThis.RTCPeerConnection === 'function' &&
    typeof (globalThis.AudioContext || globalThis.webkitAudioContext) === 'function')

  let direct = null
  let routed = null
  let active = null
  let turn = 0
  let chainTimer = null
  let releaseTimer = null
  const probing = new Set()
  // 回环建不起来时本次页面内退回外放，用户再次手动选听筒时才重试。
  let routeBroken = false

  // ---- 输出线路：外放直接出声；听筒借助同页 WebRTC 回环——手机浏览器把远端音频当通话声音走听筒 ----
  let context = null
  let source = null
  let route = null
  let toSpeaker = false
  let toEarpiece = false

  function heardOf(accountId) {
    const account = String(accountId)
    let record = heard.get(account)
    if (!record) {
      heard.set(account, readHeard(account))
      record = heard.get(account)
    }
    return record
  }

  function markHeard(message, accountId) {
    if (!message?.msgId || !accountId) return
    const record = heardOf(accountId)
    const id = String(message.msgId)
    if (record.ids.has(id)) return
    record.ids.add(id)
    for (const oldest of record.ids) {
      if (record.ids.size <= HEARD_LIMIT) break
      record.ids.delete(oldest)
    }
    try {
      localStorage.setItem(HEARD_PREFIX + accountId, JSON.stringify({ since: record.since, ids: [...record.ids] }))
    } catch { /* 存储不可用时仅本次页面内有效 */ }
  }

  /** 收到的语音还没放过：气泡角标红点（本人发的不标） */
  function isUnheard(message, accountId) {
    if (!message?.msgId || !accountId) return false
    const record = heardOf(accountId)
    if (!(parseTime(message.sendTime) >= record.since)) return false
    return !record.ids.has(String(message.msgId))
  }

  function onEnded(element) {
    if (active?.element !== element) return
    playing.value = false
    const next = active.next?.()
    if (next) {
      // 留一点间隔：听筒回环有少量缓冲，立刻切下一条会吃掉上一条结尾。
      chainTimer = setTimeout(() => {
        chainTimer = null
        start(next)
      }, CHAIN_GAP_MS)
      return
    }
    active = null
    current.value = ''
    if (route) releaseTimer = setTimeout(releaseRoute, ROUTE_IDLE_MS)
  }

  function onError(element) {
    if (active?.element !== element) return
    failed.add(active.key)
    active = null
    current.value = ''
    playing.value = false
    if (route) releaseTimer = setTimeout(releaseRoute, ROUTE_IDLE_MS)
  }

  function makePlayer() {
    const element = new Audio()
    element.preload = 'auto'
    element.addEventListener('ended', () => onEnded(element))
    element.addEventListener('error', () => onError(element))
    element.addEventListener('loadedmetadata', () => {
      if (active?.element === element) durations.set(active.key, Number.isFinite(element.duration) ? element.duration : 0)
    })
    return element
  }

  function openRoute() {
    const send = new RTCPeerConnection({ iceServers: [] })
    const receive = new RTCPeerConnection({ iceServers: [] })
    const sink = new Audio()
    const close = () => {
      send.close()
      receive.close()
      sink.srcObject = null
    }
    // 远端流必须真的开始出声：被自动播放策略拦下就不算线路可用。
    let sinkStarted
    const sinkReady = new Promise((resolve, reject) => { sinkStarted = { resolve, reject } })
    receive.ontrack = (event) => {
      sink.srcObject = event.streams[0] || new MediaStream([event.track])
      sink.play().then(sinkStarted.resolve, sinkStarted.reject)
    }
    const input = context.createMediaStreamDestination()
    input.stream.getAudioTracks().forEach((track) => send.addTrack(track, input.stream))
    return (async () => {
      // 同页自发自收，无需信令通道：等 ICE 收集完再整体交换描述。
      await receive.setLocalDescription(await receive.createOffer({ offerToReceiveAudio: true }))
      await waitFor(receive, () => receive.iceGatheringState === 'complete', GATHER_TIMEOUT_MS)
      await send.setRemoteDescription(receive.localDescription)
      await send.setLocalDescription(await send.createAnswer())
      await waitFor(send, () => send.iceGatheringState === 'complete', GATHER_TIMEOUT_MS)
      await receive.setRemoteDescription(send.localDescription)
      await waitFor(receive, () => ['connected', 'completed'].includes(receive.connectionState), ROUTE_TIMEOUT_MS)
      await Promise.race([sinkReady, new Promise((_, reject) => setTimeout(() => reject(new Error('sink timeout')), SINK_TIMEOUT_MS))])
      return { input, close }
    })().catch((error) => {
      close()
      throw error
    })
  }

  function releaseRoute() {
    clearTimeout(releaseTimer)
    const closing = route
    if (!closing) return
    route = null
    if (toEarpiece) {
      try { source.disconnect(closing.input) } catch { /* 节点已断开 */ }
      toEarpiece = false
    }
    closing.close()
  }

  async function useSpeakerRoute() {
    releaseRoute()
    if (!context) return
    if (context.state === 'suspended') context.resume().catch(() => {})
    if (!toSpeaker) {
      source.connect(context.destination)
      toSpeaker = true
    }
  }

  async function useEarpieceRoute() {
    if (!context) {
      const AudioContext = globalThis.AudioContext || globalThis.webkitAudioContext
      context = new AudioContext({ latencyHint: 'interactive' })
      // 媒体元素接入音频图后不再直接出声，之后一律经此图选择线路。
      source = context.createMediaElementSource(routed)
    }
    if (context.state === 'suspended') context.resume().catch(() => {})
    if (toSpeaker) {
      try { source.disconnect(context.destination) } catch { /* 节点已断开 */ }
      toSpeaker = false
    }
    if (!route) route = await openRoute()
    if (!toEarpiece) {
      source.connect(route.input)
      toEarpiece = true
    }
  }

  function pauseElement(element) {
    if (element && !element.paused) element.pause()
  }

  /** 没带时长的语音（跨站媒体项）先读一次元数据，气泡才能显示秒数。 */
  function probe(key, url) {
    if (!url || durations.has(key) || probing.has(key)) return
    probing.add(key)
    const element = new Audio()
    element.preload = 'metadata'
    const done = (duration) => {
      probing.delete(key)
      if (Number.isFinite(duration) && duration > 0) durations.set(key, duration)
      element.removeAttribute('src')
      element.load()
    }
    element.addEventListener('loadedmetadata', () => done(element.duration))
    element.addEventListener('error', () => done(NaN))
    element.src = url
  }

  async function start(entry) {
    const sequence = ++turn
    clearTimeout(chainTimer)
    clearTimeout(releaseTimer)
    const sameOrigin = sameOriginAsPage(entry.url)
    const wantEarpiece = earpiece.value && !routeBroken && sameOrigin && earpieceSupported.value
    direct ??= makePlayer()
    if (!routed && (wantEarpiece || (sameOrigin && context))) routed = makePlayer()
    // 跨站媒体进音频图会被 CORS 静音，只能直接播放。
    const element = wantEarpiece || (sameOrigin && routed) ? routed : direct
    const resuming = active?.element === element && active.key === entry.key && element.src === entry.url
    if (active?.element !== element) pauseElement(active?.element)
    if (!resuming) {
      pauseElement(element)
      element.src = entry.url
    }
    active = { ...entry, element }
    current.value = entry.key
    failed.delete(entry.key)
    markHeard(entry.message, entry.accountId)
    let degraded = false
    if (element === routed) {
      if (wantEarpiece) {
        try {
          await useEarpieceRoute()
        } catch {
          // 听筒回环没建起来：本次页面内退回外放，不阻断收听。
          routeBroken = true
          degraded = true
          releaseRoute()
          await useSpeakerRoute()
        }
      } else {
        await useSpeakerRoute()
      }
      if (sequence !== turn) return { degraded }
    }
    try {
      await element.play()
    } catch (error) {
      if (sequence !== turn) return { degraded }
      playing.value = false
      // 被新的播放或暂停打断不算失败。
      if (error?.name !== 'AbortError') failed.add(entry.key)
      return { degraded }
    }
    if (sequence !== turn) return { degraded }
    playing.value = true
    return { degraded }
  }

  /** 点气泡：没在放就播（暂停过的从原位置续播），正在放则暂停。 */
  function toggle(entry) {
    if (current.value === entry.key && active) {
      if (playing.value) {
        pause()
        return Promise.resolve({ degraded: false })
      }
    }
    return start(entry)
  }

  /** 暂停但保留位置，再点可续播。 */
  function pause() {
    ++turn
    clearTimeout(chainTimer)
    chainTimer = null
    pauseElement(active?.element)
    playing.value = false
  }

  /** 停止并清空选中项：开始录音、切换会话时调用。 */
  function stop() {
    pause()
    if (active) {
      active = null
      current.value = ''
    }
    if (route) releaseTimer = setTimeout(releaseRoute, ROUTE_IDLE_MS)
  }

  async function setEarpiece(on) {
    earpiece.value = Boolean(on)
    routeBroken = false
    try { localStorage.setItem(EARPIECE_KEY, earpiece.value ? '1' : '0') } catch { /* 存储不可用时仅本次页面内有效 */ }
    if (!earpiece.value) releaseRoute()
    // 正在播放的那条从头按新线路重放；暂停中的只影响之后的新播放。
    const entry = active
    if (!playing.value || !entry) return { degraded: false }
    pauseElement(entry.element)
    active = null
    current.value = ''
    return start(entry)
  }

  return {
    current, playing, failed, durations, earpiece, earpieceSupported,
    isUnheard, toggle, pause, stop, probe, setEarpiece
  }
})
