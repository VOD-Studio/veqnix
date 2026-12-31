<template>
  <main v-if="inApp" class="vx-not-found wscn-http404-container vx-legacy-vars">
    <VxWashBg />
    <VxStateView icon="file" title="找不到这个页面" desc="链接可能已失效，或页面已被移除。"
                 primary-label="回到首页" @primary="$router.replace('/')" />
  </main>
  <CloudError v-else-if="portalTheme.isCloud || yundu" :code="404" />
  <div v-else class="wscn-http404-container" :class="{ 'tech-fx-scope': portalTheme.isTech, 'vx-legacy-vars vx-http404-app': inApp }">
    <div class="wscn-http404">
      <div class="pic-404">
        <img class="pic-404__parent" src="@/assets/404_images/404.png" alt="404">
        <img class="pic-404__child left" src="@/assets/404_images/404_cloud.png" alt="404">
        <img class="pic-404__child mid" src="@/assets/404_images/404_cloud.png" alt="404">
        <img class="pic-404__child right" src="@/assets/404_images/404_cloud.png" alt="404">
      </div>
      <div class="bullshit">
        <div class="bullshit__oops">
          404错误!
        </div>
        <div class="bullshit__headline">
          {{ message }}
        </div>
        <div class="bullshit__info">
          对不起，您正在寻找的页面不存在。尝试检查URL的错误，然后按浏览器上的刷新按钮或尝试在我们的应用程序中找到其他内容。
        </div>
        <router-link to="/" class="bullshit__return-home">
          返回首页
        </router-link>
      </div>
    </div>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import VxWashBg from '@/screen/veqnix/components/VxWashBg.vue'
import VxStateView from '@/screen/veqnix/components/VxStateView.vue'
import '@/screen/veqnix/design/veqnix.css'
import '@/screen/veqnix/design/liquid.css'
import CloudError from './CloudError.vue'
import { onBeforeUnmount, onMounted } from 'vue'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp, nativeRequest } from '@/screen/shared/native'
import { useVeqnixThemeStore } from '@/screen/veqnix/store/veqnixTheme'
import '@/screen/veqnix/design/legacyBridge.css'

const portalTheme = useThemeStore()
const yundu = useYundu()
const vxTheme = inApp ? useVeqnixThemeStore() : null
let message = computed(() => {
  return '找不到网页！'
})

onMounted(() => {
  if (inApp) {
    vxTheme?.applyToDocument({ markShell: false, notifyNative: true })
    nativeRequest('ready').catch(() => {})
  }
})
onBeforeUnmount(() => {
  if (inApp) vxTheme?.clearFromDocument()
})
</script>

<style lang="scss" scoped>
main.vx-not-found.wscn-http404-container {
  position:relative;isolation:isolate;inset:auto;transform:none;display:grid;place-items:center;
  width:100%;min-height:100dvh;box-sizing:border-box;margin:0;padding:24px;color:var(--ink);background:var(--bg);
}
.vx-not-found :deep(.vx-state) {position:relative;z-index:1;width:min(100%,380px)}

