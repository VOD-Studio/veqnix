<template>
  <div class="vx-page is-photo-hero vx-moments">
    <VxTopBar
      :title="edgeFade > 0.35 ? displayName : ''"
      back-label="返回"
      :edge-fade="edgeFade"
      @back="goBack(isSelf ? '/me' : '/chat')"
    >
      <template #right>
        <VxGlass
          v-if="isSelf"
          tag="button"
          type="button"
          class="vx-top-circle vx-tap"
          :radius="23"
          aria-label="写动态"
          @click="router.push({ path: '/forum', query: { compose: '1' } })"
        >
          <VxIcon name="square-pen" :size="20" />
        </VxGlass>
        <VxGlass
          v-else
          tag="button"
          type="button"
          class="vx-top-circle vx-tap"
          :radius="23"
          aria-label="修改备注"
          @click="openRemarkSheet"
        >
          <VxIcon name="ellipsis" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 封面图渐隐区（AppFeed / AppFriend） -->
    <div class="vx-mo-cover">
      <img v-if="coverPhoto" :src="coverPhoto" alt="" />
      <div v-else class="vx-mo-cover-art"></div>
      <div class="vx-mo-cover-fade"></div>
    </div>

    <div class="vx-mo-body">
      <!-- 自己：左对齐头像 + 右侧“写动态”按钮（AppFeed） -->
      <div v-if="isSelf" class="vx-feed-head">
        <div class="vx-feed-head-row">
          <VxAvatar :src="profile.avatar" :name="displayName" :size="74" floating />
          <button type="button" class="vx-btn-soft" @click="router.push({ path: '/forum', query: { compose: '1' } })">写动态</button>
        </div>
        <h1 class="vx-title vx-mo-name">{{ displayName }}</h1>
        <p class="vx-callout vx-mo-sign">{{ profile.signature || '记录此刻正在发生的事' }}</p>
      </div>

      <!-- 朋友：居中大头像 + 名字 + 签名 + 发消息/备注双按钮（AppFriend） -->
      <div v-else class="vx-friend-head">
        <VxAvatar :src="profile.avatar" :name="displayName" :size="86" floating />
        <h1 class="vx-title vx-mo-name">{{ displayName }}</h1>
        <p class="vx-callout vx-mo-sign">{{ profile.signature || '这个人还没写签名' }}</p>
        <div class="vx-friend-actions">
          <button type="button" class="vx-btn-solid" @click="messageFriend">发消息</button>
          <button type="button" class="vx-btn-soft lg" @click="openRemarkSheet">备注</button>
        </div>
      </div>

      <!-- 加载骨架 -->
      <div v-if="loading" class="vx-mo-skel">
        <div v-for="i in 3" :key="i" class="vx-skel" style="height: 180px; border-radius: 22px;"></div>
      </div>

      <!-- 空状态 -->
      <VxStateView
        v-else-if="!posts.length"
        icon="feed"
        :icon-size="144"
        :title="isSelf ? '还没有发过动态' : 'Ta 还没有公开动态'"
        :desc="isSelf ? '去写第一篇帖子，会按时间排在这里' : '去发条消息打个招呼吧'"
        :primary-label="isSelf ? '写动态' : '发消息'"
        @primary="isSelf ? router.push({ path: '/forum', query: { compose: '1' } }) : messageFriend()"
      />

      <!-- 按日期分栏的时间线（1:1 复刻 AppFeed & AppFriend） -->
      <div v-else class="vx-timeline">
        <article
          v-for="post in posts"
          :key="post.postId"
          class="vx-tl-item"
        >
          <div class="vx-tl-date">
            <span class="vx-tl-day">{{ dayNum(post.createTime) }}</span>
            <span class="vx-caption">{{ monthLabel(post.createTime) }}</span>
          </div>
          <div class="vx-tl-content vx-tap" @click="router.push(`/forum/${post.postId}`)">
            <div v-if="postImages(post).length === 1" class="vx-tl-photo-single">
              <img :src="postImages(post)[0]" alt="" />
            </div>
            <div v-else-if="postImages(post).length >= 2" class="vx-tl-photo-multi">
              <img :src="postImages(post)[0]" alt="" class="vx-tl-pm-a" />
              <div class="vx-tl-pm-side">
                <img :src="postImages(post)[1]" alt="" />
                <img v-if="postImages(post)[2]" :src="postImages(post)[2]" alt="" />
              </div>
            </div>
            <div class="vx-body vx-tl-title">{{ post.title }}</div>
            <div class="vx-tl-stats">
              <button
                type="button"
                class="vx-like-btn"
                :class="{ 'is-liked': likedIds.has(String(post.postId)) }"
                @click.stop="toggleLike(post)"
              >
                <span>{{ post.likeCount || 0 }} 个赞</span>
              </button>
              <span class="vx-caption">，{{ post.commentCount || 0 }} 条评论</span>
            </div>
          </div>
        </article>
      </div>
    </div>

    <!-- 修改好友备注底部面板 -->
    <VxSheet :open="remarkOpen" title="修改备注" @close="remarkOpen = false">
      <div class="vx-field">
        <input v-model.trim="remarkDraft" type="text" maxlength="20" placeholder="留空恢复对方原昵称" />
      </div>
      <button type="button" class="vx-btn-solid" style="width: 100%; margin-top: 14px;" :disabled="savingRemark" @click="saveRemark">
        {{ savingRemark ? '正在保存…' : '保存备注' }}
      </button>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, inject, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { fetchForumPosts } from '@/screen/entities/forum/api'
