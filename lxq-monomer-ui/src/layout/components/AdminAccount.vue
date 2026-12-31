<template>
  <el-dropdown ref="dropdown" class="admin-account" trigger="click" :placement="rail ? 'right-start' : 'bottom-end'"
               popper-class="admin-account-popper" @command="handleCommand">
    <button ref="trigger" type="button" class="admin-account__button" :class="{ 'is-rail': rail }"
            aria-label="账号菜单" :title="user.nickName || '账号菜单'" @keydown.esc="closeMenu">
      <YunduAvatar v-if="yundu" :src="user.avatar" :name="user.nickName || user.name" :size="36" />
      <img v-else :src="adminAvatar(user.avatar)" alt="" class="admin-account__avatar" />
      <span v-if="rail" class="admin-account__dot" aria-hidden="true" />
      <template v-else>
        <span class="admin-account__name">{{ user.nickName || '账号' }}</span>
        <el-icon aria-hidden="true"><ArrowDown /></el-icon>
      </template>
    </button>
    <template #dropdown>
      <div @keydown.esc.stop.prevent="closeMenu">
        <el-dropdown-menu class="admin-sliding-dropdown" v-sliding-highlight="adminDropdownHighlight">
          <el-dropdown-item command="profile">
            <YunduAvatar v-if="yundu" :src="user.avatar" :name="user.nickName || user.name" />
            {{ yundu ? '后台个人中心' : '个人中心' }}
          </el-dropdown-item>
          <el-dropdown-item v-if="yundu" command="space">我的空间</el-dropdown-item>
          <el-dropdown-item v-if="yundu" command="hr">招聘工作台</el-dropdown-item>
          <el-dropdown-item v-if="settings.showSettings" command="layout">布局设置</el-dropdown-item>
          <el-dropdown-item command="portal">打开门户</el-dropdown-item>
          <el-dropdown-item command="lock">锁定屏幕</el-dropdown-item>
          <el-dropdown-item divided command="logout">退出登录</el-dropdown-item>
        </el-dropdown-menu>
      </div>
    </template>
  </el-dropdown>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { adminAvatar } from '@/utils/adminImage'
import { ArrowDown } from '@element-plus/icons-vue'
import { ElMessageBox } from 'element-plus'
import useLockStore from '@/store/modules/lock'
import useSettingsStore from '@/store/modules/settings'
import useUserStore from '@/store/modules/user'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { adminDropdownHighlight } from './adminMenuHighlight'

defineProps({ rail: Boolean })
const emit = defineEmits(['setLayout'])
const route = useRoute()
const router = useRouter()
const yundu = useYundu()
const user = useUserStore()
const settings = useSettingsStore()
const dropdown = ref(null)
const trigger = ref(null)

function closeMenu() {
  dropdown.value?.handleClose()
  trigger.value?.focus({ preventScroll: true })
}

function handleCommand(command) {
  switch (command) {
    case 'profile': return router.push('/admin/user/profile')
    case 'layout': return emit('setLayout', trigger.value)
    case 'space': return router.push('/me')
    case 'hr': return router.push('/hr')
    case 'portal': return router.push('/')
    case 'lock':
      useLockStore().lockScreen(route.fullPath)
      return router.push('/lock')
    case 'logout':
      return ElMessageBox.confirm('确定注销并退出系统吗？', '退出登录', {
        confirmButtonText: '退出登录', cancelButtonText: '取消', type: 'warning'
      }).then(() => user.logOut()).then(() => {
        location.href = '/admin/index'
      }).catch(() => {})
  }
}
</script>

<style scoped>
.admin-account { color: inherit; flex: none; }

.admin-account__button {
  display: flex;
  align-items: center;
  gap: 6px;
  min-height: 40px;
  max-width: 160px;
  padding: 0 8px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: inherit;
  cursor: pointer;
}

.admin-account__button:not(.is-rail):hover { background: var(--admin-hover); }
.admin-account__button:focus-visible { outline: 2px solid var(--admin-accent); outline-offset: 2px; }
.admin-account__button.is-rail { position: relative; padding: 0; border-radius: 50%; }

.admin-account__avatar {
  width: 30px;
  height: 30px;
  flex: none;
  border-radius: 50%;
  object-fit: cover;
}

.is-rail .admin-account__avatar {
  width: 44px;
  height: 44px;
  padding: 2px;
  background: var(--admin-rail-active);
}

.admin-account__dot {
  position: absolute;
  right: 1px;
  bottom: 1px;
  width: 11px;
  height: 11px;
  border: 2px solid var(--admin-rail);
  border-radius: 50%;
  background: #4eb599;
}

.admin-account__name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-weight: 600; }

@media (max-width: 767px) {
  .admin-account__name { display: none; }
  .is-rail .admin-account__avatar { width: 36px; height: 36px; }
}
</style>
