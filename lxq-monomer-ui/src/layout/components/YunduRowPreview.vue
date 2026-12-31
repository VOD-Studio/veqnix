<template>
  <el-drawer v-model="visible" append-to-body class="yd-admin-preview"
             :title="String(route.meta.title || '记录详情')" :size="isMobile ? '100%' : 'min(510px, 100vw)'">
    <template v-if="row">
      <header>
        <YunduArt scene="river" class="yd-admin-water" />
        <div v-if="person" class="yd-admin-subject">
          <YunduAvatar :src="person.src" :name="person.name" :account="person.account" :size="64" />
          <div><strong>{{ person.name }}</strong><small v-if="person.account && person.name !== person.account">{{ person.account }}</small></div>
        </div>
        <div v-if="rows.length > 1" class="yd-admin-turn">
          <el-button :icon="ArrowLeft" aria-label="上一条" circle @click="move(-1)" />
          <span aria-live="polite">{{ index + 1 }} / {{ rows.length }}</span>
          <el-button :icon="ArrowRight" aria-label="下一条" circle @click="move(1)" />
        </div>
      </header>
      <dl>
        <div v-for="[label, value] in values" :key="label"><dt>{{ label }}</dt><dd>{{ value }}</dd></div>
      </dl>
    </template>
    <template #footer>
      <el-button v-if="detail" type="primary" @click="openDetail">完整详情</el-button>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-drawer>
</template>

<script setup>
import { useDevice } from '@/composables/useDevice'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import YunduAvatar from './YunduAvatar.vue'
import { ArrowLeft, ArrowRight } from '@element-plus/icons-vue'

const route = useRoute()
const { isMobile } = useDevice()
const visible = ref(false)
const index = ref(0)
const config = shallowRef(null)
const rows = computed(() => config.value?.rows() || [])
const row = computed(() => rows.value[index.value])
const person = computed(() => row.value && config.value?.person?.(row.value))
const detail = computed(() => row.value && config.value?.detail?.())
const values = computed(() => Object.entries(config.value?.fields || {}).map(([label, read]) => {
  const value = typeof read === 'function' ? read(row.value) : row.value?.[read]
  return [label, value === '' || value == null ? '—' : value]
}))

function open(options, item) {
  const next = options.rows().indexOf(item)
  if (next < 0) return
  config.value = options
  index.value = next
  visible.value = true
}
function move(offset) { index.value = (index.value + offset + rows.value.length) % rows.value.length }
function openDetail() {
  const action = detail.value
  const item = row.value
  visible.value = false
  if (item) action?.(item)
}
watch(() => route.fullPath, () => { visible.value = false })
watch(rows, () => { if (visible.value && !row.value) visible.value = false })
watch(visible, value => { if (!value) config.value = null })
defineExpose({ open })
</script>
