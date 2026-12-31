<template>
  <CloudError v-if="portalTheme.isCloud || yundu" :code="401" />
  <div v-else class="errPage-container" :class="{ 'tech-fx-scope': portalTheme.isTech }">
    <el-button icon="arrow-left" class="pan-back-btn" @click="back">
      返回
    </el-button>
    <el-row>
      <el-col :xs="24" :span="12">
        <h1 class="text-jumbo text-ginormous">
          401错误!
        </h1>
        <h2>您没有访问权限！</h2>
        <h6>对不起，您没有访问权限，请不要进行非法操作！您可以返回主页面</h6>
        <ul class="list-unstyled">
          <li class="link-type">
            <router-link to="/">
              回首页
            </router-link>
          </li>
        </ul>
      </el-col>
      <el-col :xs="24" :span="12">
        <img :src="errGif" width="313" height="428" alt="没有访问权限">
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import CloudError from './CloudError.vue'
import { useThemeStore } from '@/screen/app/store/theme'
const portalTheme = useThemeStore()
const yundu = useYundu()
import errImage from "@/assets/401_images/401.gif"

let { proxy } = getCurrentInstance()

const errGif = ref(errImage + "?" + +new Date())

function back() {
  if (proxy.$route.query.noGoBack) {
    proxy.$router.push({ path: "/" })
  } else {
    proxy.$router.go(-1)
  }
}
</script>

<style lang="scss" scoped>
.errPage-container {
  width: min(800px, calc(100% - 40px));
  margin: clamp(24px, 10vh, 100px) auto;
  .pan-back-btn {
    background: #008489;
    color: #fff;
    border: none !important;
  }
  img {
    margin: 0 auto;
    display: block;
    max-width: 100%;
    height: auto;
  }
  .text-jumbo {
    font-size: clamp(34px, 7vw, 60px);
    font-weight: 700;
    color: var(--el-text-color-primary, #484848);
  }
  .list-unstyled {
    font-size: 14px;
    li {
      padding-bottom: 5px;
    }
    a {
      color: #008489;
      text-decoration: none;
      &:hover {
        text-decoration: underline;
      }
    }
  }
}
</style>
