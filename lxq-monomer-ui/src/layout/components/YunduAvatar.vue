<template>
  <span v-if="yundu" class="yd-admin-avatar" :style="{ '--yd-avatar-size': size + 'px' }" aria-hidden="true">
    <img v-if="url && !failed" :src="url" alt="" loading="lazy" decoding="async" @error="failed = true" />
    <span v-else>{{ initial }}</span>
  </span>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useYundu } from '@/screen/shared/theme/yundu'
import { adminAvatar } from '@/utils/adminImage'
import useUserStore from '@/store/modules/user'
import defaultAvatar from '@/assets/images/profile.jpg'

const props = defineProps({
  src: String,
  name: [String, Number],
  account: String,
  size: { type: Number, default: 29 },
})
const yundu = useYundu()
const user = useUserStore()
const failed = ref(false)
const initial = computed(() => Array.from(String(props.name || props.account || '').trim())[0] || '人')
const url = computed(() => {
  const self = props.account && user.name === props.account
  const src = props.src || (self ? user.avatar : '')
  return src && src !== defaultAvatar ? adminAvatar(src) : ''
})
watch(url, () => { failed.value = false })
</script>
