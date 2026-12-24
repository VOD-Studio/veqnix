import { watch } from 'vue'
import { useImStore } from '@/screen/app/store/im'

export function useLiveImProfiles(userIds) {
  const im = useImStore()
  watch(userIds, (ids, _previous, onCleanup) => {
    onCleanup(im.trackProfileUsers(ids))
  }, { immediate: true })
  return (profile) => im.liveProfileFor(profile)
}
