import { computed, onBeforeUnmount, ref, watch } from 'vue'

// WS 发送成功只表示入队。等待回合变化或拒绝帧，原样轮询不能解除锁。
export function useTurnAction(room, refresh, showError) {
  const acting = ref(false)
  let revision = 0
  let syncTimer, timeout
  const turn = computed(() => {
    const s = room.value
    return s && JSON.stringify([s.roomId, s.status, s.phase, s.roundNo, s.turnNo, s.moveCount,
      s.currentTurn, s.currentSeat, s.myTurn, s.myHand, s.bids?.length])
  })
  function reset() {
    revision++
    acting.value = false
    clearTimeout(syncTimer)
    clearTimeout(timeout)
  }
  watch(turn, reset, { flush: 'sync' })
  onBeforeUnmount(reset)

  async function submit(send, fallback, apply) {
    if (acting.value) return
    acting.value = true
    const ticket = ++revision
    try {
      if (send()) {
        if (ticket !== revision) return
        syncTimer = setTimeout(refresh, 650)
        timeout = setTimeout(() => {
          reset()
          showError('暂未收到确认，请核对局面后重试')
          refresh()
        }, 6500)
        return
      }
      const result = await fallback()
      if (ticket !== revision) return
      apply(result)
    } catch (error) {
      if (ticket === revision) showError(error?.message || '操作失败')
    }
    if (ticket === revision) reset()
  }
  return { acting, turn, submit, reset }
}
