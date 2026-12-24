import request from '@/utils/request'

/** 各音乐平台连通性与统计 */
export function getMusicStatus() {
  return request({ url: '/api/music/admin/status', method: 'get' })
}

// ---- 站点歌单 ----
export function listSitePlaylists(query) {
  return request({ url: '/api/music/admin/playlists', method: 'get', params: query })
}

export function addSitePlaylist(data) {
  return request({ url: '/api/music/admin/playlists', method: 'post', data })
}

export function updateSitePlaylist(id, data) {
  return request({ url: `/api/music/admin/playlists/${id}`, method: 'put', data })
}

export function syncSitePlaylist(id) {
  return request({ url: `/api/music/admin/playlists/${id}/sync`, method: 'post' })
}

export function deleteSitePlaylists(ids) {
  return request({ url: `/api/music/admin/playlists/${ids}`, method: 'delete' })
}

// ---- 曲库检索 ----
export function searchLibrary(query) {
  return request({ url: '/api/music/admin/library/search', method: 'get', params: query })
}

export function previewLibraryPlaylist(playlistId) {
  return request({ url: `/api/music/admin/library/playlists/${playlistId}`, method: 'get' })
}

// ---- 平台账号绑定 ----
export function listMusicAccounts(query) {
  return request({ url: '/api/music/admin/accounts', method: 'get', params: query })
}

export function unbindMusicAccounts(ids) {
  return request({ url: `/api/music/admin/accounts/${ids}`, method: 'delete' })
}
