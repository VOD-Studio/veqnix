// 聊天图片外发队列的本地持久化（IndexedDB 存原始 blob）。
// 目的：上传或发送失败的图片在刷新/重开页面后仍保留在发送者视角，可一键重发。
// IndexedDB 不可用时静默降级为仅内存（当次会话内仍可重发）。

const DB_NAME = 'lxq-im'
const STORE_NAME = 'pendingImages'

let dbPromise = null

function openDb() {
  if (dbPromise) return dbPromise
  dbPromise = new Promise((resolve, reject) => {
    if (typeof indexedDB === 'undefined') {
      reject(new Error('IndexedDB 不可用'))
      return
    }
    const request = indexedDB.open(DB_NAME, 1)
    request.onupgradeneeded = () => {
      if (!request.result.objectStoreNames.contains(STORE_NAME)) {
        request.result.createObjectStore(STORE_NAME, { keyPath: 'clientMsgId' })
      }
    }
    request.onsuccess = () => resolve(request.result)
    request.onerror = () => reject(request.error)
  }).catch((error) => {
    dbPromise = null
    throw error
  })
  return dbPromise
}

async function withStore(mode, executor) {
  const db = await openDb()
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, mode)
    const request = executor(tx.objectStore(STORE_NAME))
    tx.oncomplete = () => resolve(request?.result)
    tx.onerror = () => reject(tx.error)
    tx.onabort = () => reject(tx.error)
  })
}

/** 记录结构：{ ownerId, clientMsgId, conversationId, receiverId, blob, url, sendTime, error } */
export async function savePendingImage(record) {
  try {
    await withStore('readwrite', (store) => store.put(record))
  } catch { /* 索引库不可用：仅内存降级 */ }
}

export async function deletePendingImage(clientMsgId, { strict = false } = {}) {
  try {
    await withStore('readwrite', (store) => store.delete(clientMsgId))
  } catch (error) {
    if (strict) throw error
  }
}

export async function loadPendingImage(clientMsgId) {
  try {
    return await withStore('readonly', (store) => store.get(clientMsgId))
  } catch {
    return null
  }
}

export async function listPendingImages() {
  try {
    return (await withStore('readonly', (store) => store.getAll())) || []
  } catch {
    return []
  }
}
