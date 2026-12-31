<template>
  <header ref="headerRef" class="site-header" :class="{ 'site-header--auth': authPage, 'site-header--has-dock': showPhoneDock }"
          :data-compact="!theme.isCloud && !yundu && !isPhone && compact && !authPage && !activeMenu">
    <div v-show="!isPhone || !ownBar" class="site-header__bar" :class="{ 'is-sky': transparentBar }">
    <div class="site-header__inner">
      <div class="site-header__workspace">
        <router-link v-if="yundu" to="/" class="yd-brand" aria-label="云门户首页">
          <img src="/images/yundu/cat.svg" alt="" width="46" height="38" /><span>云门户</span>
        </router-link>
        <router-link v-else-if="cloudDesktop" to="/" class="cloud-brand" aria-label="云门户首页">
          <img src="/images/cloud/mark.svg" width="44" height="44" alt="" />
          <span>云门户</span>
        </router-link>
        <button v-else-if="appBack" type="button" class="android-back" aria-label="返回" @click="returnFromService">
          <AppIcon name="arrow-left" :size="22" />{{ phoneTitle }}
        </button>
        <span v-else-if="isPhone && !authPage && !phoneServiceActive" class="site-header__brand site-header__phone-title">
          <img v-if="theme.isCloud" src="/images/cloud/mark.svg" width="33" height="33" alt="" />
          <AppLogo v-else-if="!inApp && route.name === 'Home'" class="site-header__mark" :size="24" alt="" />
          {{ phoneTitle }}
        </span>
        <router-link v-else to="/" class="site-header__brand" aria-label="返回首页">
          <AppIcon v-if="isPhone && (phoneServiceActive || (inApp && authPage))" name="arrow-left" :size="18" />
          <AppLogo v-else class="site-header__mark" :size="28" alt="" />
          <span v-if="isPhone" class="site-header__phone-title">{{ phoneTitle }}</span>
          <span v-if="!isPhone" class="site-header__workspace-name">云门户</span>
        </router-link>
        <button
          v-if="!authPage && !inApp && !theme.isCloud && !yundu"
          ref="switcherButton"
          type="button"
          class="site-header__switcher-btn"
          aria-label="切换工作空间"
          :aria-expanded="switcherOpen"
          :aria-controls="switcherOpen ? 'site-workspaces' : undefined"
          @click="toggleMenu('switcher')"
        >
          <AppIcon name="chevron-down" :size="14" />
        </button>

        <Transition name="site-header-float" @before-leave="disablePanel">
        <div v-if="switcherOpen" id="site-workspaces" ref="switcherPanel" class="site-header__switcher-menu" data-side="bottom"
             v-sliding-highlight="{ items: '.site-header__switcher-item' }">
          <div class="site-header__switcher-label">工作空间</div>
          <router-link to="/" class="site-header__switcher-item is-active" @click="closeHeaderMenus(true)">
            <AppIcon name="home" :size="14" />
            <span>云门户</span>
            <span class="site-header__current-tag">当前</span>
          </router-link>
          <router-link to="/hr" class="site-header__switcher-item" @click="closeHeaderMenus(true)">
            <AppIcon name="users" :size="14" />
            <span>招聘工作台</span>
          </router-link>
          <router-link to="/admin" class="site-header__switcher-item" @click="closeHeaderMenus(true)">
            <AppIcon name="chart" :size="14" />
            <span>平台管理后台</span>
          </router-link>
        </div>
        </Transition>
      </div>

      <div class="site-header__center" v-sliding-highlight="mainHighlight">
        <nav v-if="yundu && !authPage && isWide" class="yd-links" aria-label="主导航">
          <router-link v-for="item in yunduTabs.slice(0,4)" :key="item.name" :to="item.path" :aria-current="isActive(item) ? 'page' : undefined">
            {{ item.title }}<b v-if="item.name === 'PortalChat' && im.unreadTotal" class="yd-dot">{{ unreadBadge }}</b>
          </router-link>
        </nav>
        <nav v-else-if="cloudDesktop" class="cloud-nav" aria-label="主导航">
          <router-link v-for="item in cloudMain" :key="item.name" :to="item.path"
                       :aria-current="isActive(item) ? 'page' : undefined">
            <CloudGlyph :name="item.name" :size="25" />{{ item.title }}
            <span v-if="item.name === 'PortalChat' && im.unreadTotal" class="cloud-nav__count">{{ unreadBadge }}</span>
            <svg v-if="isActive(item)" class="cloud-nav__mark" viewBox="0 0 42 9" aria-hidden="true">
              <path d="M3 6Q18 1 39 5" fill="none" stroke="currentColor" stroke-width="4" stroke-linecap="round" />
            </svg>
          </router-link>
        </nav>
        <nav v-else-if="!authPage && isWide && !theme.isCloud" class="site-header__nav" aria-label="主导航">
          <div ref="segmented" class="site-header__segmented">
            <span class="site-header__indicator" aria-hidden="true"></span>
            <router-link v-for="item in primaryNav" :key="item.name" :to="item.path" class="site-header__nav-item"
                         :class="{ 'is-active': isActive(item) }" :aria-current="isActive(item) ? 'page' : undefined">
              <AppIcon :name="item.icon" :size="15" />
              <span>{{ item.title }}</span>
              <span v-if="item.name === 'PortalChat' && im.unreadTotal" class="site-header__unread-dot">{{ unreadBadge }}</span>
            </router-link>
          </div>
        </nav>
        <button v-if="!authPage" ref="navigationButton" class="site-header__menu-button" type="button"
                :class="{ 'is-active': menuActive }" :aria-current="menuActive ? 'true' : undefined"
                :aria-expanded="mobileOpen" :aria-label="isWide || cloudDesktop || (theme.isCloud && showPhoneDock) ? '更多服务' : mobileOpen ? '关闭导航' : '打开导航'"
                :aria-controls="navigationId" @click="toggleMenu('navigation', $event)">
          <template v-if="yundu">
            <template v-if="isWide">探索</template>
            <AppIcon :name="mobileOpen ? 'close' : isWide ? 'chevron-down' : 'menu'" :size="isWide ? 15 : 21" />
          </template>
          <template v-else-if="cloudDesktop">
            更多<AppIcon :name="mobileOpen ? 'chevron-up' : 'chevron-down'" :size="16" />
          </template>
          <template v-else>
            <CloudGlyph v-if="theme.isCloud && !mobileOpen" name="grid" :size="24" />
            <AppIcon v-else :name="mobileOpen ? 'close' : isPhone || isWide ? 'grid' : 'menu'" :size="isPhone ? 20 : 16" />
            <span v-if="isWide">更多</span>
          </template>
        </button>
        <button v-if="auth.isLoggedIn && !authPage" type="button" class="site-header__assistant"
                aria-label="打开小云智能助手" aria-haspopup="dialog" @click="assistantToggle.emit()">
          <AppIcon name="sparkles" :size="18" />
        </button>
        <SiteCommandPalette />
      </div>

      <div class="site-header__actions">
        <DownloadEntry v-if="!yundu && !inApp && !staffLogin && !isPhone" :compact="!wideDesktop" />
        <button type="button" class="site-header__bell-btn site-header__theme-control"
                :class="{ 'cloud-appearance': theme.isCloud && route.name === 'Home' }"
                :aria-label="themeButtonLabel" :title="themeButtonLabel" @click="togglePortalTheme">
          <AppIcon :key="theme.theme" :name="appTheme ? (appTheme.isDark ? 'sun' : 'moon') : theme.isCloud || yundu ? (theme.isDark ? 'sun' : 'moon') : theme.isInk ? 'moon' : 'sun'" :size="theme.isCloud ? 20 : 17" />
        </button>
        <div v-if="auth.isLoggedIn && !authPage" class="site-header__bell-wrapper">
          <button
            ref="notifyButton"
            type="button"
            class="site-header__bell-btn"
            :aria-label="notifyBadge ? `站内通知，${notifyBadge} 条未读` : '站内通知'"
            :aria-expanded="notifyOpen"
            :aria-controls="notifyOpen ? 'site-header-notifications' : undefined"
            @click="toggleMenu('notify')"
          >
            <CloudGlyph v-if="theme.isCloud" name="bell" :size="23" />
            <AppIcon v-else name="bell" :size="16" />
            <span v-if="notifyBadge" class="site-header__unread-dot site-header__notify-badge" aria-hidden="true">
              {{ notifyBadge }}
            </span>
          </button>

          <Transition name="site-header-float" @before-leave="disablePanel">
          <section v-if="notifyOpen" id="site-header-notifications" ref="notifyPanel" class="site-header__notify-panel" data-side="bottom" aria-label="站内通知">
            <div class="site-header__notify-head">
              <h2>站内通知</h2>
              <button
                type="button"
                class="site-header__notify-readall"
                :disabled="!notify.unreadCount || updatingReadAll"
                @click="markAllNotificationsRead"
              >
                {{ updatingReadAll ? '更新中…' : '全部已读' }}
              </button>
            </div>
            <div class="site-header__notify-list" :aria-busy="notify.loading"
                 v-sliding-highlight="{ items: '.site-header__notify-item', selected: '.site-header__notify-item.is-expanded' }">
              <p v-if="notify.loading && !notify.loaded" class="site-header__notify-empty" role="status">通知同步中…</p>
              <button
                v-for="item in notify.items"
                :key="item.id"
                type="button"
                class="site-header__notify-item"
                :class="{ 'is-unread': !item.read, 'is-expanded': expandedNotifyId === item.id }"
                :aria-expanded="notificationDestination(item) ? undefined : expandedNotifyId === item.id"
                @click="handleNotifyClick(item)"
              >
                <span class="site-header__notify-body">
                  <span class="site-header__notify-item-title">
                    <strong>{{ item.title }}</strong>
                    <span v-if="!item.read" class="site-header__notify-unread">未读</span>
                  </span>
                  <small>{{ item.content }}</small>
                  <time>{{ formatNotifyTime(item.createTime) }}</time>
                  <!-- 详情：字段级变更明细（旧值 → 新值） -->
                  <span v-if="expandedNotifyId === item.id" class="site-header__notify-changes">
                    <span
                      v-for="change in item.changes"
                      :key="change.label"
                      class="site-header__notify-change"
                    >
                      <span class="site-header__change-label">{{ change.label }}</span>
                      <span class="site-header__change-values">
                        <span class="site-header__change-old">{{ change.oldValue }}</span>
                        <span class="site-header__change-arrow">→</span>
                        <span class="site-header__change-new">{{ change.newValue }}</span>
                      </span>
                    </span>
                    <span v-if="!item.changes?.length" class="site-header__notify-changes-empty">该操作无字段级明细</span>
                  </span>
                  <span v-else class="site-header__notify-hint">
                    {{ notificationDestination(item)?.label || '查看明细' }}
                  </span>
                </span>
              </button>
              <p v-if="notify.listError" class="site-header__notify-empty" role="status">{{ notify.listError }}</p>
              <p v-else-if="notify.loaded && !notify.items.length && !notify.loading" class="site-header__notify-empty">
                暂无通知
              </p>
            </div>
            <button
              v-if="notify.hasMore || notify.listError"
              type="button"
              class="site-header__notify-more"
              :class="{ 'tech-loading tech-loading--inline': notify.loading }"
              :disabled="notify.loading"
              @click="loadNotifications(!notify.loaded)"
            >
              {{ notify.loading ? '通知同步中…' : notify.listError ? '重新加载' : '加载更多' }}
            </button>
          </section>
          </Transition>
        </div>

        <!-- 用户态菜单 -->
        <div v-if="auth.isLoggedIn && (!inApp || !isPhone || showProfileGuide)" class="site-header__profile-wrapper">
          <button
            type="button"
            class="site-header__profile-btn"
            ref="userMenuButton"
            :aria-label="`${profileLabel}，用户账户菜单`"
            :aria-expanded="userMenuOpen"
            :aria-controls="userMenuOpen ? 'site-account' : undefined"
            :aria-describedby="showProfileGuide ? 'profile-guide-menu-hint' : undefined"
            @click="toggleMenu('profile')"
          >
            <AppAvatar :name="profileLabel" :src="auth.userInfo?.avatar || ''" :size="yundu ? (isPhone ? 32 : 38) : cloudDesktop ? 35 : 28" />
            <AppIcon v-if="yundu && !isPhone" name="chevron-down" :size="14" />
            <span class="site-header__profile-name">{{ profileLabel }}</span>
          </button>

          <WelcomeGuideBubble v-if="showProfileGuide" floating :title="'欢迎，' + profileLabel"
                              hint-id="profile-guide-menu-hint" :hint="profileGuideHint"
                              @dismiss="dismissProfileGuide">
            <router-link :to="{ name: 'UserCenter' }" class="profile-guide__next">前往个人空间</router-link>
          </WelcomeGuideBubble>

          <Transition name="site-header-float" @before-leave="disablePanel">
          <div v-if="userMenuOpen" id="site-account" ref="profilePanel" class="site-header__profile-menu" data-side="bottom"
               v-sliding-highlight="{ items: '.site-header__menu-item:not(:disabled)' }">
            <div class="site-header__profile-info">
              <AppAvatar v-if="yundu" :name="profileLabel" :src="auth.userInfo?.avatar || ''" :size="42" />
              <strong>{{ profileLabel }}</strong>
              <small v-if="auth.userInfo?.userName">{{ auth.userInfo.userName }}</small>
            </div>
            <div class="site-header__menu-divider"></div>
            <router-link to="/me" class="site-header__menu-item" @click="closeHeaderMenus(true)">
              <AppIcon name="user" :size="14" />
              <span>个人空间</span>
            </router-link>
            <router-link v-if="yundu" to="/admin" class="site-header__menu-item" @click="closeHeaderMenus(true)">
              <AppIcon name="dashboard" :size="16" />管理后台
            </router-link>
            <router-link v-if="yundu && route.name !== 'Home'" to="/hr" class="site-header__menu-item" @click="closeHeaderMenus(true)">
              <AppIcon name="briefcase" :size="16" />招聘工作台
            </router-link>
            <router-link v-if="!yundu || route.name !== 'Home'" to="/my-resumes" class="site-header__menu-item" @click="closeHeaderMenus(true)">
              <AppIcon name="file" :size="14" />
              <span>我的简历</span>
            </router-link>
            <button type="button" class="site-header__menu-item" @click="openSystemSettings">
              <AppIcon name="settings" :size="14" />
              <span>系统设置</span>
            </button>
            <div class="site-header__menu-divider"></div>
            <button :disabled="signingOut" type="button" class="site-header__menu-item is-danger" @click="handleLogout">
              <AppIcon name="logout" :size="14" />
              <span>{{ signingOut ? '正在退出…' : '退出登录' }}</span>
            </button>
          </div>
          </Transition>
        </div>
        <router-link v-else-if="!authPage && !auth.isLoggedIn" class="site-header__sign-in" :to="loginLocation" aria-label="登录">
          <AppIcon name="user" :size="17" /><span>登录</span>
        </router-link>
      </div>
    </div>
    </div>

    <nav v-if="showPhoneDock" class="site-header__dock" aria-label="手机快捷导航"
         v-sliding-highlight="{ items: '.site-header__dock-item', pointer: !inApp, selected: '.site-header__dock-item[aria-current]' }">
      <svg v-if="inApp" aria-hidden="true" width="0" height="0" style="position: absolute">
        <defs>
          <linearGradient id="portal-dock-tint" x1="0" y1="0" x2=".75" y2="1">
            <stop stop-color="var(--dock-light)" />
            <stop offset="1" stop-color="var(--brand)" />
          </linearGradient>
        </defs>
      </svg>
      <router-link v-for="item in dockTabs" :key="item.name" :to="item.path" class="site-header__dock-item" @click.capture="repeatTab(item, $event)"
                   :class="{ 'is-active': isActive(item) }" :aria-label="item.label || item.title" :aria-current="isActive(item) ? 'page' : undefined">
        <DockIcon v-if="inApp" :tab="item.name" :active="isActive(item)" />
        <CloudGlyph v-else-if="theme.isCloud" :name="item.name" :size="27" />
        <AppAvatar v-else-if="yundu && item.name === 'UserCenter' && auth.isLoggedIn" :name="profileLabel" :src="auth.userInfo?.avatar || ''" :size="23" />
        <AppIcon v-else :name="item.icon" :size="23" />
        <span>{{ item.title }}</span>
        <b v-if="item.name === 'PortalChat' && im.unreadTotal" class="site-header__unread-dot">{{ unreadBadge }}</b>
      </router-link>
    </nav>

    <div v-if="mobileOpen && showPhoneDock && !inApp" class="site-header__scrim" aria-hidden="true"></div>
    <Transition v-if="inApp && isPhone" name="service-panel" @before-leave="disablePanel" @after-leave="restoreServiceFocus">
      <div v-if="mobileOpen" ref="navigationPanel" class="site-header__mobile service-panel">
        <AndroidServices ref="services" :appearance="themeOpen" :with-tabs="!showPhoneDock"
                         :is-active="isActive" :unread="unreadBadge"
                         @close="closeHeaderMenus(true)" @appearance="openAppearance" @back="closeAppearance"
                         @settings="openSystemSettings" @assistant="closeHeaderMenus(true); assistantToggle.emit()" />
      </div>
    </Transition>
    <Transition v-else name="site-header-float" @before-leave="disablePanel">
    <div v-if="mobileOpen" :key="activeMenu" ref="navigationPanel" class="site-header__mobile"
         :id="navigationId" :role="themeOpen ? 'region' : undefined" :aria-label="themeOpen ? '外观设置' : undefined"
         :class="{ 'is-above-dock': showPhoneDock, 'is-anchored': Boolean(moreMenuStyle), 'cloud-menu': cloudDesktop }"
         :style="moreMenuStyle"
         :data-side="showPhoneDock ? 'top' : 'bottom'">
      <template v-if="themeOpen">
        <button ref="appearanceBack" type="button" class="site-header__mobile-theme" @click="closeAppearance">
          <AppIcon name="arrow-left" :size="15" />返回服务
        </button>
        <ThemePreferences />
        <button v-if="motionPreference !== 'reduce'" type="button" class="site-header__mobile-theme" @click="theme.toggleAmbient()">
          <AppIcon :name="theme.ambientPaused ? 'play' : 'pause'" :size="16" />
          {{ theme.ambientPaused ? '恢复背景动效' : '暂停背景动效' }}
        </button>
        <label v-if="route.name === 'Home' && theme.isInk" class="site-header__decoration">
          季节装饰
          <select :value="theme.decoration" @change="theme.setDecoration($event.target.value)">
            <option value="auto">自动</option>
            <option value="on">开启</option>
            <option value="off">关闭</option>
          </select>
        </label>
      </template>
      <template v-else-if="cloudDesktop">
        <nav class="cloud-menu__services" aria-label="全部服务">
          <router-link v-for="item in cloudDirectory" :key="item.name" :to="item.path"
                       :aria-current="isActive(item) ? 'page' : undefined" @click="closeHeaderMenus(true)">
            <CloudGlyph :name="item.name" :size="45" />
            {{ item.title }}
          </router-link>
        </nav>
        <div class="cloud-menu__links">
          <router-link to="/hr" @click="closeHeaderMenus(true)"><AppIcon name="users" :size="17" />招聘工作台</router-link>
          <router-link to="/admin" @click="closeHeaderMenus(true)"><AppIcon name="dashboard" :size="17" />平台管理后台</router-link>
          <button type="button" @click="openSystemSettings"><AppIcon name="settings" :size="17" />系统设置</button>
          <button ref="appearanceButton" type="button" @click="openAppearance"><AppIcon name="palette" :size="17" />外观设置</button>
        </div>
      </template>
      <template v-else>
      <nav class="site-header__mobile-nav" :aria-label="isWide || (theme.isCloud && showPhoneDock) ? '更多服务' : '移动端导航'"
           v-sliding-highlight="{ items: 'a', selected: 'a[aria-current]' }">
        <router-link
          v-for="item in menuLinks"
          :aria-label="item.label"
          :key="item.name"
          :to="item.path"
          :class="{ 'is-active': isActive(item) }"
          :aria-current="isActive(item) ? 'page' : undefined"
          @click="closeHeaderMenus(true)"
        >
          <span class="site-header__mobile-title">
            <CloudGlyph v-if="theme.isCloud" :name="item.name" :size="27" />
            <AppIcon v-else-if="(inApp || yundu) && item.icon" :name="item.icon" :size="19" />
            {{ item.title }}
            <b v-if="item.name === 'PortalChat' && im.unreadTotal" class="site-header__unread-dot">
              {{ unreadBadge }}
            </b>
          </span>
          <AppIcon name="arrow-right" :size="14" />
        </router-link>
      </nav>
      <template v-if="!isWide || yundu">
        <nav v-if="!inApp" class="site-header__mobile-nav site-header__mobile-workspaces" aria-label="工作空间"
             v-sliding-highlight="{ items: 'a' }">
          <router-link to="/download" @click="closeHeaderMenus(true)"><span>安卓版下载</span><AppIcon name="download" :size="16" /></router-link>
          <router-link v-if="!yundu || route.name !== 'Home'" to="/hr" @click="closeHeaderMenus(true)"><span>招聘工作台</span><AppIcon name="arrow-right" :size="14" /></router-link>
          <router-link to="/admin" @click="closeHeaderMenus(true)"><span>平台管理后台</span><AppIcon name="arrow-right" :size="14" /></router-link>
        </nav>
      </template>
      <button v-if="isPhone && auth.isLoggedIn" type="button" class="site-header__mobile-theme site-header__mobile-assistant"
              aria-haspopup="dialog" @click="closeHeaderMenus(true); assistantToggle.emit()">
        <AppIcon name="sparkles" :size="17" />小云悬浮助手
      </button>
      <button v-if="!isWide" class="site-header__mobile-theme" type="button" @click="openSystemSettings">
        <AppIcon name="settings" :size="17" />系统设置
      </button>
      <button ref="appearanceButton" type="button" class="site-header__mobile-theme" @click="openAppearance">
        <AppIcon :name="theme.isTech ? 'sun' : 'moon'" :size="17" />外观设置
      </button>
      <nav v-if="inApp" class="site-header__mobile-nav site-header__mobile-workspaces" aria-label="服务与隐私">
        <a href="/privacy"><AppIcon name="lock" :size="18" />隐私政策</a><a href="/terms"><AppIcon name="file" :size="18" />用户服务协议</a>
      </nav>
      <button v-if="inApp" type="button" class="site-header__mobile-theme" @click="closeHeaderMenus(true); checkUpdate()">
        <AppIcon name="refresh" :size="17" />关于云门户 · 检查更新
      </button>
      </template>
    </div>
    </Transition>
    <SiteSettingsDrawer v-if="!appMenu" />
  </header>
