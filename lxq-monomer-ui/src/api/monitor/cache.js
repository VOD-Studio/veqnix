import request from '@/utils/request'

// 查询 Redis 服务器信息（版本/内存/客户端/持久化状态等）
export function getInfo() {
  return request({
    url: '/system/monitor/cache/info',
    method: 'get'
  })
}

// 查询各 db 的 key 数量与平均 TTL
export function getKeysSize() {
  return request({
    url: '/system/monitor/cache/keys',
    method: 'get'
  })
}

// 查询缓存名称列表（系统在用的 Redis key 前缀）
export function getNames() {
  return request({
    url: '/system/monitor/cache/getNames',
    method: 'get'
  })
}

// 查询指定缓存名称下的 key 列表
export function getKeys(cacheName) {
  return request({
    url: '/system/monitor/cache/getKeys/' + encodeURIComponent(cacheName),
    method: 'get'
  })
}

// 查询缓存内容（值 + 过期时间）
export function getValue(cacheName, cacheKey) {
  return request({
    url: '/system/monitor/cache/getValue/' + encodeURIComponent(cacheName) + '/' + encodeURIComponent(cacheKey),
    method: 'get'
  })
}

// 清理指定缓存名称（前缀匹配的全部 key）
export function clearCacheName(cacheName) {
  return request({
    url: '/system/monitor/cache/clearCacheName/' + encodeURIComponent(cacheName),
    method: 'delete'
  })
}

// 清理指定单个 key
export function clearCacheKey(cacheKey) {
  return request({
    url: '/system/monitor/cache/clearCacheKey/' + encodeURIComponent(cacheKey),
    method: 'delete'
  })
}

// 清空全部缓存
export function clearAllCache() {
  return request({
    url: '/system/monitor/cache/clearAllCache',
    method: 'delete'
  })
}