import { fetchImUserProfile, updateImFriendRemark } from '@/screen/entities/im/api'
import { fetchLikedForumPostIds, likeForumPost, unlikeForumPost } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const goBack = inject('vx-go-back', () => {})
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const remarks = useRemarkStore()

const userId = computed(() => route.params.userId)
const isSelf = computed(() => String(userId.value) === String(auth.userInfo?.userId || ''))

const profile = reactive({ nickName: '', userName: '', avatar: '', signature: '', remark: '' })
const posts = ref([])
const likedIds = ref(new Set())
const loading = ref(true)
const remarkOpen = ref(false)
const remarkDraft = ref('')
const savingRemark = ref(false)

const displayName = computed(() => {
  if (isSelf.value) return profile.nickName || auth.displayName || '我'
  return profile.remark || remarks.displayNameOf(userId.value, profile.nickName || profile.userName) || '朋友'
})

const coverPhoto = computed(() => {
  for (const p of posts.value) {
    const imgs = postImages(p)
    if (imgs.length) return imgs[0]
  }
  return ''
})

function postImages(post) {
  return (post?.attachments || []).filter((a) => a.kind === 'image' && a.url).map((a) => a.url)
}

function dayNum(val) {
  const d = new Date(val)
  return Number.isNaN(d.getTime()) ? '--' : String(d.getDate()).padStart(2, '0')
}

function monthLabel(val) {
  const d = new Date(val)
  return Number.isNaN(d.getTime()) ? '' : `${d.getMonth() + 1} 月`
}

function messageFriend() {
  router.push({ path: '/chat', query: { userId: String(userId.value) } })
}

function openRemarkSheet() {
  remarkDraft.value = profile.remark || ''
  remarkOpen.value = true
}

async function saveRemark() {
  savingRemark.value = true
  try {
    await updateImFriendRemark(userId.value, remarkDraft.value)
    profile.remark = remarkDraft.value
    remarks.applyProfile?.({ userId: userId.value, remark: remarkDraft.value, nickName: profile.nickName })
    remarkOpen.value = false
    feedback.success('备注改好了')
  } catch (err) {
    feedback.error(err?.message || '修改备注失败')
  } finally {
    savingRemark.value = false
  }
}