</template>

<script setup>
import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import DownloadEntry from '@/screen/features/download/DownloadEntry.vue'
import DockIcon from './DockIcon.vue'
import AndroidServices from './AndroidServices.vue'
import { checkUpdate, inApp } from '@/screen/shared/native'
import { phoneTabs, phoneServices } from '@/screen/shared/data/mobileNav'
import feedback from '@/utils/feedback'
import { computed, inject, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useEventBus, useMediaQuery, usePreferredReducedMotion, useWindowScroll } from '@vueuse/core'
import { isNavigationFailure, loadRouteLocation, NavigationFailureType, useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useNotifyStore } from '@/screen/app/store/notify'
import { useSitePreferencesStore } from '@/screen/app/store/sitePreferences'
import { useThemeStore } from '@/screen/app/store/theme'
import { logout } from '@/screen/entities/auth/api'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { useScrollCompact } from '@/screen/shared/composables/useScrollCompact'
import { isPortalNavigationPending } from '@/screen/shared/utils/portalRouteProgress'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import CloudGlyph from './CloudGlyph.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import ThemePreferences from '@/screen/shared/ui/ThemePreferences.vue'
import SiteCommandPalette from './SiteCommandPalette.vue'
import SiteSettingsDrawer from './SiteSettingsDrawer.vue'
import WelcomeGuideBubble from '@/screen/features/user-auth/WelcomeGuideBubble.vue'
import { useProfileGuide } from '@/screen/features/user-auth/profileGuide'

