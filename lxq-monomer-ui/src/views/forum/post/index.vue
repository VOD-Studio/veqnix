<template>
  <div class="app-container forum-post-admin">
    <!-- 搜索区 -->
    <el-form :inline="true" :model="queryParams" @submit.prevent>
      <el-form-item label="关键词">
        <el-input v-model="queryParams.kw" placeholder="标题/正文" clearable style="width: 200px"
                  @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="作者ID">
        <el-input v-model.number="queryParams.userId" placeholder="用户ID" clearable style="width: 120px"
                  @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="已删除">
        <el-switch v-model="queryParams.includeDeleted" @change="handleQuery" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <!-- 帖子列表 -->
    <el-table @row-click="previewYunduRow" v-loading="loading" :data="postList">
      <el-table-column label="编号" prop="postId" width="70" align="center" />
      <el-table-column label="标题" min-width="200" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="post-title" :class="{ 'is-deleted': row.delFlag === '2' }">{{ row.title }}</span>
        </template>
      </el-table-column>
      <el-table-column label="内容" prop="content" min-width="240" show-overflow-tooltip>
        <template #default="{ row }">
          <span class="post-content">{{ row.content || '（纯媒体帖）' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="作者" width="180">
        <template #default="{ row }">
          <div class="author-cell">
            <img v-if="row.avatar" :src="avatarOf(row)" class="author-avatar" alt="" @error="row.avatar = ''" />
            <span v-else class="author-avatar author-fallback">{{ (row.nickName || '?').slice(0, 1) }}</span>
            <div class="author-meta">
              <span class="author-nick">{{ row.nickName || row.userName || '（用户已删除）' }}</span>
              <span class="author-sub">{{ row.userName }} · 编号 {{ row.userId }}</span>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="评论" prop="commentCount" width="70" align="center" />
      <el-table-column label="附件" width="90" align="center">
        <template #default="{ row }">
          <span class="attach-summary">{{ attachSummary(row.attachments) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="80" align="center">
        <template #default="{ row }">
          <el-tag :type="row.delFlag === '2' ? 'danger' : 'success'" size="small">
            {{ row.delFlag === '2' ? '已删除' : '正常' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="发布时间" width="160" align="center">
        <template #default="{ row }">
          {{ parseTime(row.createTime, '{y}-{m}-{d} {h}:{i}') }}
        </template>
      </el-table-column>
      <el-table-column label="操作" width="175" align="center" fixed="right" class-name="small-padding fixed-width">
        <template #default="{ row }">
          <el-button link type="primary" icon="View"
                     v-hasPermi="['forum:post:query']" @click="openDetail(row)">详情</el-button>
          <el-button v-if="row.delFlag !== '2'" link type="primary" icon="Edit"
                     v-hasPermi="['forum:post:edit']" :loading="openingPostId === row.postId"
                     :disabled="openingPostId != null" @click="handleUpdate(row)">修改</el-button>
          <el-button v-if="row.delFlag !== '2'" link type="danger" icon="Delete"
                     v-hasPermi="['forum:post:remove']" @click="handleDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum"
                v-model:limit="queryParams.pageSize" @pagination="getList" />

    <!-- 修改弹窗：标题/正文/附件（已有附件可删、可追加新图/视频） -->
    <el-dialog v-model="dialogVisible" :title="'修改帖子 #' + form.postId" width="min(680px, 94vw)"
               :fullscreen="isMobile" append-to-body destroy-on-close>
      <el-form ref="formRef" :model="form" label-width="70px">
        <el-form-item label="标题" prop="title" :rules="[{ required: true, message: '标题不能为空', trigger: 'blur' }]">
          <el-input v-model="form.title" maxlength="150" show-word-limit placeholder="帖子标题" />
        </el-form-item>
        <el-form-item label="正文">
          <el-input v-model="form.content" type="textarea" :rows="5" aria-describedby="forum-admin-content-count"
                    :aria-invalid="isContentTooLong || undefined" placeholder="正文（可只发图/视频）" />
          <p id="forum-admin-content-count" class="form-content-count" :class="{ 'is-over-limit': isContentTooLong }">
            {{ forumContentCountLabel(contentCount) }}<span v-if="isContentTooLong">，已超出上限</span>
          </p>
        </el-form-item>
        <el-form-item label="附件">
          <div class="attach-editor">
            <div v-for="(item, index) in form.attachments" :key="item.url" class="attach-item">
              <el-image v-if="item.kind === 'image'" :src="adminPreview(item.url)" loading="lazy" fit="cover"
                        :preview-src-list="imageUrls" :initial-index="imageIndex(item.url)"
                        preview-teleported hide-on-click-modal class="attach-thumb" />
              <a v-else :href="item.url" target="_blank" class="attach-video">
                <el-icon><VideoPlay /></el-icon>
                <span>视频</span>
              </a>
              <el-button class="attach-remove" type="danger" icon="Close" circle size="small"
                         @click="form.attachments.splice(index, 1)" />
            </div>
            <el-upload :action="uploadUrl" :headers="uploadHeaders" :show-file-list="false" multiple
                       accept="image/png,image/jpeg,image/gif,image/webp,video/mp4,video/webm"
                       :on-success="onUploadSuccess" :on-error="onUploadError" :before-upload="beforeUpload">
              <el-button icon="Plus">添加图片/视频</el-button>
            </el-upload>
          </div>
          <div class="attach-tip">图片 ≤9 张、视频 ≤1 个（mp4/webm，≤50MB）；保存时全量替换</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取 消</el-button>
        <el-button type="primary" :loading="saving" :disabled="isContentTooLong" @click="submitForm">保 存</el-button>
      </template>
    </el-dialog>

    <!-- 详情抽屉：帖子正文/附件 + 两层评论 -->
    <el-drawer v-model="detailVisible" :title="'帖子详情 #' + (detail.postId || '')" :direction="isMobile ? 'btt' : 'rtl'"
               :size="isMobile ? '100%' : '720px'" class="post-detail-drawer" append-to-body>
      <div v-loading="detailLoading" class="detail-body">
        <template v-if="detail.postId">
          <div class="detail-head">
            <img v-if="detail.avatar" :src="avatarOf(detail)" class="detail-avatar" alt="" />
            <span v-else class="detail-avatar author-fallback">{{ (detail.nickName || '?').slice(0, 1) }}</span>
            <div class="detail-author">
              <span class="author-nick">{{ detail.nickName || detail.userName || '（用户已删除）' }}</span>
              <span class="author-sub">{{ detail.userName }} · 编号 {{ detail.userId }}</span>
            </div>
            <el-tag :type="detail.delFlag === '2' ? 'danger' : 'success'" size="small">
              {{ detail.delFlag === '2' ? '已删除' : '正常' }}
            </el-tag>
            <span class="detail-time">{{ parseTime(detail.createTime) }}</span>
          </div>

          <h3 class="detail-title">{{ detail.title }}</h3>
          <p v-if="detail.content" class="detail-content">{{ detail.content }}</p>

          <div v-if="detailImages.length" class="detail-images">
            <el-image v-for="(url, index) in detailImages" :key="url" :src="adminPreview(url, 'l')" loading="lazy" fit="cover"
                      :preview-src-list="detailImages" :initial-index="index" preview-teleported hide-on-click-modal />
          </div>
          <div v-for="video in detailVideos" :key="video.url" class="detail-videos">
            <VideoPlayer :src="video.url" />
          </div>

          <div class="detail-divider">全部评论</div>

          <div v-loading="commentLoading" class="detail-comments">
            <el-empty v-if="!commentLoading && !comments.length" description="暂无评论" :image-size="70" />
            <div v-for="comment in comments" :key="comment.commentId" class="detail-floor">
              <img v-if="comment.avatar" :src="avatarOf(comment)" class="floor-avatar" alt="" />
              <span v-else class="floor-avatar author-fallback">{{ (comment.nickName || '?').slice(0, 1) }}</span>
              <div class="floor-main">
                <div class="floor-head">
                  <span class="author-nick">{{ comment.nickName || comment.userName }}</span>
                  <span class="floor-no">{{ comment.floor }}楼</span>
                  <span class="author-sub">{{ parseTime(comment.createTime) }}</span>
                </div>
                <p v-if="comment.content" class="floor-text">{{ comment.content }}</p>
                <div v-if="imagesOf(comment).length" class="floor-images">
                  <el-image v-for="(url, index) in imagesOf(comment)" :key="url" :src="adminPreview(url)" loading="lazy" fit="cover"
                            :preview-src-list="imagesOf(comment)" :initial-index="index" preview-teleported hide-on-click-modal />
                </div>
                <div v-if="comment.replies?.length" class="floor-replies">
                  <div v-for="reply in comment.replies" :key="reply.commentId" class="reply-row">
                    <img v-if="reply.avatar" :src="avatarOf(reply)" class="reply-avatar" alt="" />
                    <span v-else class="reply-avatar author-fallback">{{ (reply.nickName || '?').slice(0, 1) }}</span>
                    <div class="reply-main">
                      <span class="author-nick">{{ reply.nickName || reply.userName }}</span>
                      <span v-if="reply.replyToNickName" class="reply-to">回复 @{{ reply.replyToNickName }}</span>
                      <span class="author-sub">{{ parseTime(reply.createTime) }}</span>
                      <p v-if="reply.content" class="floor-text">{{ reply.content }}</p>
                      <div v-if="imagesOf(reply).length" class="floor-images">
                        <el-image v-for="(url, index) in imagesOf(reply)" :key="url" :src="adminPreview(url)" loading="lazy" fit="cover"
                                  :preview-src-list="imagesOf(reply)" :initial-index="index" preview-teleported hide-on-click-modal />
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
            <div v-if="commentHasMore" class="load-more">
              <el-button link type="primary" :loading="commentLoading" @click="loadMoreComments">加载更多评论</el-button>
            </div>
          </div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="ForumPost">
import ydAuth from '@/plugins/auth'
import { useYunduRows } from '@/layout/components/useYunduRows'
import VideoPlayer from '@/screen/shared/ui/VideoPlayer.vue'
import feedback from '@/utils/feedback'
import { ElMessageBox } from 'element-plus'
import { deletePost, getEditablePost, getPost, listPost, listPostComments, updatePost } from '@/api/forum/post'
import { adminAvatar, adminPreview, adminOriginal } from '@/utils/adminImage'
import { useDevice } from '@/composables/useDevice'
import { parseTime } from '@/utils/lxq'
import { getToken } from '@/utils/auth'
import { countForumCharacters, FORUM_CONTENT_LIMIT, forumContentCountLabel } from '@/screen/entities/forum/text'

const { isMobile } = useDevice()

const loading = ref(false)
const postList = ref([])
const total = ref(0)
const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  kw: undefined,
  userId: undefined,
  includeDeleted: false
})

const dialogVisible = ref(false)
const saving = ref(false)
const openingPostId = ref(null)
const formRef = ref(null)
const form = reactive({ postId: undefined, title: '', content: '', attachments: [] })
const contentCount = computed(() => countForumCharacters(form.content))
const isContentTooLong = computed(() => contentCount.value > FORUM_CONTENT_LIMIT)

// 详情抽屉
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref({})
const comments = ref([])
const commentLoading = ref(false)
const commentPageNum = ref(1)
const commentHasMore = ref(false)

// 附件 URL 为 /statics/... 相对路径：dev 走 vite 代理、prod 走 nginx /statics alias，直接可用
const uploadUrl = import.meta.env.VITE_APP_BASE_API + '/file/upload'
const uploadHeaders = { Authorization: 'Bearer ' + getToken() }

onMounted(getList)

function avatarOf(row) {
  return adminAvatar(row.avatar)
}

function attachSummary(attachments) {
  const list = attachments || []
  const images = list.filter((item) => item.kind === 'image').length
  const videos = list.filter((item) => item.kind === 'video').length
  if (!images && !videos) return '—'
  const parts = []
  if (images) parts.push(`图×${images}`)
  if (videos) parts.push('视频')
  return parts.join(' ')
}

const imageUrls = computed(() => form.attachments.filter((item) => item.kind === 'image').map((item) => adminOriginal(item.url)))
function imageIndex(url) {
  return Math.max(0, imageUrls.value.indexOf(adminOriginal(url)))
}

const detailImages = computed(() => (detail.value.attachments || []).filter((item) => item.kind === 'image').map((item) => adminOriginal(item.url)))
const detailVideos = computed(() => (detail.value.attachments || []).filter((item) => item.kind === 'video'))

function imagesOf(comment) {
  return (comment.attachments || []).filter((item) => item.kind === 'image').map((item) => adminOriginal(item.url))
}

async function getList() {
  loading.value = true
  try {
    const res = await listPost(queryParams)
    postList.value = res.data?.records || []
    total.value = res.data?.total || 0
  } finally {
    loading.value = false
  }
}

function handleQuery() {
  queryParams.pageNum = 1
  getList()
}

function resetQuery() {
  queryParams.kw = undefined
  queryParams.userId = undefined
  queryParams.includeDeleted = false
  handleQuery()
}

async function handleUpdate(row) {
  if (openingPostId.value != null) return
  openingPostId.value = row.postId
  try {
    const { data: post } = await getEditablePost(row.postId)
    form.postId = post.postId
    form.title = post.title
    form.content = post.content || ''
    form.attachments = (post.attachments || []).map((item) => ({ ...item }))
    dialogVisible.value = true
  } finally {
    openingPostId.value = null
  }
}

function beforeUpload(file) {
  const isImage = /^image\/(png|jpe?g|gif|webp)$/i.test(file.type)
  const isVideo = /^video\/(mp4|webm)$/i.test(file.type)
  if (!isImage && !isVideo) {
    feedback.error('仅支持 png/jpg/gif/webp 图片或 mp4/webm 视频')
    return false
  }
  if (file.size > 50 * 1024 * 1024) {
    feedback.error('单文件不能超过 50MB')
    return false
  }
  return true
}

function onUploadSuccess(res, file) {
  if (res.code !== 200 || !res.data?.url) {
    feedback.error(res.msg || '上传失败')
    return
  }
  const nextImages = form.attachments.filter((item) => item.kind === 'image').length
  if (/^image\//i.test(file.raw.type) && nextImages >= 9) {
    feedback.warning('图片最多 9 张')
    return
  }
  if (/^video\//i.test(file.raw.type) && form.attachments.some((item) => item.kind === 'video')) {
    feedback.warning('视频最多 1 个')
    return
  }
  form.attachments.push({
    kind: /^video\//i.test(file.raw.type) ? 'video' : 'image',
    url: res.data.url,
    size: file.size,
    name: res.data.name || file.name
  })
}

function onUploadError() {
  feedback.error('上传失败，请稍后重试')
}

async function submitForm() {
  if (saving.value || isContentTooLong.value) return
  await formRef.value?.validate().catch(() => Promise.reject())
  if (!form.content.trim() && !form.attachments.length) {
    feedback.warning('正文与附件至少填写一项')
    return
  }
  saving.value = true
  try {
    await updatePost(form.postId, {
      title: form.title,
      content: form.content,
      attachments: form.attachments
    })
    feedback.success('修改成功')
    dialogVisible.value = false
    getList()
  } finally {
    saving.value = false
  }
}

async function handleDelete(row) {
  await ElMessageBox.confirm(`确认删除帖子「${row.title}」吗？删除后前台不再展示。`, '删除确认', { type: 'warning' })
  await deletePost(row.postId)
  feedback.success('删除成功')
  getList()
}

// ---- 详情抽屉 ----
async function openDetail(row) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = {}
  comments.value = []
  commentPageNum.value = 1
  commentHasMore.value = false
  try {
    detail.value = (await getPost(row.postId)).data || {}
  } finally {
    detailLoading.value = false
  }
  loadComments()
}

async function loadComments() {
  commentLoading.value = true
  try {
    const res = await listPostComments(detail.value.postId, {
      pageNum: commentPageNum.value,
      pageSize: 10
    })
    comments.value = [...comments.value, ...(res.data?.records || [])]
    commentHasMore.value = Boolean(res.data?.hasMore)
  } finally {
    commentLoading.value = false
  }
}

function loadMoreComments() {
  commentPageNum.value += 1
  loadComments()
}

const previewYunduRow = useYunduRows({
  rows: () => postList.value,
  fields: { 帖子编号: 'postId', 内容: 'content', 评论数: 'commentCount' },
  person: row => ({ name: row.nickName || row.userName, src: row.avatar, account: row.userName }),
  detail: () => ydAuth.hasPermi('forum:post:query') ? openDetail : null,
})
</script>

<style scoped>
.form-content-count {
  width: 100%;
  margin: 4px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
  text-align: end;
  font-variant-numeric: tabular-nums;
}

.form-content-count.is-over-limit {
  color: var(--el-color-danger);
}

.post-title {
  font-weight: 600;
}

.post-title.is-deleted {
  color: var(--el-text-color-placeholder);
  text-decoration: line-through;
}

.post-content {
  color: var(--el-text-color-regular);
}

.author-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}

.author-avatar {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
}

.author-fallback {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  background: var(--el-color-primary-light-5);
  font-size: 13px;
}

.author-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.4;
}

.author-nick {
  font-size: 13px;
}

.author-sub {
  color: var(--el-text-color-secondary);
  font-size: 11px;
}

.attach-summary {
  font-size: 12px;
}

.attach-editor {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 10px;
  width: 100%;
}

.attach-item {
  position: relative;
}

.attach-thumb {
  width: 78px;
  height: 78px;
  border-radius: 6px;
  border: 1px solid var(--el-border-color-lighter);
}

.attach-video {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  width: 78px;
  height: 78px;
  color: var(--el-color-primary);
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  font-size: 11px;
}

.attach-remove {
  position: absolute;
  top: -8px;
  right: -8px;
}

.attach-tip {
  width: 100%;
  color: var(--el-text-color-secondary);
  font-size: 11px;
  line-height: 1.6;
}

/* ---- 详情抽屉 ---- */
.detail-body {
  display: grid;
  gap: 14px;
}

.detail-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.detail-avatar {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  object-fit: cover;
}

.detail-author {
  display: flex;
  flex-direction: column;
  line-height: 1.4;
  margin-right: auto;
}

.detail-time {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.detail-title {
  margin: 0;
  font-size: 18px;
  line-height: 1.5;
}

.detail-content {
  margin: 0;
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.9;
  white-space: pre-wrap;
  word-break: break-word;
}

.detail-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.detail-images .el-image {
  width: 100%;
  aspect-ratio: 1;
  border-radius: 6px;
  border: 1px solid var(--el-border-color-lighter);
}

.detail-videos .chat-video {
  width: 100%;
  max-height: 380px;
  border-radius: 6px;
  background: #000;
}

.detail-divider {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 6px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.detail-divider::after {
  content: '';
  flex: 1;
  height: 1px;
  background: var(--el-border-color-lighter);
}

.detail-comments {
  display: grid;
  gap: 12px;
  min-height: 60px;
}

.detail-floor {
  display: flex;
  gap: 10px;
  padding: 12px;
  background: var(--el-fill-color-lighter);
  border-radius: 8px;
}

.floor-avatar {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
}

.floor-main {
  flex: 1;
  min-width: 0;
  display: grid;
  gap: 6px;
}

.floor-head {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}

.floor-no {
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border-radius: 999px;
  padding: 1px 8px;
  font-size: 11px;
}

.floor-text {
  margin: 0;
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.floor-images {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.floor-images .el-image {
  width: 64px;
  height: 64px;
  border-radius: 4px;
  border: 1px solid var(--el-border-color-lighter);
}

.floor-replies {
  display: grid;
  gap: 8px;
  padding: 8px 10px;
  background: var(--el-fill-color-light);
  border-radius: 6px;
}

.reply-row {
  display: flex;
  gap: 7px;
}

.reply-avatar {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
  font-size: 10px;
}

.reply-main {
  flex: 1;
  min-width: 0;
  display: grid;
  gap: 4px;
}

.reply-to {
  color: var(--el-color-primary);
  font-size: 12px;
}

.load-more {
  text-align: center;
}
</style>
