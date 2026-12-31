<template>
  <div class="forum-hot-posts">
    <aside v-if="rankedList" id="forum-hot-posts" class="forum-ranking" aria-label="论坛热帖">
      <header>
        <h2>论坛热帖</h2>
        <button v-if="items.length > 5" type="button" @click="secondPage = !secondPage">
          <AppIcon name="refresh" :size="15" />换一批
        </button>
      </header>
      <ol v-if="items.length">
        <li v-for="(item, index) in visibleItems" :key="item.id">
          <router-link :to="item.to" @click.capture="$emit('open', $event)">
            <b>{{ yundu ? String(firstIndex + index + 1).padStart(2, '0') : firstIndex + index + 1 }}</b>
            <span :title="item.title">{{ item.title }}</span>
            <small :aria-label="yundu && item.author ? item.author + '，' + item.eyebrow : item.eyebrow">
              <template v-if="yundu && item.author">
                <AppAvatar :name="item.author" :src="item.avatar" :size="23" />
                <span>{{ item.author }}</span> ·
              </template>
              {{ item.eyebrow }}
            </small>
          </router-link>
        </li>
      </ol>
      <div v-else class="forum-hot-posts__status">
        <p v-if="loading" role="status">正在加载热帖…</p>
        <p v-else-if="failed" role="status">热帖暂时无法加载。</p>
        <p v-else>目前还没有公开帖子。</p>
        <AppButton v-if="failed" type="plain" @click="reload()">重试热帖</AppButton>
      </div>
    </aside>
    <FeaturedCarousel
      v-else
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
import { useYundu } from '@/screen/shared/theme/yundu'
import { useRemarkStore } from '@/screen/app/store/remark'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import FeaturedCarousel from '@/screen/shared/ui/FeaturedCarousel.vue'

const props = defineProps({
  postLocation: { type: Function, required: true },
  rankedList: Boolean,
})
defineEmits(['open'])

const palettes = ['cinnabar', 'jade', 'amber', 'indigo']
const yundu = useYundu()
const remarks = useRemarkStore()
const posts = ref(cachedPosts ?? [])
const loading = ref(!cachedPosts)
const failed = ref(false)
const secondPage = ref(false)
let inFlight

const items = computed(() => posts.value.map((post, index) => ({
  id: post.postId,
  title: post.title,
  author: yundu.value ? remarks.displayNameOf(post.userId, post.nickName || post.userName || '') : '',
  avatar: post.avatar,
  description: post.content?.trim(),
  eyebrow: `${post.commentCount ?? 0} 条评论`,
  image: resolveMediaUrl(post.attachments?.find((attachment) => attachment?.kind === 'image' && attachment.url)?.url),
  to: props.postLocation(post),
  art: 'forum',
  palette: palettes[index % palettes.length],
})))
const firstIndex = computed(() => secondPage.value && items.value.length > 5 ? 5 : 0)
const visibleItems = computed(() => items.value.slice(firstIndex.value, firstIndex.value + 5))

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