const props = defineProps({
  authPage: { type: Boolean, default: false },
  ownBar: Boolean,
  workspacePage: { type: Boolean, default: false },
  hideDock: { type: Boolean, default: false }
})

const mainHighlight = {
  items: '.site-header__nav-item, .site-header__menu-button',
  selected: '.site-header__nav-item[aria-current], .site-header__menu-button[aria-current]'
}

import { useYundu } from '@/screen/shared/theme/yundu'
const yundu = useYundu()
const primaryNav = [
  { name: 'Home', path: '/', title: '首页', icon: 'home' },
  { name: 'PortalForum', path: '/forum', title: '门户论坛', short: '论坛', icon: 'file' },
  { name: 'AiAssistant', path: '/assistant', title: '智能问数', short: '问数', icon: 'sparkles' },
  { name: 'PortalChat', path: '/chat', title: '即时协作', short: '协作', icon: 'message' },
  { name: 'PositionList', path: '/jobs', title: '机会刊', short: '职位', icon: 'briefcase' }
]

const secondaryNav = [
  { name: 'PortalGame', path: '/game', title: '游戏中心' },
  { name: 'PortalMusic', path: '/music', title: '云音乐' },
  { name: 'Subscribe', path: '/subscribe', title: '生活早报' },
  { name: 'ProgressQuery', path: '/progress', title: '流程查询' }
]

