import request from '@/utils/request'

// 查询全部帖子（后台管理；includeDeleted=true 含已删除，userId/kw 可选过滤）
export function listPost(query) {
  return request({ url: '/forum/admin/posts', method: 'get', params: query })
}

// 修改任意帖子（标题/正文/附件全量替换）
export function updatePost(postId, data) {
  return request({ url: '/forum/admin/posts/' + postId, method: 'put', data })
}

// 删除任意帖子（逻辑删除）
export function deletePost(postId) {
  return request({ url: '/forum/admin/posts/' + postId, method: 'delete' })
}

// 帖子详情（含已删帖与被删作者）
export function getPost(postId) {
  return request({ url: '/forum/admin/posts/' + postId, method: 'get' })
}

export function getEditablePost(postId) {
  return request({ url: `/forum/admin/posts/${postId}/edit`, method: 'get' })
}

// 帖子评论分页（两层结构，按楼层升序）
export function listPostComments(postId, query) {
  return request({ url: `/forum/admin/posts/${postId}/comments`, method: 'get', params: query })
}
