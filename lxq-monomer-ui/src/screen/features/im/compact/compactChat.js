import { feedbackFor } from '@/utils/feedback'
import { chatRenderWindow } from '../chatPip'
import { uploadImFile } from '@/screen/entities/im/api'
import { normalizeGroupAvatarUrl } from '@/screen/entities/im/media'

export const activeGroupMember = (member) => String(member.status ?? '0') === '0'

export const compactFeedback = () => feedbackFor(chatRenderWindow().document)

export const operationError = (error) => error?.message || '操作失败，请稍后重试'

export const groupRoleText = (role) => ({ 1: '群主', 2: '管理员', 3: '成员' })[role] || '成员'

export async function uploadGroupAvatar(file) {
  if (!/^image\/(png|jpe?g|gif|webp)$/i.test(file.type)) throw new Error('仅支持 PNG、JPG、GIF 或 WebP 图片')
  if (file.size > 10 * 1024 * 1024) throw new Error('图片不能超过 10 MB')
  const uploaded = await uploadImFile(file)
  const url = normalizeGroupAvatarUrl(uploaded?.url)
  if (!url) throw new Error('上传返回的文件地址不合法')
  return url
}