const allNav = [...phoneServices, ...phoneTabs]
const wideDesktop = useMediaQuery('(min-width: 1180px)')
const cloudLinks = Object.fromEntries(allNav.map(item => [item.name, item]))
const cloudTabs = ['Home', 'PortalChat', 'PortalForum', 'AiAssistant', 'UserCenter'].map(name => cloudLinks[name])
const cloudDirectory = [
  'PortalChat', 'PortalForum', 'AiAssistant',
  'PortalMusic', 'PortalGame', 'Subscribe',
  'PositionList', 'MyResumes', 'ProgressQuery'
].map(name => cloudLinks[name])
const cloudDesktop = computed(() => theme.isCloud && !isPhone.value)
const cloudMain = computed(() => {
  const items = cloudTabs.slice(0, 4)
  if (isWide.value) items.push(cloudLinks.PortalMusic, cloudLinks.PortalGame)
  if (wideDesktop.value) items.push(cloudLinks.PositionList)
  return items
})
const yunduTabs = ['Home', 'PortalForum', 'PortalChat', 'AiAssistant', 'UserCenter'].map(name =>
  name === 'PortalChat' ? { ...cloudLinks[name], title: '消息' } : cloudLinks[name])
const dockTabs = computed(() => yundu.value ? yunduTabs : theme.isCloud ? cloudTabs : phoneTabs)
const cloudServices = allNav.filter(item => !cloudTabs.includes(item))
const menuLinks = computed(() => {
  if (yundu.value) {
    const items = ['PortalMusic', 'PortalGame', 'Subscribe'].map(name => cloudLinks[name])
    if (route.name !== 'Home') items.push(cloudLinks.PositionList, cloudLinks.MyResumes, cloudLinks.ProgressQuery)
    return isWide.value || showPhoneDock.value ? items : [...yunduTabs, ...items]
  }
  if (theme.isCloud) return showPhoneDock.value ? cloudServices : allNav
  return isWide.value ? secondaryNav : showPhoneDock.value ? phoneServices : allNav
})
const phoneServiceActive = computed(() => (theme.isCloud ? cloudServices : phoneServices).some(isActive))
const staffLogin = computed(() => props.authPage && /^\/(admin|hr)(\/|$)/.test(String(route.query.redirect || '')))

const route = useRoute()
const router = useRouter()
const more = useEventBus('portal:more')
let homeTrigger
more.on((trigger) => {
  homeTrigger = trigger
  toggleMenu('navigation')
})
const assistantToggle = useEventBus('portal:assistant-toggle')
const auth = useAuthStore()
const im = useImStore()
const notify = useNotifyStore()
const sitePrefs = useSitePreferencesStore()
const theme = useThemeStore()
const appMenu = inject('vx-menu', null)
const appTheme = inject('vx-appearance', null)

function openSystemSettings() {
  closeHeaderMenus(true)
  if (appMenu) return router.push('/me?tab=settings')
  sitePrefs.openSettings()
}
const motionPreference = usePreferredReducedMotion()
const isWide = useMediaQuery('(min-width: 980px)')
const isPhone = useMediaQuery('(max-width: 767px)')
const scrollY = inApp ? useWindowScroll().y : null
const transparentBar = computed(() => inApp && isPhone.value && scrollY.value <= 8 &&
  (phoneServiceActive.value || ['Home', 'PortalGame', 'PortalForum'].includes(route.name) || (route.name === 'UserCenter' && !route.query.tab)))
// 牌桌底部是手牌和应答按钮，手机改用顶部菜单，避免浮动导航遮挡。
const appBack = computed(() => inApp && isPhone.value && phoneServiceActive.value && !props.authPage)
function returnFromService() {
  if (history.state?.back) router.back()
  else router.replace('/')
}
const cloudTitle = computed(() => allNav.find(item => item.name === route.name)?.title || route.meta.title || '云门户')
const phoneTitle = computed(() => {
  if (theme.isCloud) return cloudTitle.value
  if (route.name === 'Home' || props.authPage) return '云门户'
  return [...phoneTabs, ...phoneServices].find(isActive)?.title || '云门户'
})
const showPhoneDock = computed(() => !props.hideDock && isPhone.value && !props.authPage && !props.workspacePage
  && !route.path.startsWith('/game/mahjong/room/')
  && !route.path.startsWith('/game/werewolf/room/'))

// 先让首屏绘制。空闲时逐个加载底栏路由代码，不挂载页面，也不触发业务请求。
if (inApp && window.requestIdleCallback) {
  watch([showPhoneDock, () => auth.isLoggedIn], ([visible, loggedIn], _, onCleanup) => {
    if (!visible) return
    const pending = phoneTabs.map(tab => router.resolve(tab.path))
      .filter(target => target.path !== route.path && (loggedIn || !target.meta.requiresAuth))
    let stopped = false
    let idle
    function schedule() {
      if (stopped || !pending.length) return
      idle = window.requestIdleCallback(async () => {
        const network = navigator.connection
        if (document.hidden || !navigator.onLine || network?.saveData ||
            ['slow-2g', '2g', '3g'].includes(network?.effectiveType)) return
        try {
          await loadRouteLocation(pending.shift())
          schedule()
        } catch { /* 预加载失败时停止，保留正常导航的加载和报错流程。 */ }
      })
    }
    const timer = window.setTimeout(schedule, 600)
    onCleanup(() => {
      stopped = true
      window.clearTimeout(timer)
      if (idle != null) window.cancelIdleCallback(idle)
    })
  }, { immediate: true })
}

const compact = useScrollCompact()

const headerRef = ref(null)
const segmented = ref(null)
const switcherPanel = ref(null)
const switcherButton = ref(null)
const navigationPanel = ref(null)
const services = ref(null)
let serviceTrigger
const navigationButton = ref(null)
const moreMenuLeft = ref(null)
const moreMenuStyle = computed(() => (
  (isWide.value || cloudDesktop.value) && !showPhoneDock.value && moreMenuLeft.value != null
    ? { left: `${moreMenuLeft.value}px`, right: 'auto' }
    : undefined
))
const appearanceButton = ref(null)
const appearanceBack = ref(null)
const profilePanel = ref(null)
const userMenuButton = ref(null)
const profileLabel = computed(() => auth.displayName || '个人空间')
const notifyPanel = ref(null)
const notifyButton = ref(null)

const activeMenu = ref('')
const { stage: profileGuideStage, providerName: guideProvider, dismiss: dismissProfileGuide } = useProfileGuide()
const profileGuideHint = computed(() => {
  const next = '进入个人空间修改资料，也可以在账户安全管理登录方式。'
  return guideProvider.value ? `你已通过 ${guideProvider.value} 登录。${next}` : next
})
const showProfileGuide = computed(() => profileGuideStage.value === 'space' && !props.authPage
  && route.name !== 'UserCenter' && !activeMenu.value)
const themeOpen = computed(() => activeMenu.value === 'theme')
const mobileOpen = computed(() => activeMenu.value === 'navigation' || themeOpen.value)
const navigationId = computed(() => mobileOpen.value ? (themeOpen.value ? 'site-appearance' : 'site-more-services') : undefined)
const switcherOpen = computed(() => activeMenu.value === 'switcher')
const userMenuOpen = computed(() => activeMenu.value === 'profile')
const notifyOpen = computed(() => activeMenu.value === 'notify')
const menuParts = {
  switcher: { panel: switcherPanel, trigger: switcherButton },
  navigation: { panel: navigationPanel, trigger: navigationButton },
  theme: { panel: navigationPanel, trigger: navigationButton },
  profile: { panel: profilePanel, trigger: userMenuButton },
  notify: { panel: notifyPanel, trigger: notifyButton }
}
const signingOut = ref(false)
/** 当前展开详情的通知 ID（面板内点击切换） */
const expandedNotifyId = ref(null)
const updatingReadAll = ref(false)
let openingNotification = false

const unreadBadge = computed(() => im.unreadTotal > 99 ? '99+' : im.unreadTotal)
const secondaryActive = computed(() => secondaryNav.some(isActive))
const menuActive = computed(() => cloudDesktop.value
  ? !cloudMain.value.some(isActive) && cloudDirectory.some(isActive)
  : isPhone.value ? phoneServiceActive.value : secondaryActive.value)
