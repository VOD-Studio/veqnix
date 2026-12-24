<template>
  <div ref="outlet"></div>
</template>

<script setup>
import { inject, onBeforeUnmount, onMounted, ref } from 'vue'

const outlet = ref(null)
const chatOutlet = inject('portal-chat-outlet')

onMounted(() => { chatOutlet.value = outlet.value })
onBeforeUnmount(() => {
  if (chatOutlet.value === outlet.value) chatOutlet.value = null
})
</script>
