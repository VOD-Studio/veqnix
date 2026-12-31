<template>
  <div class="yd-admin-scene" aria-hidden="true">
    <YunduArt :scene="scene" />
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const route = useRoute()
const scenes = {
  index: 'pine', user: 'bamboo', 'user-auth': 'pine', profile: 'tea', role: 'pine', menu: 'pavilion', dept: 'willow',
  post: 'pavilion', dict: 'books', 'dict-data': 'books', config: 'river', notice: 'plum', operlog: 'waterfall',
  logininfor: 'waterfall', images: 'crane', integration: 'pavilion', online: 'willow', server: 'mountain',
  job: 'pagoda', 'job-log': 'mountain', cache: 'river', 'cache-list': 'river', gen: 'books',
  build: 'lotus', email: 'crane', resume: 'bridge', board: 'pagoda', positions: 'boats', records: 'boats',
  rules: 'lotus', ai: 'moon', overview: 'mountain', dashboard: 'mountain', knowledge: 'books', skill: 'bamboo',
  bot: 'plum', im: 'willow', title: 'pavilion', game: 'chess', werewolfrecord: 'moon', music: 'guqin',
  account: 'willow', library: 'lotus'
}
const scene = computed(() => {
  const parts = route.path.split('/').reverse()
  const key = parts.find(part => Object.hasOwn(scenes, part))
  return scenes[key] || 'mountain'
})
</script>