// 站内通知未读（与上方 IM 私信未读是两个独立角标）
const notifyBadge = computed(() => notify.unreadCount > 99 ? '99+' : notify.unreadCount)
const themeButtonLabel = computed(() => appTheme ? (appTheme.isDark ? '切换为浅色模式' : '切换为深色模式') : theme.isCloud || yundu.value
  ? (theme.isDark ? '切换为浅色模式' : '切换为深色模式')
  : `切换为${theme.isTech ? '轻白' : theme.nextThemeLabel}主题`)
const loginLocation = computed(() => ({
  name: 'UserLogin',
  query: {
    redirect: ['Home', 'UserLogin', 'UserRegister', 'ForgotPassword', 'SocialCallback'].includes(route.name)
      ? undefined : route.fullPath
  }
}))

function repeatTab(item, event) {
  if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey || route.path !== item.path) return
  if (item.name === 'UserCenter' && route.query.tab) return
  event.preventDefault()
  // 新页还在加载或截取旧画面时点回当前页，撤销前一次导航，保留查询条件和历史栈。
  if (inApp && isPortalNavigationPending()) {
    router.replace({ path: route.path, query: route.query, hash: route.hash, force: true })
    return
  }
  const scroller = item.name === 'PortalChat' ? document.querySelector('.chat-sidebar__content') : window
  scroller?.scrollTo({ top: 0, behavior: motionPreference.value === 'reduce' ? 'instant' : 'smooth' })
}

function isActive(item) {
  if (item.name === 'PositionList') return ['PositionList', 'JobDetail', 'ApplySuccess'].includes(route.name)
  if (item.name === 'ProgressQuery') return ['ProgressQuery', 'ScreeningFlow'].includes(route.name)
  if (item.path === '/') return route.path === '/'
  return route.path.startsWith(item.path)
}

function closeHeaderMenus(restoreFocus = false) {
  const menu = menuParts[activeMenu.value]
  if (!menu) return
  activeMenu.value = ''
  expandedNotifyId.value = null
  const trigger = homeTrigger || menu.trigger.value
  if (restoreFocus && services.value) serviceTrigger = trigger
  else if (restoreFocus) trigger?.focus({ preventScroll: true })
  homeTrigger = null
}

function restoreServiceFocus() {
  if (!activeMenu.value && document.activeElement === document.body) serviceTrigger?.focus({ preventScroll: true })
  serviceTrigger = null
}

function onPointerOutside(event) {
  const menu = menuParts[activeMenu.value]
  if (!menu || document.querySelector('dialog:modal')) return
  const path = event.composedPath()
  if (path.includes(menu.panel.value) || path.includes(menu.trigger.value)) return
  const trigger = menu.trigger.value
  closeHeaderMenus(true)
  window.requestAnimationFrame(() => {
    const focused = document.activeElement
    const clickedContainer = path.includes(focused) && focused?.matches('[tabindex="-1"]:not(:is(a, button, input, select, textarea, [contenteditable]))')
    if (trigger?.isConnected && !activeMenu.value && (focused === document.body || clickedContainer)) {
      trigger.focus({ preventScroll: true })
    }
  })
}

function handleEscape(event) {
  if (event.key !== 'Escape' || !activeMenu.value || event.defaultPrevented || event.isComposing ||
    event.keyCode === 229 || document.querySelector('dialog:modal')) return
  event.preventDefault()
  if (themeOpen.value) closeAppearance()
  else if (services.value) services.value.back()
  else closeHeaderMenus(true)
}

function handleFocusIn(event) {
  const menu = menuParts[activeMenu.value]
  if (!menu || document.querySelector('dialog:modal')) return
  const path = event.composedPath()
  if (!path.includes(headerRef.value) && !path.includes(menu.panel.value)) closeHeaderMenus()
}

function measureMoreMenuPosition() {
  if ((!isWide.value && !cloudDesktop.value) || showPhoneDock.value || !navigationButton.value || !headerRef.value) {
    moreMenuLeft.value = null
    return
  }
  const btnRect = navigationButton.value.getBoundingClientRect()
  const headerRect = headerRef.value.getBoundingClientRect()
  const panelWidth = navigationPanel.value?.offsetWidth || Math.min(cloudDesktop.value ? 365 : 272, window.innerWidth - 24)
  // 以「更多」按钮中心为基准水平居中，并钳制在视口安全边距内
  const rawViewportLeft = btnRect.left + btnRect.width / 2 - panelWidth / 2
  const clampedViewportLeft = Math.max(12, Math.min(window.innerWidth - panelWidth - 12, rawViewportLeft))
  moreMenuLeft.value = Math.round(clampedViewportLeft - headerRect.left)
}

async function toggleMenu(name, event) {
  if (appMenu && (name === 'navigation' || name === 'notify')) {
    closeHeaderMenus()
    homeTrigger = null
    appMenu.value = name
    return
  }
  const isCurrent = name === activeMenu.value || (name === 'navigation' && themeOpen.value)
  if (isCurrent) {
    closeHeaderMenus(true)
    return
  }
  closeHeaderMenus()
  if (name === 'navigation') measureMoreMenuPosition()
  activeMenu.value = name
  if (name === 'notify' && !notify.loaded && !notify.listError) loadNotifications(true)
  if (name === 'navigation') {
    await nextTick()
    measureMoreMenuPosition()
    if (services.value) {
      navigationPanel.value?.querySelector('.app-page-bar button')?.focus({ preventScroll: true })
    } else if (event?.detail === 0 && activeMenu.value === name) {
      navigationPanel.value?.querySelector('a')?.focus({ preventScroll: true })
    }
  }
}

async function openAppearance() {
  if (appMenu) return router.push('/me?tab=theme')
  activeMenu.value = 'theme'
  await nextTick()
  measureMoreMenuPosition()
  appearanceBack.value?.focus({ preventScroll: true })
}

async function closeAppearance() {
  activeMenu.value = 'navigation'
  await nextTick()
  measureMoreMenuPosition()
  appearanceButton.value?.focus({ preventScroll: true })
}

function disablePanel(panel) {
  panel.inert = true
}

function loadNotifications(reset) {
  return notify.loadList(reset).catch(() => {})
}

async function markAllNotificationsRead() {
  updatingReadAll.value = true
  try {
    await notify.markAllRead()
    feedback.success('通知已全部标为已读')
  } catch {
    feedback.error('未能将通知全部标为已读，可重试。')
  } finally {
    updatingReadAll.value = false
  }
}

function togglePortalTheme(event) {
  if (appTheme) return appTheme.setMode(appTheme.isDark ? 'light' : 'dark')
  if (theme.isCloud || yundu.value) return theme.setAppearanceAnimated(theme.isDark ? 'light' : 'dark', event)
  theme.toggleAnimated(event, { classic: true })
}

const notificationDestinations = {
  'im-group': { label: '进入群聊', path: '/chat', queryKey: 'groupId' },
  'game-invite': { label: '处理五子棋邀请', path: '/game/gomoku', queryKey: 'invite' },
  'game': { label: '查看五子棋对局', path: '/game/gomoku/room/' },
  'ddz-invite': { label: '处理斗地主邀请', path: '/game/ddz', queryKey: 'invite' },
  'ddz': { label: '进入斗地主房间', path: '/game/ddz/room/' },
  'nms-invite': { label: '处理牛马杀邀请', path: '/game/nms', queryKey: 'invite' },
  'nms': { label: '进入牛马杀房间', path: '/game/nms/room/' },
  'mahjong-invite': { label: '处理麻将邀请', path: '/game/mahjong', queryKey: 'invite' },
  'mahjong': { label: '进入麻将房间', path: '/game/mahjong/room/' },
  'werewolf-invite': { label: '处理狼人杀邀请', path: '/game/werewolf', queryKey: 'invite' },
  'werewolf': { label: '进入狼人杀房间', path: '/game/werewolf/room/' }
}

function notificationDestination(item) {
  return item.relatedId && Object.hasOwn(notificationDestinations, item.domain)
    ? notificationDestinations[item.domain]
    : null
}

async function handleNotifyClick(item) {
  if (openingNotification || updatingReadAll.value) return
  const destination = notificationDestination(item)
  if (destination) {
    openingNotification = true
    const path = destination.queryKey
      ? { path: destination.path, query: { [destination.queryKey]: item.relatedId } }
      : destination.path + encodeURIComponent(item.relatedId)
    try {
      const failure = await router.push(path)
      if (failure && !isNavigationFailure(failure, NavigationFailureType.duplicated)) throw failure
      if (notifyOpen.value) closeHeaderMenus(true)
    } catch {
      feedback.error('暂时无法打开通知目的地，可重试。')
      return
    } finally {
      openingNotification = false
    }
  } else {
    expandedNotifyId.value = expandedNotifyId.value === item.id ? null : item.id
  }
  if (!item.read) notify.markRead(item.id).catch(() => {
    feedback.error('未能更新已读状态，可再次选择该通知。')
  })
}

