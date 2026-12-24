<template>
  <el-dropdown
    v-if="actions.length"
    :id="createTriggerId"
    ref="dropdown"
    class="admin-quick-create"
    trigger="click"
    placement="bottom-end"
    :show-arrow="false"
    popper-class="admin-quick-create-menu"
    @command="create"
  >
    <button ref="trigger" type="button" class="admin-quick-create-trigger" aria-label="新建"
            @keydown.esc="closeMenu">
      <el-icon aria-hidden="true"><Plus /></el-icon>
      <span>新建</span>
    </button>
    <template #dropdown>
      <div @keydown.esc.stop.prevent="closeMenu">
        <el-dropdown-menu class="admin-sliding-dropdown" v-sliding-highlight="adminDropdownHighlight">
          <el-dropdown-item v-for="action in actions" :key="action.id" :command="action.id" :icon="action.icon">
            {{ action.label }}
          </el-dropdown-item>
        </el-dropdown-menu>
      </div>
    </template>
  </el-dropdown>
</template>

<script setup>
import { Plus } from '@element-plus/icons-vue'
import { isNavigationFailure, NavigationFailureType, useRoute, useRouter } from 'vue-router'
import modal from '@/plugins/modal'
import usePermissionStore from '@/store/modules/permission'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { adminDropdownHighlight } from './adminMenuHighlight'
import { availableCreateActions, createQueryKey, createTriggerId } from './adminCreate'

const permissions = usePermissionStore()
const route = useRoute()
const router = useRouter()
const dropdown = ref(null)
const trigger = ref(null)
const actions = computed(() => availableCreateActions(permissions.defaultRoutes))

function closeMenu() {
  dropdown.value?.handleClose()
  trigger.value?.focus({ preventScroll: true })
}

async function create(id) {
  const action = actions.value.find(entry => entry.id === id)
  if (!action) return
  const currentPage = route.path === action.path
  trigger.value?.focus({ preventScroll: true })
  try {
    const result = await router[currentPage ? 'replace' : 'push']({
      path: action.path,
      query: { ...(currentPage ? route.query : {}), [createQueryKey]: id },
      hash: currentPage ? route.hash : undefined
    })
    if (isNavigationFailure(result, NavigationFailureType.aborted)) modal.msgError('暂时无法打开新建页面')
  } catch {
    modal.msgError('暂时无法打开新建页面')
  }
}
</script>

<style scoped>
.admin-quick-create-trigger {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  min-width: 36px;
  height: var(--admin-toolbar-control-size, 36px);
  padding-inline: 12px;
  border: 1px solid transparent;
  border-radius: 999px;
  background-color: var(--admin-header);
  color: var(--admin-text);
  font: inherit;
  font-size: 14px;
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
}

.admin-quick-create-trigger:hover,
.admin-quick-create-trigger[aria-expanded='true'] {
  border-color: var(--admin-divider);
  background-color: var(--admin-selected);
}

.admin-quick-create-trigger:focus-visible {
  outline: 2px solid var(--admin-accent);
  outline-offset: 2px;
}

.admin-quick-create-trigger .el-icon { font-size: 16px; }

@media (max-width: 540px) {
  .admin-quick-create-trigger { padding-inline: 0; }
  .admin-quick-create-trigger span { display: none; }
}
</style>

<style>
.admin-quick-create-menu.el-popper {
  min-width: 154px;
  overflow: hidden;
  border-radius: 13px;
}

.admin-quick-create-menu .el-dropdown-menu { padding: 5px; }

.admin-quick-create-menu .el-dropdown-menu__item {
  min-height: 36px;
  padding-inline: 10px;
  border-radius: 7px;
}

</style>
