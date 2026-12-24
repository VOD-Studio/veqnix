import { computed, onActivated, onDeactivated, onScopeDispose, ref, shallowRef, watch } from 'vue'

const accounts = new Map()
const ACTIVE_POLL_MS = 800
const IDLE_POLL_MS = 5000

function getAccount(userId) {
  if (userId == null || userId === '') return null
  const id = String(userId)
  if (!accounts.has(id)) {
    accounts.set(id, {
      prefix: `lxq:ai:generation:${id}:`, state: new Map(), reads: new Map(),
      fullReadAt: new Map(), outbox: new Map(), writes: new Map(), listeners: new Set(), recent: null
    })
  }
  return accounts.get(id)
}

function readStorage(key, fallback) {
  try {
    const value = window.localStorage.getItem(key)
    return value === null ? null : JSON.parse(value)
  } catch {
    return fallback
  }
}

function writeStorage(key, value) {
  try {
    if (value === null) window.localStorage.removeItem(key)
    else window.localStorage.setItem(key, JSON.stringify(value))
    return true
  } catch {
    return false
  }
}

function setRecent(account, sessionId) {
  account.recent = sessionId
  writeStorage(`${account.prefix}recent`, sessionId)
}

function outboxKey(account, requestId) {
  return `${account.prefix}pending:${requestId}`
}

function readOutbox(account) {
  const entries = new Map(account.outbox)
  const prefix = outboxKey(account, '')
  try {
    const storage = window.localStorage
    for (let index = 0; index < storage.length; index += 1) {
      const key = storage.key(index)
      if (!key?.startsWith(prefix)) continue
      const entry = readStorage(key, null)
      const requestId = entry?.payload?.clientRequestId
      if (requestId && key === outboxKey(account, requestId)) entries.set(requestId, entry)
    }
  } catch { /* storage may be unavailable for this browser session */ }
  return [...entries.values()].sort((a, b) => b.createdAt - a.createdAt)
}

function storePending(account, entry) {
  const requestId = entry.payload.clientRequestId
  if (!writeStorage(outboxKey(account, requestId), entry)) account.outbox.set(requestId, entry)
}

function removePending(account, requestId) {
  account.outbox.delete(requestId)
  writeStorage(outboxKey(account, requestId), null)
}

function rememberJob(account, job) {
  const { conversationId, messageId, jobId, clientRequestId, version } = job
  writeStorage(`${account.prefix}job:${conversationId}`, { conversationId, messageId, jobId, clientRequestId, version })
  for (const listener of account.listeners) listener(conversationId)
}

function makeRequestId() {
  // getRandomValues also works on HTTP LAN origins.
  const random = globalThis.crypto.getRandomValues(new Uint8Array(16))
  return Array.from(random, (byte) => byte.toString(16).padStart(2, '0')).join('')
}

function isActive(job) {
  return job.status === 'pending' || job.status === 'streaming'
}

function sessionKey(id) {
  return id == null ? null : String(id)
}

async function readActiveGeneration(api, snapshot, sessionId) {
  const active = snapshot?.generations?.find(isActive)
  if (!active) return null
  try {
    const detail = await api.get(active.jobId)
    if (!detail || !isActive(detail) || sessionKey(detail.conversationId) !== sessionId ||
        detail.jobId !== active.jobId || detail.actionToken !== active.actionToken ||
        sessionKey(detail.message?.id) !== sessionKey(active.messageId)) return null
    const { message, ...job } = detail
    // 仅替换正在生成的答复，已加载的历史和确认卡由完整快照更新。
    return {
      ...snapshot,
      messages: snapshot.messages.map((item) => sessionKey(item.id) === sessionKey(message.id) ? message : item),
      generations: snapshot.generations.map((item) => item === active ? job : item),
    }
  } catch {
    return null
  }
}

function readState(account, api, id, { force, poll }) {
  const running = account.reads.get(id)
  if (running && !force) return running
  const request = Promise.resolve().then(async () => {
    const canReadActive = poll && Date.now() - (account.fullReadAt.get(id) ?? 0) < IDLE_POLL_MS
    const active = canReadActive ? await readActiveGeneration(api, account.state.get(id), id) : null
    return active ? { state: active, full: false } : { state: await api.state(id), full: true }
  }).then(({ state, full }) => {
    const latest = account.reads.get(id)
    if (latest !== request) return latest || account.state.get(id)
    if (full) account.fullReadAt.set(id, Date.now())
    account.state.set(id, state)
    return state
  }).finally(() => {
    if (account.reads.get(id) === request) account.reads.delete(id)
  })
  account.reads.set(id, request)
  return request
}