function formatNotifyTime(value) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  const minutes = Math.floor((Date.now() - date.getTime()) / 60000)
  if (minutes < 1) return '刚刚'
  if (minutes < 60) return `${minutes} 分钟前`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours} 小时前`
  const days = Math.floor(hours / 24)
  if (days < 7) return `${days} 天前`
  const sameYear = date.getFullYear() === new Date().getFullYear()
  return `${sameYear ? '' : date.getFullYear() + '/'}${date.getMonth() + 1}/${date.getDate()}`
}

async function handleLogout() {
  if (signingOut.value) return
  signingOut.value = true
  try {
    await logout()
  } catch { /* 连接不可用时仍结束本地会话。 */ }
  finally {
    auth.logout()
    closeHeaderMenus()
    signingOut.value = false
  }
  await router.push({ name: 'UserLogin' })
}

let indicatorObserver
let measureFrame = null
let animateFrame = null

function measureIndicator() {
  measureFrame = null
  const group = segmented.value
  if (!group) return
  const currentLink = group.querySelector('[aria-current="page"]')
  const active = currentLink || (secondaryActive.value ? navigationButton.value : null)
  const width = group.offsetWidth && active?.offsetWidth
  if (!width) {
    group.removeAttribute('data-positioned')
    group.removeAttribute('data-animated')
    if (animateFrame !== null) window.cancelAnimationFrame(animateFrame)
    animateFrame = null
    return
  }
  const left = currentLink ? currentLink.offsetLeft : active.offsetLeft - group.offsetLeft
  group.style.setProperty('--indicator-x', `${left}px`)
  group.style.setProperty('--indicator-width', `${width}px`)
  if (group.hasAttribute('data-positioned')) return
  group.setAttribute('data-positioned', '')
  animateFrame = window.requestAnimationFrame(() => {
    animateFrame = null
    if (group === segmented.value) group.setAttribute('data-animated', '')
  })
}

function scheduleIndicator() {
  if (measureFrame === null) measureFrame = window.requestAnimationFrame(measureIndicator)
}

watch(segmented, (group) => {
  indicatorObserver?.disconnect()
  if (!group) return
  indicatorObserver = new ResizeObserver(scheduleIndicator)
  indicatorObserver.observe(group)
  group.querySelectorAll('.site-header__nav-item').forEach((item) => indicatorObserver.observe(item))
  scheduleIndicator()
}, { flush: 'post' })

watch(() => route.fullPath, () => closeHeaderMenus(true))
watch([isWide, isPhone], () => closeHeaderMenus())
watch(showPhoneDock, () => {
  // 搜索唤起输入法会暂时隐藏 Dock，此时保留面板和输入焦点。
  if (!(inApp && isPhone.value && mobileOpen.value)) closeHeaderMenus()
})
watch(() => route.path, scheduleIndicator, { flush: 'post' })

function onWindowResize() {
  if (mobileOpen.value && (isWide.value || cloudDesktop.value) && !showPhoneDock.value) {
    measureMoreMenuPosition()
  }
}

onMounted(() => {
  document.addEventListener('pointerdown', onPointerOutside, true)
  document.addEventListener('keydown', handleEscape)
  document.addEventListener('focusin', handleFocusIn)
  window.addEventListener('resize', onWindowResize, { passive: true })
})

onUnmounted(() => {
  document.removeEventListener('pointerdown', onPointerOutside, true)
  document.removeEventListener('keydown', handleEscape)
  document.removeEventListener('focusin', handleFocusIn)
  window.removeEventListener('resize', onWindowResize)
  indicatorObserver?.disconnect()
  if (measureFrame !== null) window.cancelAnimationFrame(measureFrame)
  if (animateFrame !== null) window.cancelAnimationFrame(animateFrame)
})
</script>

<style scoped>
.site-header {
  --header-float-offset-in: 6px;
  --header-float-offset-out: 4px;
  position: sticky;
  top: 0;
  z-index: 100;
  color: var(--portal-text);
  font-family: var(--portal-sans);
  line-height: 1.45;
}

:global(html:is([data-portal-theme='tech'], [data-portal-theme='porcelain']) .site-header) {
  --header-float-offset-in: 4px;
  --header-float-offset-out: 2px;
}

.site-header--auth {
  position: relative;
}

.site-header__bar {
  background-color: var(--portal-bg);
}

.site-header__bar,
.site-header__dock {
  transition: translate var(--motion-float-in) var(--motion-ease);
}

.site-header[data-compact='true'] { pointer-events: none; }

.site-header[data-compact='true'] :is(.site-header__bar, .site-header__dock):has(:focus-visible) {
  pointer-events: auto;
}

.site-header[data-compact='true'] :is(.site-header__bar, .site-header__dock):not(:has(:focus-visible)) {
  transition-duration: var(--motion-float-out);
}

.site-header[data-compact='true'] .site-header__bar:not(:has(:focus-visible)) {
  translate: 0 -100%;
}

.site-header[data-compact='true'] .site-header__dock:not(:has(:focus-visible)) {
  translate: 0 calc(100% + 14px + env(safe-area-inset-bottom, 0px));
}

.site-header__inner {
  display: grid;
  align-items: center;
  grid-template-columns: 1fr auto auto;
  gap: 5px;
  width: min(100% - 24px, 1144px);
  min-height: var(--screen-nav-height);
  margin: 0 auto;
}

.site-header--auth .site-header__inner {
  width: calc(100% - 2 * clamp(16px, 3.35vw, 48px));
}

.site-header__workspace,
.site-header__actions,
.site-header__center,
.site-header__brand {
  display: flex;
  align-items: center;
  gap: 2px;
}

.site-header__workspace,
.site-header__actions,
.site-header__center {
  width: max-content;
  padding: 2px;
  border: 1px solid color-mix(in srgb, var(--portal-border) 66%, transparent);
  border-radius: 999px;
  background: var(--portal-surface);
}

.site-header__actions {
  justify-self: end;
}

.site-header__center,
.site-header__dock {
  --sliding-highlight-background: color-mix(in srgb, var(--portal-accent) 8%, transparent);
  --sliding-highlight-radius: 999px;
  --sliding-selected-background: var(--portal-accent-soft);
  --sliding-selected-radius: 999px;
}

.site-header__dock {
  --sliding-selected-background:
    linear-gradient(90deg, transparent, var(--portal-accent) 18% 72%, transparent) center bottom 3px / 64% 2px no-repeat,
    var(--portal-accent-soft);
}

.site-header__center { position: relative; }

:global(html[data-portal-theme='tech'] .site-header__center),
:global(html[data-portal-theme='tech'] .site-header__dock) {
  --sliding-highlight-radius: 8px;
  --sliding-selected-radius: 8px;
}

:global(html[data-portal-theme='tech'] .site-header__dock) {
  --sliding-selected-background:
    linear-gradient(var(--portal-accent), var(--portal-accent)) center bottom 3px / 64% 1px no-repeat,
    var(--portal-accent-soft);
}

.site-header--auth :is(.site-header__workspace, .site-header__actions, .site-header__center) {
  border-color: transparent;
  background: transparent;
}

.site-header__workspace,
.site-header__bell-wrapper,
.site-header__profile-wrapper {
  position: relative;
  flex-shrink: 0;
}

.site-header__brand {
  min-height: 44px;
  padding: 0 8px 0 3px;
  gap: 8px;
  color: var(--portal-text);
  white-space: nowrap;
  border-radius: 999px;
}

.site-header--auth .site-header__brand { padding-left: 0; }

.site-header__workspace-name {
  font: 600 13px/1 var(--portal-mono);
  letter-spacing: .21em;
}

.site-header__switcher-btn,
.site-header__bell-btn,
.site-header__menu-button,
.site-header__profile-btn,
.site-header__sign-in {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 44px;
  min-height: 44px;
  padding: 0 7px;
  gap: 6px;
  color: var(--portal-muted);
  border-radius: 999px;
  white-space: nowrap;
}

.site-header__switcher-btn { min-width: 31px; margin-left: -5px; }
.site-header__nav { display: none; }
.site-header__theme-control { color: var(--portal-accent); }

.site-header__bell-btn:hover,
.site-header__profile-btn:hover,
.site-header__switcher-btn:hover,
.site-header__sign-in:hover,
.site-header__bell-btn[aria-expanded="true"],
.site-header__profile-btn[aria-expanded="true"],
.site-header__switcher-btn[aria-expanded="true"] {
  background: var(--screen-bg-soft);
}

.site-header__sign-in {
  font-size: var(--screen-font-sm);
  font-weight: 600;
}

.site-header__profile-name {
  display: none;
  max-width: clamp(80px, 11vw, 132px);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--screen-font-sm);
  font-weight: 600;
}

.site-header__segmented {
  position: relative;
  display: flex;
  align-items: center;
  gap: 3px;
}

.site-header__indicator {
  position: absolute;
  z-index: 1;
  bottom: 3px;
  left: 0;
  width: var(--indicator-width, 0);
  visibility: hidden;
  transform: translateX(var(--indicator-x, 0px));
  pointer-events: none;
}

.site-header__segmented[data-positioned] .site-header__indicator { visibility: visible; }

.site-header__segmented[data-animated] .site-header__indicator {
  transition: transform var(--motion-indicator) var(--motion-ease), width var(--motion-indicator) var(--motion-ease);
}

.site-header__indicator::after {
  position: absolute;
  inset: auto 18% 0;
  height: 2px;
  border-radius: 50%;
  background: linear-gradient(90deg, transparent, var(--portal-accent) 18% 72%, transparent);
  pointer-events: none;
  content: '';
}

:global(html[data-portal-theme='tech'] .site-header__indicator::after) {
  height: 1px;
  border-radius: 0;
  background: var(--portal-accent);
  box-shadow: 0 0 5px color-mix(in srgb, var(--portal-accent) 55%, transparent);
}

.site-header__nav-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 44px;
  padding: 0 clamp(8px, 1vw, 15px);
  color: var(--portal-muted);
  border-radius: 999px;
  white-space: nowrap;
  font-size: var(--screen-font-sm);
}

.site-header__nav-item:hover,
.site-header__menu-button:hover,
.site-header__menu-button[aria-expanded='true'] {
  color: var(--portal-text);
}

.site-header__nav-item.is-active,
.site-header__menu-button.is-active {
  color: var(--portal-accent);
  font-weight: 650;
}

.site-header__unread-dot {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 17px;
  min-height: 17px;
  padding: 0 4px;
  border-radius: var(--screen-radius-pill);
  color: var(--portal-on-primary);
  background: var(--portal-primary);
  font: 650 10px/1.2 system-ui, sans-serif;
}

.site-header__notify-badge {
  position: absolute;
  right: 0;
  top: 2px;
  pointer-events: none;
}

.site-header__notify-panel,
.site-header__profile-menu,
.site-header__switcher-menu,
.site-header__mobile {
  position: absolute;
  right: 0;
  top: calc(100% + 5px);
  z-index: 110;
  width: max-content;
  max-width: calc(100vw - 24px);
  padding: 6px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: 16px;
  box-shadow: var(--portal-shadow);
}

.site-header [data-side='bottom'] { --header-float-sign: -1; }
.site-header [data-side='top'] { --header-float-sign: 1; }

.site-header-float-enter-active {
  transition: opacity var(--motion-float-in) var(--motion-ease), translate var(--motion-float-in) var(--motion-ease);
}

.site-header-float-leave-active {
  transition: opacity var(--motion-float-out) var(--motion-ease-out), translate var(--motion-float-out) var(--motion-ease-out);
  pointer-events: none;
}

.site-header-float-enter-from,
.site-header-float-leave-to { opacity: 0; }
.site-header-float-enter-from { translate: 0 calc(var(--header-float-sign) * var(--header-float-offset-in)); }
.site-header-float-leave-to { translate: 0 calc(var(--header-float-sign) * var(--header-float-offset-out)); }

.site-header__switcher-menu {
  left: 0;
  right: auto;
  min-width: 190px;
}

.site-header__profile-menu { min-width: 186px; }
.site-header__switcher-label,
.site-header__mobile-workspaces p {
  padding: 6px 10px 2px;
  color: var(--screen-text-secondary);
  font-size: 12px;
  font-weight: 600;
}

.site-header__switcher-item,
.site-header__menu-item,
.site-header__mobile-nav a,
.site-header__mobile-theme {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  min-height: 44px;
  padding: 6px 10px;
  border-radius: 5px;
  color: var(--screen-text-primary);
  text-align: left;
  font-size: var(--screen-font-sm);
}

.site-header__switcher-menu,
.site-header__profile-menu,
.site-header__mobile-nav,
.site-header__notify-list {
  --sliding-highlight-background: var(--screen-bg-soft);
  --sliding-highlight-radius: 5px;
}

.site-header__mobile-nav,
.site-header__notify-list {
  --sliding-selected-background: var(--portal-accent-soft);
  --sliding-selected-radius: 5px;
}

.site-header__mobile-theme:hover {
  background: var(--screen-bg-soft);
}

.site-header__mobile-nav a.is-active { color: var(--portal-accent); font-weight: 650; }

.site-header__current-tag,
.site-header__profile-info small {
  color: var(--screen-text-secondary);
  font-size: 12px;
}

.site-header__current-tag { margin-left: auto; }

.site-header__profile-info {
  max-width: min(250px, calc(100vw - 44px));
  padding: 8px 10px;
  overflow-wrap: anywhere;
}

.site-header__profile-info strong,
.site-header__profile-info small { display: block; }

.site-header__menu-divider,
.site-header__mobile-workspaces {
  margin-top: 4px;
  border-top: 1px solid var(--screen-border-color-light);
}

.site-header__menu-item.is-danger { color: var(--screen-color-danger); }
.site-header__menu-item:disabled { opacity: .55; cursor: wait; }

.site-header__mobile {
  right: max(12px, calc((100vw - var(--screen-max-width)) / 2));
  top: calc(100% + 5px);
  width: min(272px, calc(100vw - 24px));
  max-height: calc(100dvh - var(--screen-nav-height) - 16px);
  overflow: auto;
  overscroll-behavior: contain;
}

.site-header__mobile-title {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.site-header__mobile-nav a { justify-content: space-between; }
.site-header__mobile-theme { margin-top: 4px; }

.site-header__decoration {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 4px;
  padding: 4px 10px;
  border-top: 1px solid var(--screen-border-color-light);
  font-size: var(--screen-font-sm);
}

.site-header__decoration select {
  min-height: 44px;
  padding-inline: 10px;
  border: 1px solid var(--screen-border-color);
  border-radius: 5px;
  background: var(--screen-bg-soft);
  color: inherit;
  font-size: 1rem;
}

.site-header__notify-panel {
  display: flex;
  flex-direction: column;
  width: min(360px, calc(100vw - 24px));
  max-height: min(520px, calc(100dvh - var(--screen-nav-height) - 16px));
}

.site-header__notify-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 10px;
  border-bottom: 1px solid var(--screen-border-color-light);
}

.site-header__notify-head h2 { font-size: var(--screen-font-md); }

.site-header__notify-readall,
.site-header__notify-more {
  min-height: 44px;
  color: var(--screen-color-accent);
  font-size: 13px;
  font-weight: 600;
}

.site-header__notify-readall:disabled,
.site-header__notify-more:disabled {
  color: var(--screen-text-secondary);
  opacity: .65;
  cursor: default;
}

.site-header__notify-list {
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}

.site-header__notify-list > * { flex-shrink: 0; }

.site-header__notify-item {
  display: block;
  width: 100%;
  padding: 10px;
  color: inherit;
  border-bottom: 1px solid var(--screen-border-color-light);
  border-radius: 5px;
  text-align: left;
}

.site-header__notify-item.is-expanded .site-header__notify-item-title strong { color: var(--portal-accent); }

.site-header__notify-item-title,
.site-header__change-values {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}

.site-header__notify-unread,
.site-header__change-new { color: var(--screen-color-accent); }
.site-header__notify-unread { flex-shrink: 0; font-size: 11px; }

.site-header__notify-body,
.site-header__notify-changes,
.site-header__notify-change {
  display: grid;
  gap: 4px;
  min-width: 0;
  overflow-wrap: anywhere;
}

.site-header__notify-body strong { font-size: var(--screen-font-sm); }

.site-header__notify-body small,
.site-header__notify-body time,
.site-header__notify-hint,
.site-header__notify-changes-empty {
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
}

.site-header__notify-body small { line-height: 1.5; }
.site-header__notify-changes { padding: 8px 0 2px; font-size: var(--screen-font-xs); }
.site-header__change-old { color: var(--screen-text-secondary); }
.site-header__change-values { justify-content: flex-start; flex-wrap: wrap; }

.site-header__notify-empty {
  padding: 12px 10px;
  color: var(--screen-text-secondary);
  font-size: 13px;
}

@media (min-width: 980px) {
  .site-header__inner { grid-template-columns: 1fr auto 1fr; gap: 12px; }
  .site-header--auth .site-header__inner { grid-template-columns: 1fr auto auto; }
  .site-header__center { background: var(--portal-soft); }
  .site-header__nav { display: flex; }
  .site-header__menu-button { padding-inline: 11px; }
  .site-header__center :deep(.yun-note-trigger) {
    border-left: 1px solid var(--portal-border);
    border-radius: 0 999px 999px 0;
  }
  .site-header--auth .site-header__center :deep(.yun-note-trigger) {
    border-left: 0;
    border-radius: 999px;
  }
}

@media (min-width: 1250px) {
  .site-header__profile-name { display: inline-flex; }
}

@media (max-width: 979px) {
  .site-header__mobile,
  .site-header__notify-panel {
    position: fixed;
    inset: calc(var(--screen-nav-height) + 5px) 12px auto;
    width: auto;
    max-width: none;
  }

  .site-header__workspace-name { font-size: 12px; }
}

.site-header__dock {
  position: fixed;
  z-index: 109;
  left: 50%;
  bottom: calc(9px + env(safe-area-inset-bottom, 0px));
  display: flex;
  gap: 2px;
  width: max-content;
  max-width: calc(100vw - 24px);
  padding: 4px;
  transform: translateX(-50%);
  color: var(--portal-text);
  background: var(--portal-soft);
  border: 1px solid var(--portal-border);
  border-radius: 999px;
  box-shadow: var(--portal-shadow);
}

.site-header__dock-item {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  min-width: 44px;
  min-height: 44px;
  padding-inline: 10px;
  color: var(--portal-muted);
  border-radius: 999px;
  white-space: nowrap;
  font-size: 12px;
}

.site-header__dock-item:is(:hover, [aria-expanded='true']) {
  color: var(--portal-text);
}

.site-header__dock-item.is-active { color: var(--portal-accent); }

.site-header__dock-item .site-header__unread-dot {
  position: absolute;
  top: 0;
  right: -2px;
}


.site-header__mobile.is-above-dock {
  inset: auto 12px calc(var(--portal-dock-space) + env(safe-area-inset-bottom, 0px));
  max-height: calc(100dvh - var(--screen-nav-height) - 80px);
}

@media (max-width: 374px) {
  .site-header__inner { width: calc(100% - 16px); gap: 3px; }
  .site-header__brand { gap: 5px; padding-inline: 2px 5px; }
  .site-header__mark { width: 24px; height: 24px; }
  .site-header__workspace-name { letter-spacing: .14em; }
  .site-header__switcher-btn { min-width: 28px; padding-inline: 4px; }
  .site-header:not(.site-header--has-dock, .site-header--auth) .site-header__workspace .site-header__switcher-btn { display: none; }
  .site-header__sign-in span { display: none; }
  .site-header__dock-item { padding-inline: 6px; }
}

@media (prefers-reduced-motion: reduce) {
  .site-header__segmented[data-animated] .site-header__indicator { transition: none; }

  .site-header__bar,
  .site-header__dock { transition-property: opacity; }

  .site-header[data-compact='true'] :is(.site-header__bar, .site-header__dock):not(:has(:focus-visible)) {
    opacity: 0;
    translate: none;
  }

  .site-header-float-enter-active,
  .site-header-float-leave-active { transition-property: opacity; }

  .site-header-float-enter-from,
  .site-header-float-leave-to { translate: none; }
}

.site-header__assistant { display: none; }
@media (max-width: 767px) {
  .site-header__assistant {
    display: grid;
    place-items: center;
    width: 40px;
    height: 40px;
    color: var(--portal-accent);
    border-radius: 50%;
  }
  .site-header__assistant:active { background: var(--portal-accent-soft); }
}
@media (max-width: 767px) {
  .site-header__inner { gap: 4px; width: calc(100% - 16px); }
  .site-header__workspace-name { letter-spacing: .1em; }
  .site-header__workspace, .site-header__actions, .site-header__center { gap: 0; }
  .site-header__brand { min-width: 44px; justify-content: center; }
  .site-header__assistant { width: 44px; height: 44px; }
  .site-header__dock {
    display: grid;
    width: 100%;
    max-width: none;
    grid-template-columns: repeat(5, minmax(44px, 1fr));
    padding: 3px env(safe-area-inset-right,0px) calc(4px + env(safe-area-inset-bottom,0px)) env(safe-area-inset-left,0px);
    bottom: 0;
    background: var(--portal-surface);
    border: 0;
    border-top: 1px solid var(--portal-border);
    box-shadow: none;
  }
  .site-header__dock-item {
    flex-direction: column;
    gap: 3px;
    min-height: 50px;
    line-height: 1.2;
    padding-inline: 0;
    font-size: 12px;
  }
  .site-header__dock-item .site-header__unread-dot { top: 0; right: auto; left: calc(50% + 6px); }
  .site-header__mobile-nav { display: grid; grid-template-columns: repeat(2, minmax(0,1fr)); }
  .site-header__mobile-nav a { min-width: 0; padding-inline: 8px; }
  .site-header__mobile-workspaces a:first-child:nth-last-child(3) { grid-column: 1 / -1; }
  .site-header__mobile { max-height: min(90dvh, calc(100dvh - var(--screen-nav-height) - 16px)); }
  :global(html.portal-shell:has(.site-header__mobile)) { overflow-y: hidden; }
}
@media (max-width: 479px) {
  .site-header__workspace-name, .site-header__sign-in span { display: none; }
  .site-header--auth .site-header__workspace-name { display: inline; }
  .site-header__switcher-btn { display: none; }
  .site-header__brand { padding-inline: 0; }
  .site-header:not(.site-header--has-dock) .site-header__assistant { display: none; }
}
@media (max-width: 767px) {
  html.portal-shell .site-header .site-header__bar { background: var(--portal-surface); border: 0; box-shadow: inset 0 -1px var(--portal-border); }
  html.portal-shell .site-header :is(.site-header__workspace,.site-header__actions,.site-header__center) {
    border: 0; border-radius: 0; background: transparent; box-shadow: none; padding: 0;
  }
  html.portal-shell .site-header .site-header__dock {
    --sliding-selected-background: linear-gradient(var(--portal-accent),var(--portal-accent)) center top / 24px 2px no-repeat;
    --sliding-selected-radius: 0; --sliding-highlight-background: transparent; border-radius: 0;
  }
  .site-header__inner { width: calc(100% - 16px); gap: 0; }
  .site-header__brand { padding: 0 8px; min-height: 44px; }
  .site-header__phone-title { color: var(--portal-text); font: 680 20px/1.3 var(--portal-sans); white-space: nowrap; }
  .site-header__switcher-btn, .site-header__assistant, .site-header:not(.site-header--auth) .site-header__theme-control { display: none; }
  .site-header__mobile-assistant { display: flex; }
  .site-header__center { --sliding-highlight-background: transparent; }
  .site-header__center :deep(.yun-note-trigger), .site-header__menu-button, .site-header__bell-btn, .site-header__profile-btn {
    display: grid; place-items: center; padding: 0; width: 44px; height: 44px; background: transparent; border: 0; box-shadow: none;
  }
  .site-header__center :deep(.yun-note-trigger svg), .site-header__bell-btn svg { width: 20px; height: 20px; }
  .site-header__menu-button { order: 1; }
  .site-header__dock-item:active { background: var(--portal-soft); }
  .site-header__dock-item.is-active { font-weight: 650; }
  .site-header__dock-item.is-active svg { stroke-width: 2.2; }
  .site-header__scrim { position: fixed; inset: 0; z-index: 109; background: rgb(0 0 0 / .28); touch-action: none; }
  .site-header .site-header__mobile.is-above-dock {
    position: fixed; inset: auto 0 calc(var(--portal-dock-space) + env(safe-area-inset-bottom, 0px));
    width: 100%; max-height: min(80dvh, calc(100dvh - var(--portal-dock-space) - 24px));
    border-radius: 20px 20px 0 0; padding: 12px 16px 16px; overscroll-behavior: contain;
    box-shadow: 0 -8px 30px rgb(0 0 0 / .09);
  }
  .site-header__mobile.is-above-dock::before { content: ''; display: block; width: 36px; height: 4px; background: var(--portal-border); margin: 0 auto 10px; border-radius: 2px; }
}
</style>
