<template>
  <span class="pendant-avatar" :class="frame ? `pendant-avatar--${frame}` : null"
        :style="{ width: size + 'px', height: size + 'px' }">
    <span v-if="frame === 'cat' || frame === 'dog'" class="pendant-avatar__ears" aria-hidden="true"></span>
    <AppAvatar :name="name" :src="src" :size="size" :grayscale="grayscale" />
  </span>
</template>

<script setup>
import { computed } from 'vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import { isKnownAvatarFrame } from './pendantStyles'

/**
 * 个人头像框容器：AppAvatar 外包一层装饰环，
 * 挂件编码取 pendantStyles 预设（空串=无挂件，渲染与裸 AppAvatar 一致）。
 * 纯 CSS 绘制，不引入图片资源；未知编码按无挂件处理。
 */
const props = defineProps({
  name: { type: String, default: '' },
  src: { type: String, default: '' },
  size: { type: Number, default: 36 },
  /** 外观目录中的挂件编码，空串表示无挂件。 */
  frame: { type: String, default: '' },
  grayscale: { type: Boolean, default: false }
})

const frame = computed(() => isKnownAvatarFrame(props.frame) ? props.frame : '')
</script>

<style scoped>
.pendant-avatar { position: relative; display: inline-flex; align-items: center; justify-content: center; flex: none; }
/* 头像覆盖底层色环的中心，省去每个挂件的双层遮罩合成。 */
.pendant-avatar > :deep(.app-avatar) { position:relative; width: 100% !important; height: 100% !important; }
.pendant-avatar::before, .pendant-avatar::after {
  content: ''; position: absolute; inset: -3px; border-radius: inherit;
  pointer-events: none;
}
.pendant-avatar { border-radius: 50%; }

