import request from '@/utils/request'

const BASE = '/ai/knowledge/admin'

/** 文档列表（分页，TableDataInfo：rows/total） */
export function listKbDocuments(query) {
  return request({ url: `${BASE}/documents`, method: 'get', params: query })
}

export function getKbDocument(id) {
  return request({ url: `${BASE}/documents/${id}`, method: 'get', includeBusinessErrorCode: true })
}

/** 知识库概况：文档/块数量、向量缓存、向量模型状态、需重新向量化的文档数 */
export function getKbStats() {
  return request({ url: `${BASE}/stats`, method: 'get' })
}

/** 检索测试：返回 { mode, hits } */
export function searchKb(query, topK = 6) {
  return request({ url: `${BASE}/search`, method: 'get', params: { query, topK }, includeBusinessErrorCode: true })
}

/** 分片策略目录：{ strategies: [{code,label,description,usesOverlap,usesHeadingLevel,usesSeparator,defaults}], minSize, maxSize, maxOverlap } */
export function getChunkStrategies() {
  return request({ url: `${BASE}/chunk-strategies`, method: 'get' })
}

/** 分片预览：不入库，按选定策略对已上传文件试切；data 可带 full=true（全屏工作台取数：全部分片 + 原文 text）；返回 { totalChunks, avgChars, maxChars, imageCount, items, text?, textTruncated? } */
export function previewChunks(data) {
  return request({ url: `${BASE}/chunk-preview`, method: 'post', data, timeout: 120000 })
}

/** 全屏工作台左栏：按需重新解析源文件返回原文 { text, charCount, truncated } */
export function getKbDocumentText(id) {
  return request({ url: `${BASE}/documents/${id}/text`, method: 'get', timeout: 120000 })
}

/** 登记已上传到文件服务的文件并触发异步索引；data 可带 chunk（分片策略与参数）与 chunks（全屏工作台编辑后的分片，按其整体落库） */
export function addKbDocument(data) {
  return request({ url: `${BASE}/documents`, method: 'post', data })
}

/** 改标题；返回 data 非空时是提示（有人工修改的分片所以没有自动重新分片） */
export function renameKbDocument(id, title) {
  return request({ url: `${BASE}/documents/${id}/title`, method: 'put', data: { title } })
}

export function setKbDocumentEnabled(id, enabled) {
  return request({ url: `${BASE}/documents/${id}/enabled/${enabled}`, method: 'put' })
}

/** 重新分片（可更换策略）：会覆盖全部分片，含人工修改的需 force=true */
export function rechunkKbDocument(id, data) {
  return request({ url: `${BASE}/documents/${id}/rechunk`, method: 'post', data })
}

/** 沿用当前策略重新分片（失败重试） */
export function rebuildKbDocument(id, force = false) {
  return request({ url: `${BASE}/documents/${id}/rebuild`, method: 'post', params: { force } })
}

/** 重新向量化：保留分片文本，只按当前向量模型重算向量 */
export function reembedKbDocument(id) {
  return request({ url: `${BASE}/documents/${id}/reembed`, method: 'post' })
}

/** 全量重新向量化（换向量模型/维度后），返回已提交个数 */
export function rebuildAllKbDocuments() {
  return request({ url: `${BASE}/rebuild-all`, method: 'post' })
}

export function deleteKbDocument(id) {
  return request({ url: `${BASE}/documents/${id}`, method: 'delete' })
}

// ---- 分片 ----

/** 某文档的分片分页（TableDataInfo） */
export function listKbChunks(documentId, query) {
  return request({ url: `${BASE}/documents/${documentId}/chunks`, method: 'get', params: query })
}

/** 在文档末尾追加一个分片；返回 data: { chunkId, vectorized, warning } */
export function addKbChunk(documentId, content) {
  return request({ url: `${BASE}/documents/${documentId}/chunks`, method: 'post', data: { content } })
}

/** 修改分片内容（会重新生成这一块的向量）；返回 data: { chunkId, vectorized, warning } */
export function updateKbChunk(chunkId, content) {
  return request({ url: `${BASE}/chunks/${chunkId}`, method: 'put', data: { content } })
}

export function setKbChunkEnabled(chunkId, enabled) {
  return request({ url: `${BASE}/chunks/${chunkId}/enabled/${enabled}`, method: 'put' })
}

export function deleteKbChunk(chunkId) {
  return request({ url: `${BASE}/chunks/${chunkId}`, method: 'delete' })
}
