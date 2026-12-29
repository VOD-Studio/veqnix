import { computed, ref, watch } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import feedback from '@/utils/feedback'

// Lists contain display metadata only. Never persist private URLs, credentials or message content.
export function useCollection(name, limit = 100) {
  const auth = useAuthStore()
  const key = computed(() => 'veqnix:' + name + ':v1:' + (auth.userInfo?.userId || 'guest'))
  const items = ref([])
  watch(key, value => {
    try {
      const saved = JSON.parse(localStorage.getItem(value) || '[]')
      items.value = Array.isArray(saved) ? saved.filter(x=>x?.id && typeof x.title==='string').slice(0,limit) : []
    } catch { items.value = [] }
  }, {immediate:true, flush:'sync'})
  const has = id => items.value.some(x=>String(x.id)===String(id))
  function save(next) {
    try {
      localStorage.setItem(key.value, JSON.stringify(next))
      items.value = next
      return true
    } catch {
      feedback.warning('本机存储不可用，修改未保存')
      return false
    }
  }
  const without = id => items.value.filter(x=>String(x.id)!==String(id))
  const remove = id => save(without(id))
  const add = item => save([item,...without(item.id)].slice(0,limit))
  return { items, has, add, remove, clear:()=>save([]) }
}
