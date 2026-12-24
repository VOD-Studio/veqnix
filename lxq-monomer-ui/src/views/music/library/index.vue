<template>
  <div class="app-container music-library-admin">
    <MusicStatusCard />

    <el-form :inline="true" @submit.prevent="handleSearch(true)">
      <el-form-item label="所属平台">
        <el-select v-model="provider" placeholder="默认平台" clearable style="width: 140px" @change="keyword && handleSearch(true)">
          <el-option v-for="p in providerOptions" :key="p.code" :label="p.name" :value="p.code" />
        </el-select>
      </el-form-item>
      <el-form-item label="关键词">
        <el-input v-model.trim="keyword" placeholder="歌名 / 歌手 / 歌单名" clearable style="width: 280px" />
      </el-form-item>
      <el-form-item label="类型">
        <el-radio-group v-model="type" v-admin-radio-highlight @change="keyword && handleSearch(true)">
          <el-radio-button value="song">单曲</el-radio-button>
          <el-radio-button value="playlist">歌单</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" native-type="submit" :disabled="!keyword">检索</el-button>
      </el-form-item>
      <el-form-item>
        <span class="music-library-admin__tip">以你本人绑定的平台账号（未绑定则匿名）检索与试听</span>
      </el-form-item>
    </el-form>

    <div v-loading="loading">
      <template v-if="result.type === 'playlist'">
        <el-table :data="result.playlists" empty-text="暂无结果">
          <el-table-column label="封面" width="80" align="center">
            <template #default="{ row }">
              <el-image v-if="row.cover" :src="musicPreview(row.cover)" fit="cover" class="music-library-admin__cover" referrerpolicy="no-referrer" />
            </template>
          </el-table-column>
          <el-table-column label="歌单" prop="name" min-width="240" show-overflow-tooltip />
          <el-table-column label="创建者" prop="creator" width="160" show-overflow-tooltip />
          <el-table-column label="曲目数" prop="trackCount" width="90" align="center" />
          <el-table-column label="编号" prop="id" width="130" />
          <el-table-column label="操作" width="200" align="center">
            <template #default="{ row }">
              <el-button link type="primary" icon="View" @click="openPreview(row)">曲目</el-button>
              <el-button v-hasPermi="['music:playlist:add']" link type="primary" icon="Plus" @click="addToSite(row)">设为站点歌单</el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>
      <MusicPreviewTable v-else :tracks="result.songs" />
      <div class="music-library-admin__footer">
        <span v-if="result.total">约 {{ result.total }} 条</span>
        <el-button v-if="hasMore" size="small" @click="handleSearch(false)">加载更多</el-button>
      </div>
    </div>

    <el-drawer v-model="preview.visible" :title="preview.title" :direction="isMobile ? 'btt' : 'rtl'"
               :size="isMobile ? '84dvh' : 'min(560px, 96%)'" append-to-body>
      <div v-loading="preview.loading">
        <MusicPreviewTable :tracks="preview.tracks" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="MusicLibrary">
import { musicPreview } from '@/utils/adminImage'
import feedback from '@/utils/feedback'
import { vAdminRadioHighlight } from '@/layout/components/adminRadioHighlight'
import MusicStatusCard from '../MusicStatusCard.vue'
import MusicPreviewTable from '../MusicPreviewTable.vue'
import { addSitePlaylist, previewLibraryPlaylist, searchLibrary } from '@/api/music/admin'
import { fetchMusicProviders } from '@/screen/entities/music/api'
import { useDevice } from '@/composables/useDevice'

const { isMobile } = useDevice()
const PAGE_SIZE = 30
const keyword = ref('')
const type = ref('song')
const provider = ref('')
const providerOptions = ref([])
const loading = ref(false)
const offset = ref(0)
const hasMore = ref(false)
const result = reactive({ type: 'song', total: 0, songs: [], playlists: [] })
const preview = reactive({ visible: false, loading: false, title: '', tracks: [] })

onMounted(() => {
  fetchMusicProviders().then((data) => {
    providerOptions.value = (data || []).filter((p) => p.capabilities?.includes('SEARCH'))
  }).catch(() => {})
})

async function handleSearch(reset) {
  if (!keyword.value) return
  if (reset) {
    offset.value = 0
    Object.assign(result, { type: type.value, total: 0, songs: [], playlists: [] })
  }
  loading.value = true
  try {
    const { data } = await searchLibrary({
      keyword: keyword.value, type: result.type, limit: PAGE_SIZE, offset: offset.value, provider: provider.value || undefined
    })
    result.songs.push(...(data?.songs || []))
    result.playlists.push(...(data?.playlists || []))
    result.total = data?.total || 0
    const received = (data?.songs?.length || 0) + (data?.playlists?.length || 0)
    offset.value += received
    hasMore.value = received === PAGE_SIZE && offset.value < result.total
  } finally {
    loading.value = false
  }
}

async function openPreview(row) {
  Object.assign(preview, { visible: true, loading: true, title: row.name, tracks: [] })
  try {
    const { data } = await previewLibraryPlaylist(row.id)
    preview.tracks = data?.tracks || []
  } finally {
    preview.loading = false
  }
}

async function addToSite(row) {
  const activeProvider = provider.value || 'netease'
  const rawId = row.id.startsWith(`${activeProvider}:`) ? row.id.slice(activeProvider.length + 1) : String(row.id)
  await addSitePlaylist({ provider: activeProvider, playlistId: rawId, sort: 100, enabled: 1, remark: '' })
  feedback.success(`「${row.name}」已加入站点歌单`)
}
</script>

<style scoped>
.music-library-admin__tip { color:var(--el-text-color-secondary);font-size:12px; }
.music-library-admin__cover { width:48px;height:48px;border-radius:6px; }
.music-library-admin__footer { display:flex;align-items:center;justify-content:space-between;margin-top:12px;color:var(--el-text-color-secondary);font-size:12px; }
</style>
