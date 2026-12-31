<template>
  <main class="cloud-error" :class="{ 'yd-admin-error': yundu }">
    <section>
      <YunduArt v-if="yundu" :scene="code === 401 ? 'pagoda' : 'boats'" />
      <img v-else src="/images/cloud/sky-cat.svg" width="146" height="88" alt="" />
      <strong>{{ code }}</strong>
      <h1>{{ code === 401 ? '没有访问权限' : '找不到这个页面' }}</h1>
      <p>{{ code === 401 ? '当前账号无法访问这里，请联系管理员确认权限。' : '页面可能已经移动或删除，请检查链接是否完整。' }}</p>
      <nav aria-label="离开错误页">
        <button v-if="canGoBack" type="button" @click="$router.back()">返回上一页</button>
        <router-link to="/">返回首页</router-link>
      </nav>
    </section>
  </main>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { useRoute } from 'vue-router'
defineProps({ code: { type: Number, required: true } })
const yundu = useYundu()
const route = useRoute()
const canGoBack = Boolean(window.history.state?.back && !route.query.noGoBack)
</script>

<style scoped>
.cloud-error {
  min-height:100dvh; padding:60px 16px 32px; display:grid; place-items:center;
  background:var(--cloud-sky),var(--cloud-bg); color:var(--cloud-ink); font-family:var(--portal-sans);
}
section {
  width:min(100%,470px); padding:42px clamp(20px,5vw,42px) 36px; text-align:center;
  border:2px solid var(--cloud-line); background:var(--cloud-surface); border-radius:26px;
  box-shadow:var(--cloud-card-shadow); position:relative;
}
img { position:absolute; left:50%; transform:translateX(-50%); top:-62px; }
strong { color:var(--cloud-link); font-size:64px; font-weight:900; text-shadow:0 4px var(--cloud-edge); }
h1 { font-size:24px; margin:10px 0; color:inherit; }
p { margin:0 auto 26px; font-size:15px; color:var(--cloud-secondary); line-height:1.75; }
nav { display:flex; gap:12px; justify-content:center; flex-wrap:wrap; }
nav > * {
  padding:0 15px; font:600 14px/44px var(--portal-sans); border-radius:14px;
  cursor:pointer; border:1px solid var(--cloud-line); color:var(--cloud-link); background:var(--cloud-soft);
}
a { background:var(--cloud-primary); box-shadow:var(--cloud-button-shadow); color:#fff; border-color:#204eaf; }
nav > *:hover { text-decoration:underline; }
</style>
