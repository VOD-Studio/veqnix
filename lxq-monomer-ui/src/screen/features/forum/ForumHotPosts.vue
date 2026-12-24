<template>
  <div class="forum-hot-posts">
    <FeaturedCarousel
      id="forum-hot-posts"
      title="论坛热帖"
      description="按公开帖子的评论数排序。"
      :items="items"
      action-label="阅读帖子"
      ranked
      @open="(_item, event) => $emit('open', event)"
    >
      <template #status>
        <div class="forum-hot-posts__status">
          <p v-if="loading" role="status">正在加载热帖…</p>
          <p v-else-if="failed" role="status">热帖暂时无法加载。</p>
          <p v-else>目前还没有公开帖子。</p>
          <AppButton v-if="failed" type="plain" @click="reload()">重试热帖</AppButton>
        </div>
      </template>
    </FeaturedCarousel>
    <div v-if="items.length && failed" class="forum-hot-posts__notice" role="status">
      <span>热帖尚未刷新，当前显示上次加载的榜单。</span>
      <AppButton type="plain" @click="reload()">重试热帖</AppButton>
    </div>
  </div>
</template>

<script>
// 返回论坛时沿用已取到的公开榜单，避免普通帖子的滚动锚点随热帖请求移动。
let cachedPosts
</script>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { fetchHotForumPosts } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import FeaturedCarousel from '@/screen/shared/ui/FeaturedCarousel.vue'

const props = defineProps({
  postLocation: { type: Function, required: true },
})
defineEmits(['open'])

const palettes = ['cinnabar', 'jade', 'amber', 'indigo']
const posts = ref(cachedPosts ?? [])
const loading = ref(!cachedPosts)
const failed = ref(false)
let inFlight

const items = computed(() => posts.value.map((post, index) => ({
  id: post.postId,
  title: post.title,
  description: post.content?.trim(),
  eyebrow: `${post.commentCount ?? 0} 条评论`,
  image: resolveMediaUrl(post.attachments?.find((attachment) => attachment?.kind === 'image' && attachment.url)?.url),
  to: props.postLocation(post),
  art: 'forum',
  palette: palettes[index % palettes.length],
})))

async function reload(removedId) {
  if (removedId != null) {
    posts.value = posts.value.filter((post) => post.postId !== removedId)
    cachedPosts = posts.value
  }
  inFlight?.abort()
  const request = new AbortController()
  inFlight = request
  loading.value = true
  failed.value = false
  try {
    const result = await fetchHotForumPosts(request.signal)
    if (request.signal.aborted) return
    if (!Array.isArray(result)) throw new Error('热帖返回格式无效')
    posts.value = result.slice(0, 10)
    cachedPosts = posts.value
  } catch {
    if (!request.signal.aborted) failed.value = true
  } finally {
    if (!request.signal.aborted) {
      loading.value = false
      inFlight = undefined
    }
  }
}

onMounted(() => reload())
onBeforeUnmount(() => inFlight?.abort())
defineExpose({ reload })
</script>

<style scoped>
.forum-hot-posts__status,
.forum-hot-posts__notice {
  display: grid;
  justify-items: start;
  gap: 10px;
  color: var(--portal-muted, var(--screen-text-secondary));
}

.forum-hot-posts__status p { margin: 0; }
.forum-hot-posts__notice { padding-block: 12px 0; }
</style>