async function toggleLike(post) {
  if (!auth.isLoggedIn) { router.push('/login'); return }
  const id = String(post.postId)
  const wasLiked = likedIds.value.has(id)
  const nextSet = new Set(likedIds.value)
  if (wasLiked) nextSet.delete(id)
  else nextSet.add(id)
  likedIds.value = nextSet
  post.likeCount = Math.max(0, Number(post.likeCount || 0) + (wasLiked ? -1 : 1))
  try {
    const res = wasLiked ? await unlikeForumPost(post.postId) : await likeForumPost(post.postId)
    if (res && typeof res.likeCount === 'number') post.likeCount = res.likeCount
  } catch {
    const revert = new Set(likedIds.value)
    if (wasLiked) revert.add(id)
    else revert.delete(id)
    likedIds.value = revert
    post.likeCount = Math.max(0, Number(post.likeCount || 0) + (wasLiked ? 1 : -1))
  }
}

onMounted(async () => {
  loading.value = true
  try {
    const [prof, postsRes] = await Promise.all([
      fetchImUserProfile(userId.value).catch(() => null),
      fetchForumPosts({ userId: userId.value, pageNum: 1, pageSize: 20 }).catch(() => null)
    ])
    if (prof) Object.assign(profile, prof)
    posts.value = postsRes?.records || postsRes?.rows || []
    if (auth.isLoggedIn && posts.value.length) {
      const ids = await fetchLikedForumPostIds(posts.value.map((p) => p.postId)).catch(() => [])
      if (Array.isArray(ids)) likedIds.value = new Set(ids.map(String))
    }
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.vx-top-circle {
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-mo-cover {
  position: relative;
  width: 100%;
  height: 224px;
  overflow: hidden;
}

.vx-mo-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-mo-cover-art {
  width: 100%;
  height: 100%;
  background: linear-gradient(155deg, var(--a1), var(--own));
}

.vx-mo-cover-fade {
  position: absolute;
  inset: auto 0 0;
  height: 100px;
  background: linear-gradient(rgba(var(--bg0), 0), var(--bg));
}

.vx-mo-body {
  position: relative;
  margin-top: -54px;
  padding: 0 20px;
  max-width: 560px;
  margin-left: auto;
  margin-right: auto;
}

.vx-feed-head-row {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  margin-bottom: 12px;
}

.vx-friend-head {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  margin-bottom: 28px;
}

.vx-mo-name {
  margin: 10px 0 4px;
}

.vx-mo-sign {
  margin: 0 0 18px;
  color: var(--sub);
}

.vx-friend-actions {
  display: grid;
  grid-template-columns: 1.35fr 1fr;
  gap: 12px;
  width: 100%;
  max-width: 310px;
}

.vx-mo-skel {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-timeline {
  display: flex;
  flex-direction: column;
  gap: 28px;
  margin-top: 8px;
}

.vx-tl-item {
  display: grid;
  grid-template-columns: 52px minmax(0, 1fr);
  gap: 14px;
  align-items: start;
}

.vx-tl-date {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}

.vx-tl-day {
  font-size: 26px;
  line-height: 30px;
  font-weight: 700;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.vx-tl-content {
  cursor: pointer;
}

.vx-tl-photo-single img {
  width: 100%;
  max-height: 280px;
  object-fit: cover;
  border-radius: 22px;
  display: block;
  margin-bottom: 10px;
}

.vx-tl-photo-multi {
  display: grid;
  grid-template-columns: 1.2fr 1fr;
  gap: 8px;
  height: 196px;
  margin-bottom: 10px;
}

.vx-tl-pm-a {
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: 18px;
}

.vx-tl-pm-side {
  display: grid;
  grid-template-rows: 1fr 1fr;
  gap: 8px;
}

.vx-tl-pm-side img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: 16px;
}

.vx-tl-title {
  font-weight: 500;
  margin-bottom: 4px;
}

.vx-tl-stats {
  display: flex;
  align-items: center;
}

.vx-like-btn {
  font-size: 13px;
  line-height: 18px;
  color: var(--sub);
}

.vx-like-btn.is-liked {
  color: var(--on);
  font-weight: 600;
}
</style>