.wscn-http404-container{
  width: min(1200px, 100%);
  margin: clamp(28px, 16vh, 180px) auto;
  color: var(--portal-text, var(--ink, #222));
}
.wscn-http404-container.vx-http404-app {
  width: 100%;
  min-height: 100dvh;
  margin: 0;
  padding: clamp(28px, 12vh, 120px) 16px 40px;
  background: var(--bg, #f4f7fa);
  color: var(--ink, #151a22);
}
.wscn-http404 {
  position: relative;
  padding: 0 clamp(20px, 4vw, 50px);
  overflow: hidden;
  .pic-404 {
    position: relative;
    float: left;
    width: min(600px, 60%);
    overflow: hidden;
    &__parent {
      width: 100%;
    }
    &__child {
      position: absolute;
      &.left {
        width: 80px;
        top: 17px;
        left: 220px;
        opacity: 0;
        animation-name: cloudLeft;
        animation-duration: 2s;
        animation-timing-function: linear;
        animation-fill-mode: forwards;
        animation-delay: 1s;
      }
      &.mid {
        width: 46px;
        top: 10px;
        left: 420px;
        opacity: 0;
        animation-name: cloudMid;
        animation-duration: 2s;
        animation-timing-function: linear;
        animation-fill-mode: forwards;
        animation-delay: 1.2s;
      }
      &.right {
        width: 62px;
        top: 100px;
        left: 500px;
        opacity: 0;
        animation-name: cloudRight;
        animation-duration: 2s;
        animation-timing-function: linear;
        animation-fill-mode: forwards;
        animation-delay: 1s;
      }
      @keyframes cloudLeft {
        0% {
          top: 17px;
          left: 220px;
          opacity: 0;
        }
        20% {
          top: 33px;
          left: 188px;
          opacity: 1;
        }
        80% {
          top: 81px;
          left: 92px;
          opacity: 1;
        }
        100% {
          top: 97px;
          left: 60px;
          opacity: 0;
        }
      }
      @keyframes cloudMid {
        0% {
          top: 10px;
          left: 420px;
          opacity: 0;
        }
        20% {
          top: 40px;
          left: 360px;
          opacity: 1;
        }
        70% {
          top: 130px;
          left: 180px;
          opacity: 1;
        }
        100% {
          top: 160px;
          left: 120px;
          opacity: 0;
        }
      }
      @keyframes cloudRight {
        0% {
          top: 100px;
          left: 500px;
          opacity: 0;
        }
        20% {
          top: 120px;
          left: 460px;
          opacity: 1;
        }
        80% {
          top: 180px;
          left: 340px;
          opacity: 1;
        }
        100% {
          top: 200px;
          left: 300px;
          opacity: 0;
        }
      }
    }
  }
  .bullshit {
    position: relative;
    float: left;
    width: 300px;
    max-width: 100%;
    padding: 30px 0;
    overflow: hidden;
    &__oops {
      font-size: 32px;
      font-weight: bold;
      line-height: 40px;
      color: #1482f0;
      opacity: 0;
      margin-bottom: 20px;
      animation-name: slideUp;
      animation-duration: 0.5s;
      animation-fill-mode: forwards;
    }
    &__headline {
      font-size: 20px;
      line-height: 24px;
      color: var(--portal-text, var(--ink, var(--el-text-color-primary, #222)));
      font-weight: bold;
      opacity: 0;
      margin-bottom: 10px;
      animation-name: slideUp;
      animation-duration: 0.5s;
      animation-delay: 0.1s;
      animation-fill-mode: forwards;
    }
    &__info {
      font-size: 13px;
      line-height: 21px;
      color: var(--portal-muted, var(--sub, var(--el-text-color-secondary, grey)));
      opacity: 0;
      margin-bottom: 30px;
      animation-name: slideUp;
      animation-duration: 0.5s;
      animation-delay: 0.2s;
      animation-fill-mode: forwards;
    }
    &__return-home {
      display: block;
      float: left;
      width: 110px;
      height: 36px;
      background: #1482f0;
      border-radius: 100px;
      text-align: center;
      color: #ffffff;
      opacity: 0;
      font-size: 14px;
      line-height: 36px;
      cursor: pointer;
      animation-name: slideUp;
      animation-duration: 0.5s;
      animation-delay: 0.3s;
      animation-fill-mode: forwards;
    }
    @keyframes slideUp {
      0% {
        transform: translateY(60px);
        opacity: 0;
      }
      100% {
        transform: translateY(0);
        opacity: 1;
      }
    }
  }
}
@media (max-width: 839px) {
  .wscn-http404-container { margin-block: 32px; }
  .wscn-http404 :is(.pic-404, .bullshit) {
    float: none;
    width: min(100%, 420px);
    margin-inline: auto;
  }
}
</style>
