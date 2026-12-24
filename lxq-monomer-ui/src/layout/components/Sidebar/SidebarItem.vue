<template>
  <div v-if="!item.hidden" v-admin-popup-highlight>
    <template v-if="hasOneShowingChild(item.children, item) && (!onlyOneChild.children || onlyOneChild.noShowingChildren) && !item.alwaysShow">
      <app-link v-if="onlyOneChild.meta" :to="resolvePath(onlyOneChild.path, onlyOneChild.query)"
                :aria-label="sidebar ? onlyOneChild.meta.title : undefined" @keydown="onLinkKeydown" @click="onLinkClick">
        <el-menu-item :index="resolvePath(onlyOneChild.path)" :class="{ 'submenu-title-noDropdown': !isNest }">
          <svg-icon :icon-class="onlyOneChild.meta.icon || (item.meta && item.meta.icon)"/>
          <template #title><span class="menu-title" :title="hasTitle(onlyOneChild.meta.title)">{{ onlyOneChild.meta.title }}</span></template>
        </el-menu-item>
      </app-link>
    </template>

    <el-sub-menu v-else ref="subMenu" :index="resolvePath(item.path)" teleported
                 :tabindex="sidebar ? 0 : undefined" :aria-label="sidebar ? item.meta?.title : undefined"
                 :popper-class="sidebar ? `admin-sidebar-popper ${popperId}` : undefined"
                 @keydown.self="onSubMenuKeydown">
      <template v-if="item.meta" #title>
        <svg-icon :icon-class="item.meta && item.meta.icon" />
        <span class="menu-title" :title="hasTitle(item.meta.title)">{{ item.meta.title }}</span>
      </template>

      <sidebar-item
        v-for="(child, index) in item.children"
        :key="child.path + index"
        :is-nest="true"
        :item="child"
        :base-path="resolvePath(child.path)"
        class="nest-menu"
      />
    </el-sub-menu>
  </div>
</template>

<script setup>
import { useId } from 'vue'
import { isExternal } from '@/utils/validate'
import AppLink from './Link'
import { getNormalPath } from '@/utils/lxq'
import { vAdminPopupHighlight } from '../adminMenuHighlight'

const props = defineProps({
  // route object
  item: {
    type: Object,
    required: true
  },
  isNest: {
    type: Boolean,
    default: false
  },
  basePath: {
    type: String,
    default: ''
  }
})

const onlyOneChild = ref({})
const sidebar = inject('admin-sidebar-menu', null)
const parentMenu = inject('admin-sidebar-parent', null)
const subMenu = ref(null)
const popperId = `admin-sidebar-${useId()}`

function closeSubMenu() {
  sidebar.menuRef.value?.close(resolvePath(props.item.path))
  subMenu.value?.$el.focus({ preventScroll: true })
}

if (sidebar) provide('admin-sidebar-parent', closeSubMenu)

function onLinkKeydown(event) {
  if (!sidebar) return
  if ((event.key === 'Enter' || event.key === ' ') && event.target !== event.currentTarget) {
    event.preventDefault()
    event.target.click()
    return
  }
  if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    moveBetweenItems(event)
  } else if (parentMenu && (event.key === 'Escape' || event.key === 'ArrowLeft')) {
    event.preventDefault()
    event.stopPropagation()
    parentMenu()
  }
}

function onLinkClick(event) {
  if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
  if (sidebar?.isCollapse.value && event.detail === 0) parentMenu?.()
  sidebar?.navigate()
}

function moveBetweenItems(event) {
  const row = event.currentTarget.parentElement
  const items = Array.from(row.parentElement.children)
    .map(item => item.querySelector(':scope > a, :scope > .el-sub-menu[tabindex="0"]'))
    .filter(Boolean)
  if (items.length < 2) return
  event.preventDefault()
  const direction = event.key === 'ArrowDown' ? 1 : -1
  const next = (items.indexOf(event.currentTarget) + items.length + direction) % items.length
  items[next].focus()
}

async function onSubMenuKeydown(event) {
  if (!sidebar) return
  const menu = sidebar.menuRef.value
  const index = resolvePath(props.item.path)
  const opened = subMenu.value?.opened
  if (event.key === 'ArrowUp' || (event.key === 'ArrowDown' && !sidebar.isCollapse.value)) {
    moveBetweenItems(event)
    return
  }
  if (event.key === 'Escape' || event.key === 'ArrowLeft') {
    if (!opened && !parentMenu) return
    event.preventDefault()
    event.stopPropagation()
    if (opened) closeSubMenu()
    else parentMenu()
    return
  }
  if (!['Enter', ' ', 'ArrowRight', 'ArrowDown'].includes(event.key)) return
  event.preventDefault()
  event.stopPropagation()
  if (opened && (event.key === 'Enter' || event.key === ' ')) {
    closeSubMenu()
    return
  }
  if (!opened) menu?.open(index)
  await nextTick()
  const content = sidebar.isCollapse.value
    ? Array.from(document.getElementsByClassName(popperId)).find(element => element.classList.contains('el-popper'))
    : subMenu.value?.$el.querySelector('.el-menu--inline')
  content?.querySelector('a, .el-sub-menu[tabindex="0"]')?.focus({ preventScroll: true })
}

function hasOneShowingChild(children = [], parent) {
  if (!children) {
    children = []
  }
  const showingChildren = children.filter(item => {
    if (item.hidden) {
      return false
    }
    onlyOneChild.value = item
    return true
  })

  // When there is only one child router, the child router is displayed by default
  if (showingChildren.length === 1) {
    return true
  }

  // Show parent if there are no child router to display
  if (showingChildren.length === 0) {
    onlyOneChild.value = { ...parent, path: '', noShowingChildren: true }
    return true
  }

  return false
}

function resolvePath(routePath, routeQuery) {
  if (isExternal(routePath)) {
    return routePath
  }
  if (isExternal(props.basePath)) {
    return props.basePath
  }
  if (routeQuery) {
    let query = JSON.parse(routeQuery)
    return { path: getNormalPath(props.basePath + '/' + routePath), query: query }
  }
  return getNormalPath(props.basePath + '/' + routePath)
}

function hasTitle(title){
  if (title.length > 5) {
    return title
  } else {
    return ""
  }
}
</script>
