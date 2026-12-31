<template>
  <article class="download-page">
    <header>
      <YunduArt v-if="yundu" class="yd-page-art" scene="boats" />
      <span>云门户 · 安卓版</span>
      <h1>把云门户带在身边</h1>
      <p>用同一个账号，在手机上继续聊天、逛论坛，或接着上次的提问。</p>
    </header>
    <DownloadCard full class="download-page__package" />
    <section>
      <h2>安装步骤</h2>
      <ol>
        <li>用安卓手机的系统浏览器打开本页，点击下载。在浏览器的「下载内容」中找到安装包。</li>
        <li>确认来自本站域名（{{ siteHost }}），核对文件摘要后打开。仅为发起安装的浏览器或文件管理器临时允许「安装未知应用」。</li>
        <li>在系统安装界面确认，完成后关闭临时权限。请勿安装来源不明或签名不匹配的文件。</li>
      </ol>
    </section>
    <section>
      <h2>常见问题</h2>
      <details>
        <summary>更新需要卸载旧版本吗？</summary>
        <p>请直接覆盖安装。新版本须保持相同包名和签名，版本号更高。签名冲突时请停止安装，保留现有数据。</p>
      </details>
      <details>
        <summary>系统版本符合要求，为什么仍然打不开？</summary>
        <p>应用需要安卓系统网页组件（Android System WebView）。请通过系统更新或手机厂商的应用商店更新该组件，部分设备需更新 Chrome。暂时无法更新时，可用浏览器访问云门户。</p>
      </details>
      <details>
        <summary>微信或 QQ 里无法下载怎么办？</summary>
        <p>打开右上角菜单，选择「在浏览器中打开」，也可以复制介绍页链接，粘贴到系统浏览器。</p>
      </details>
    </section>
  </article>
</template>
<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const yundu = useYundu()

import { computed } from 'vue'
import DownloadCard from '@/screen/features/download/DownloadCard.vue'
import { appDownload } from '@/screen/shared/config/appDownload'
import { publicSiteConfig } from '@/screen/shared/siteConfig'

const siteHost = computed(() => {
  const origin = publicSiteConfig.publicOrigin || appDownload.site
  try { return new URL(origin).host } catch { return globalThis.location?.host || '当前站点' }
})
</script>
<style scoped>
.download-page {
  width: min(780px, 100% - 36px); margin: 0 auto;
  padding-block: clamp(32px, 7vw, 80px); font: 16px/1.8 var(--portal-sans); color: var(--portal-text);
}
header span { color: var(--portal-ember); font: 600 13px var(--portal-sans); letter-spacing: .16em; }
h1, h2 { font-family: var(--portal-serif); line-height: 1.3; }
h1 { margin: 10px 0; font-size: clamp(27px, 6vw, 46px); }
h2 { margin: 0 0 14px; font-size: 22px; }
p, ol { margin: 0; color: var(--portal-muted); }
ol { padding-left: 22px; list-style: decimal; color: var(--portal-text); }
li + li { margin-top: 10px; }
section { margin-top: 36px; }
.download-page__package {
  background: var(--portal-surface); border: 1px solid var(--portal-border);
  padding: clamp(16px, 4vw, 36px); border-radius: var(--screen-radius-lg);
}
details { border-top: 1px solid var(--portal-border); }
details p { padding: 0 0 18px; }
summary { cursor: pointer; font-weight: 600; padding: 14px 0; }
summary:hover { color: var(--portal-ember); }
</style>
