// 论坛输入框的"缓冲区"（与 IM 聊天输入框同款做法）：
// 选图 → objectURL 暂存 + 本地预览 + 可删，
// 提交时才逐张上传 /file/upload 换取 /statics/... 相对地址组装 attachments。
// 编辑已有内容时，已上传过的附件经 seedExisting 进缓冲区（带 url，提交时原样保留、不重传）。
import { computed, ref } from 'vue'
import { resolveMediaUrl } from '@/screen/entities/forum/media'

const IMAGE_TYPES = /^image\/(png|jpe?g|gif|webp)$/i
const VIDEO_TYPES = /^video\/(mp4|webm)$/i
/** 与后端 ForumAttachmentValidator 上限一致 */
export const IMAGE_MAX_BYTES = 10 * 1024 * 1024
export const VIDEO_MAX_BYTES = 50 * 1024 * 1024

/**
 * 暂存媒体缓冲区。
 * @param {Object} options
 * @param {number} options.maxImages 图片张数上限（发帖 9 / 评论 3，与后端一致）
 * @param {boolean} options.allowVideo 是否允许视频（仅发帖）
 * @param {(error: Error) => void} options.onError 校验失败的提示回调
 */
export function useStagedMedia({ maxImages = 9, allowVideo = false, onError } = {}) {
  /** 暂存项：{ id, kind, file(本地文件，seed 项为 null), url(已上传地址，本地项为空), preview, progress } */
  const staged = ref([])
  const imageCount = computed(() => staged.value.filter((item) => item.kind === 'image').length)
  const videoItem = computed(() => staged.value.find((item) => item.kind === 'video') || null)

  function push(kind, file) {
    staged.value.push({
      id: `stage-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      kind,
      file,
      url: '',
      preview: kind === 'image' ? URL.createObjectURL(file) : '',
      progress: 0
    })
  }

  /** 编辑预填：已上传附件直接进缓冲区（保留可删改，提交时不再上传） */
  function seedExisting(attachments) {
    (attachments || []).forEach((attachment) => {
      if (!attachment?.url) return
      staged.value.push({
        id: `seed-${attachment.url}`,
        kind: attachment.kind,
        file: null,
        url: attachment.url,
        size: attachment.size,
        name: attachment.name,
        preview: attachment.kind === 'image' ? resolveMediaUrl(attachment.url) : '',
        progress: 0
      })
    })
  }

  async function addFiles(fileList) {
    const files = Array.from(fileList || [])
    for (const file of files) {
      if (IMAGE_TYPES.test(file.type)) {
        if (imageCount.value >= maxImages) {
          onError?.(new Error(`图片最多 ${maxImages} 张`))
          continue
        }
        if (file.size > IMAGE_MAX_BYTES) {
          onError?.(new Error('单张图片不能超过 10MB'))
          continue
        }
        push('image', file)
      } else if (VIDEO_TYPES.test(file.type)) {
        if (!allowVideo) {
          onError?.(new Error('评论仅支持图片'))
          continue
        }
        if (videoItem.value) {
          onError?.(new Error('视频最多上传 1 个'))
          continue
        }
        if (file.size > VIDEO_MAX_BYTES) {
          onError?.(new Error('视频不能超过 50MB（仅支持 mp4/webm）'))
          continue
        }
        push('video', file)
      } else {
        onError?.(new Error(allowVideo
          ? '仅支持 png/jpg/gif/webp 图片或 mp4/webm 视频'
          : '仅支持 png/jpg/gif/webp 图片'))
      }
    }
  }

  function removeItem(id) {
    const index = staged.value.findIndex((item) => item.id === id)
    if (index < 0) return
    const [removed] = staged.value.splice(index, 1)
    if (removed?.preview) URL.revokeObjectURL(removed.preview)
  }

  function clear() {
    staged.value.forEach((item) => item.preview && URL.revokeObjectURL(item.preview))
    staged.value = []
  }

  /**
   * 提交时上传全部暂存媒体，返回后端 attachments 结构 [{kind,url,size,name}]。
   * seed 项已带 url，原样保留不重传。
   * @param {(file: File, onProgress: Function) => Promise<{name,url}>} uploadFn 上传函数（uploadForumFile）
   */
  async function uploadAll(uploadFn) {
    const attachments = []
    for (const item of staged.value) {
      if (item.url) {
        attachments.push({ kind: item.kind, url: item.url, size: item.size, name: item.name })
        continue
      }
      item.progress = 0
      const uploaded = await uploadFn(item.file, (event) => {
        if (event?.total > 0) item.progress = Math.max(0, Math.min(100, Math.round((event.loaded / event.total) * 100)))
      })
      if (!uploaded?.url) throw new Error('附件上传失败，请重试')
      item.progress = 100
      attachments.push({ kind: item.kind, url: uploaded.url, size: item.file.size, name: item.file.name })
    }
    return attachments
  }

  return { staged, imageCount, videoItem, addFiles, seedExisting, removeItem, clear, uploadAll }
}