function confirmRequest(account, api, entry, probe, isSameAccount) {
  const { clientRequestId } = entry.payload
  const running = account.writes.get(clientRequestId)
  if (running) return running
  const request = Promise.resolve().then(async () => {
    try {
      if (!isSameAccount()) return null
      let job = probe ? await api.byRequest(clientRequestId) : null
      if (!job && probe && !account.outbox.has(clientRequestId) &&
          !readStorage(outboxKey(account, clientRequestId), null)) return null
      if (!isSameAccount()) return null
      if (!job) job = await api.create(entry.payload)
      if (!job?.jobId) throw new Error('尚未收到发送结果，将自动恢复。')
      rememberJob(account, job)
      removePending(account, clientRequestId)
      return job
    } catch (error) {
      if (error.generationRejected) removePending(account, clientRequestId)
      throw error
    } finally {
      account.writes.delete(clientRequestId)
    }
  })
  account.writes.set(clientRequestId, request)
  return request
}

export function useAiGeneration({ api, userId, onState, onAccepted, onError }) {
  const state = shallowRef(null)
  const acceptedJob = shallowRef(null)
  const submitting = ref(false)
  const currentJob = computed(() => state.value?.generations?.find(isActive) || acceptedJob.value)
  const recoverable = new Map()
  let selection = { account: getAccount(userId()), id: null }
  let timer
  let ticking = false
  let wakeRequested = false
  let fullPollRequested = false
  let paused = false
  let disposed = false
  let deferredAccepted

  function isCurrent(context) {
    return selection === context && context.account === getAccount(userId())
  }

  function isVisible(context) {
    return !disposed && !paused && isCurrent(context)
  }

  function applyState(context, result) {
    if (!isVisible(context) || !result || state.value === result) return
    state.value = result
    if (result.generations?.some((job) => job.jobId === acceptedJob.value?.jobId)) acceptedJob.value = null
    onState?.(result)
  }

  async function refresh(context, { report = false, force = false, poll = false } = {}) {
    const { account, id } = context
    if (!account || !id || !isVisible(context)) return null
    try {
      const result = await readState(account, api, id, { force, poll })
      applyState(context, result)
      return isVisible(context) ? (result || null) : null
    } catch (error) {
      if (report && isVisible(context)) onError?.(error)
      return null
    }
  }

  function onLocalJob(conversationId) {
    if (selection.id === sessionKey(conversationId)) wakeSnapshot()
  }

  function setSelection(sessionId) {
    selection.account?.listeners.delete(onLocalJob)
    selection = { account: getAccount(userId()), id: sessionKey(sessionId) }
    selection.account?.listeners.add(onLocalJob)
    state.value = null
    acceptedJob.value = null
    deferredAccepted = null
    return selection
  }

  async function select(sessionId) {
    const context = setSelection(sessionId)
    if (context.account) setRecent(context.account, sessionId)
    const result = await refresh(context, { report: true, force: true })
    schedule()
    return result
  }

  async function accept(context, job, payload) {
    if (!isCurrent(context)) return
    setRecent(context.account, job.conversationId)
    if (disposed) return
    if (paused) {
      deferredAccepted = { context, job, payload }
      return
    }
    onAccepted?.(job, payload)
    const next = setSelection(job.conversationId)
    if (isActive(job)) acceptedJob.value = job
    await refresh(next, { report: true, force: true })
  }

  async function settle(id, pending, { probe = true, report = false } = {}) {
    const { context, entry, adopt } = pending
    try {
      const isSameAccount = () => context.account === getAccount(userId())
      const job = await confirmRequest(context.account, api, entry, probe, isSameAccount)
      if (recoverable.get(id) !== pending) return job
      recoverable.delete(id)
      if (job && adopt) await accept(context, job, entry.payload)
      return job
    } catch (error) {
      if (error.generationRejected && recoverable.get(id) === pending) recoverable.delete(id)
      if (report && isVisible(context)) onError?.(error)
      return null
    }
  }

  function schedule(delay = currentJob.value ? ACTIVE_POLL_MS : IDLE_POLL_MS) {
    clearTimeout(timer)
    if (disposed || paused || (!selection.id && !recoverable.size)) return
    timer = setTimeout(tick, delay)
  }

  async function tick() {
    if (ticking) {
      wakeRequested = true
      return
    }
    if (disposed || paused) return
    ticking = true
    try {
      if (window.navigator.onLine === false) return
      const pending = [...recoverable].filter(([, item]) => item.context.account === selection.account)
      const poll = !fullPollRequested
      fullPollRequested = false
      await Promise.all([refresh(selection, { poll }), ...pending.map(([id, item]) => settle(id, item))])
    } finally {
      ticking = false
      const delay = wakeRequested ? 0 : undefined
      wakeRequested = false
      schedule(delay)
    }
  }

  async function submit({ sessionId, question, datasource, attachments }) {
    const context = selection
    if (!context.account || !isVisible(context) || submitting.value || currentJob.value ||
        context.id !== sessionKey(sessionId)) return null
    const payload = { sessionId, question, datasource, attachments: attachments?.map((item) => ({ ...item })) }
    const previous = readOutbox(context.account).find(({ payload: saved }) =>
      sessionKey(saved.sessionId) === context.id && (context.id !== null || recoverable.has(saved.clientRequestId)))
    const entry = previous || { payload: { ...payload, clientRequestId: makeRequestId() }, createdAt: Date.now() }
    const id = entry.payload.clientRequestId
    const sameQuestion = !previous || (entry.payload.question === question && entry.payload.datasource === datasource &&
      JSON.stringify(entry.payload.attachments) === JSON.stringify(payload.attachments))
    const pending = { context, entry, adopt: true }
    submitting.value = true
    try {
      if (!previous) storePending(context.account, entry)
      recoverable.set(id, pending)
      const job = await settle(id, pending, { probe: Boolean(previous), report: true })
      return sameQuestion ? job : null
    } finally {
      submitting.value = false
      schedule()
    }
  }

  async function restore(preferredSessionId = undefined) {
    const account = getAccount(userId())
    if (!account || disposed) return null
    const preferred = preferredSessionId ?? readStorage(`${account.prefix}recent`, account.recent)
    const outbox = readOutbox(account)
    const primary = preferredSessionId == null ? outbox[0] : null
    const context = setSelection(preferred)
    for (const entry of outbox) {
      recoverable.set(entry.payload.clientRequestId, { context, entry, adopt: entry === primary })
    }
    if (primary && window.navigator.onLine !== false) {
      const id = primary.payload.clientRequestId
      const job = await settle(id, recoverable.get(id), { report: true })
      if (job || !isCurrent(context)) {
        schedule(0)
        return job?.conversationId ?? null
      }
    }
    if (!isCurrent(context)) return null
    setRecent(account, preferred)
    await refresh(context, { report: true, force: true })
    schedule(0)
    return isCurrent(context) ? preferred : null
  }

  async function changeJob(jobId, action) {
    const context = selection
    if (!jobId || !isVisible(context) || !context.account) return null
    try {
      const job = await action(jobId)
      if (job?.jobId) rememberJob(context.account, job)
      await refresh(context, { force: true })
      return job
    } catch (error) {
      if (isVisible(context)) onError?.(error)
      await refresh(context, { force: true })
      return null
    } finally {
      schedule()
    }
  }

  function onStorage(event) {
    if (selection.account && (event.key === null || event.key.startsWith(selection.account.prefix))) wakeSnapshot()
  }

  function wakeSnapshot() {
    fullPollRequested = true
    schedule(0)
  }

  const onOnline = wakeSnapshot
  window.addEventListener('storage', onStorage)
  window.addEventListener('online', onOnline)
  watch(userId, () => {
    recoverable.clear()
    setSelection(null)
    schedule()
  }, { flush: 'sync' })
  onDeactivated(() => {
    paused = true
    clearTimeout(timer)
  })
  onActivated(() => {
    if (!paused) return
    paused = false
    if (deferredAccepted) {
      const { context, job, payload } = deferredAccepted
      accept(context, job, payload)
    }
    wakeSnapshot()
  })
  onScopeDispose(() => {
    disposed = true
    clearTimeout(timer)
    selection.account?.listeners.delete(onLocalJob)
    window.removeEventListener('storage', onStorage)
    window.removeEventListener('online', onOnline)
  })

  return {
    currentJob, submitting, select, submit, restore,
    stop: (jobId) => changeJob(jobId, api.cancel),
    retry: (jobId, version) => changeJob(jobId, (id) => api.retry(id, version))
  }
}
