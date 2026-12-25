import { computed, ref, shallowRef } from 'vue'
import { fetchImGroupBotCommands } from '@/screen/entities/im/api'
import { commandTrigger, matchCommands } from '@/screen/entities/im/commands'

/** 命令由机器人所在站点决定，隔一段时间重新查询。 */
const FRESH_MS = 5 * 60_000

/**
 * 输入框的 / 命令菜单：第一次输入 / 时查询本群其他站点机器人的命令，之后按输入筛选。
 *
 * @param groupId 当前群（getter），为空时不启用
 * @param bots    可用的其他站点机器人（getter）
 */
export function useBotCommands({ groupId, bots }) {
  const trigger = ref(null)
  const dismissedAt = ref(-1)
  const loaded = shallowRef({})
  const pending = new Set()

  const candidates = computed(() => {
    const commands = loaded.value[groupId()]?.commands
    if (!trigger.value || !commands || trigger.value.start === dismissedAt.value) return []
    return matchCommands(commands, bots(), trigger.value)
  })

  async function load(id) {
    if (pending.has(id) || Date.now() - (loaded.value[id]?.at || 0) < FRESH_MS) return
    pending.add(id)
    try {
      const commands = await fetchImGroupBotCommands(id)
      loaded.value = { ...loaded.value, [id]: { at: Date.now(), commands: commands || [] } }
    } catch {
      // 命令可以手动输入，取不到清单时不打断发言，下次输入 / 再试。
    } finally {
      pending.delete(id)
    }
  }

  function update(before, mentions) {
    trigger.value = groupId() && bots().length ? commandTrigger(before, mentions()) : null
    if (!trigger.value) dismissedAt.value = -1
    else load(groupId())
  }

  function dismiss() {
    dismissedAt.value = trigger.value?.start ?? -1
  }

  function reset() {
    trigger.value = null
    dismissedAt.value = -1
  }

  return { trigger, candidates, update, dismiss, reset }
}
