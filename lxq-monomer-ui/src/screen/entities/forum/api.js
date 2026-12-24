import { anonApi, authApi } from '@/screen/shared/api/request'

// ========== 浏览（匿名，后端 security.ignore.whites 白名单 /forum/browse/**） ==========

/** 分页浏览帖子（kw/userId 可选，按创建时间倒序） → ForumPageResult<ForumPostVO> */
export const fetchForumPosts = (params, signal) => anonApi.get('/forum/browse/posts', { params, signal })

/** 游客可读的热门帖子，按评论数倒序，最多十条。 */
export const fetchHotForumPosts = (signal) => anonApi.get('/forum/browse/hot-posts', { signal })

/** 帖子详情（含作者昵称/头像、附件列表） → ForumPostVO */
export const fetchForumPost = (postId) => anonApi.get(`/forum/browse/posts/${postId}`)

/** 帖子评论分页（按楼层升序） → ForumPageResult<ForumCommentVO> */
export const fetchForumComments = (postId, params) =>
  anonApi.get(`/forum/browse/posts/${postId}/comments`, { params })

// ========== 写操作（需登录，POST/DELETE 走鉴权链） ==========

/** 发帖：{ title, content, attachments: [{kind, url, size, name}] } → ForumPostVO */
export const createForumPost = (payload) => authApi.post('/forum/posts', payload)

/** 编辑自己的帖子（标题/正文/附件全量替换） → ForumPostVO */
export const updateForumPost = (postId, payload) => authApi.put(`/forum/posts/${postId}`, payload)

/** 删除自己的帖子 */
export const deleteForumPost = (postId) => authApi.delete(`/forum/posts/${postId}`)

/** 我的帖子分页 */
export const fetchMyForumPosts = (params, signal) => authApi.get('/forum/posts/mine', { params, signal })

/** 发评论：{ content, attachments, replyToCommentId? } → ForumCommentVO */
export const createForumComment = (postId, payload) =>
  authApi.post(`/forum/posts/${postId}/comments`, payload)

/** 删除评论（评论作者本人，或帖子作者删帖下任意评论） */
export const deleteForumComment = (postId, commentId) =>
  authApi.delete(`/forum/posts/${postId}/comments/${commentId}`)

/**
 * 上传帖子/评论图片与视频（复用平台文件服务 /file/upload，需 JWT）。
 * 返回 { name, url }，url 为 /statics/yyyy/MM/dd/xxx.ext 相对路径，入库原样保存。
 * onUploadProgress 用于视频等大文件的进度回调。
 */
export const uploadForumFile = (file, onUploadProgress) => {
  const formData = new FormData()
  formData.append('file', file)
  return authApi.post('/file/upload', formData, { timeout: 300000, onUploadProgress })
}