/* 赛博朋克：霓虹双色斜切光环 + 微光晕 */
.pendant-avatar--cyberpunk::before {
  inset:-2px;
  background: linear-gradient(135deg, #00f0ff, #ff2fb3 55%, #7b2fff) border-box;
  box-shadow: 0 0 6px rgba(0, 240, 255, .55), 0 0 10px rgba(255, 47, 179, .35);
}
.pendant-avatar--cyberpunk::after {
  inset: -3px; border-radius: 50%;
  border-top: 2px solid rgba(0, 240, 255, .9);
  border-right: 2px solid rgba(255, 47, 179, .9);
  border-bottom-color: transparent; border-left-color: transparent;
  transform: rotate(-30deg);
}

/* 修仙因果：鎏金双环 + 四向宝光点 */
.pendant-avatar--xianxia::before {
  inset:-2px;
  background: linear-gradient(150deg, #ffe08a, #d9a441 45%, #8a5a1e 75%, #f5d17a) border-box;
  box-shadow: 0 0 7px rgba(217, 164, 65, .5);
}
.pendant-avatar--xianxia::after {
  inset: -5px; border-radius: 50%;
  background:
    radial-gradient(circle 1.5px at 50% 0, #ffe08a 55%, transparent 60%),
    radial-gradient(circle 1.5px at 100% 50%, #ffe08a 55%, transparent 60%),
    radial-gradient(circle 1.5px at 50% 100%, #ffe08a 55%, transparent 60%),
    radial-gradient(circle 1.5px at 0 50%, #ffe08a 55%, transparent 60%);
}

/* 钢铁侠面具：红金战甲环 + 反应堆光点 */
.pendant-avatar--ironman::before {
  inset:-2px;
  background: linear-gradient(160deg, #e6242b, #8f1114 40%, #f2c14e 75%, #c8973a) border-box;
  box-shadow: 0 0 6px rgba(230, 36, 43, .5);
}
.pendant-avatar--ironman::after {
  inset: -2px; border-radius: 50%;
  background: radial-gradient(circle 2px at 50% 12%, #c9f6ff 40%, rgba(201, 246, 255, .25) 65%, transparent 70%);
}

/* 樱花物语：樱粉柔光环 + 花瓣点 */
.pendant-avatar--sakura::before {
  border: 2px solid #f7b9c4; border-radius: 50%;
  box-shadow: 0 0 6px rgba(247, 185, 196, .65), inset 0 0 4px rgba(247, 185, 196, .4);
}
.pendant-avatar--sakura::after {
  inset: -6px; border-radius: 50%;
  background:
    radial-gradient(circle 1.6px at 18% 22%, #f7b9c4 55%, transparent 62%),
    radial-gradient(circle 1.2px at 82% 18%, #f9cdd6 55%, transparent 65%),
    radial-gradient(circle 1.4px at 88% 74%, #f7b9c4 55%, transparent 62%),
    radial-gradient(circle 1.2px at 14% 80%, #f9cdd6 55%, transparent 65%);
}

/* 极光旅人：青紫流彩环 */
.pendant-avatar--aurora::before {
  inset:-2px;
  background: linear-gradient(120deg, #4fd1c5, #63b3ed 40%, #9f7aea 75%, #4fd1c5) border-box;
  box-shadow: 0 0 7px rgba(99, 179, 237, .5);
}
.pendant-avatar--aurora::after {
  inset: -3px; border-radius: 50%;
  border-bottom: 2px solid rgba(159, 122, 234, .8);
  border-left: 2px solid rgba(79, 209, 197, .8);
  border-top-color: transparent; border-right-color: transparent;
  transform: rotate(40deg);
}

/* 烈焰行者：焰色余烬环 */
.pendant-avatar--flame::before {
  inset:-2px;
  background: linear-gradient(180deg, #ff9f43, #ee5253 55%, #8e2f1c) border-box;
  box-shadow: 0 0 7px rgba(238, 82, 83, .5);
}
.pendant-avatar--flame::after {
  inset: -5px; border-radius: 50%;
  background:
    radial-gradient(circle 1.4px at 26% 12%, #ffb26b 55%, transparent 65%),
    radial-gradient(circle 1px at 74% 8%, #ee5253 55%, transparent 65%),
    radial-gradient(circle 1.3px at 86% 82%, #ffb26b 55%, transparent 65%);
}

/* 耳形位于真人头像下方，只有露出圆环的部分装饰头像。 */
.pendant-avatar__ears {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.pendant-avatar__ears::before,
.pendant-avatar__ears::after {
  content: '';
  position: absolute;
  display: block;
}

.pendant-avatar--cat::before {
  inset: -2px;
  border: 2px solid #ce7992;
  box-shadow: 0 0 0 1px #f3b5c5;
}

.pendant-avatar--cat .pendant-avatar__ears::before,
.pendant-avatar--cat .pendant-avatar__ears::after {
  top: -18%;
  width: 35%;
  height: 41%;
  clip-path: polygon(5% 100%, 8% 12%, 17% 0, 27% 1%, 98% 89%, 100% 100%);
  background: linear-gradient(142deg, #bc6888 20%, #e8a5b8 22% 51%, #ce7992 54%);
}

.pendant-avatar--cat .pendant-avatar__ears::before {
  left: 6%;
  rotate: -16deg;
}

.pendant-avatar--cat .pendant-avatar__ears::after {
  right: 6%;
  transform: scaleX(-1) rotate(-16deg);
}

.pendant-avatar--dog::before {
  inset: -2px;
  border: 2px solid #b7784f;
  box-shadow: 0 0 0 1px #e9bd87;
}

.pendant-avatar--dog .pendant-avatar__ears::before,
.pendant-avatar--dog .pendant-avatar__ears::after {
  top: 2%;
  width: 33%;
  height: 57%;
  border-radius: 60% 36% 53% 54%;
  background: linear-gradient(158deg, #d7a175, #946040);
}

.pendant-avatar--dog .pendant-avatar__ears::before {
  left: -12%;
  rotate: 23deg;
}

.pendant-avatar--dog .pendant-avatar__ears::after {
  right: -12%;
  transform: scaleX(-1) rotate(23deg);
}
</style>
