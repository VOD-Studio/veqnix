<template>
  <span class="drawer-landscape" :class="{ compact }" aria-hidden="true">
    <svg viewBox="0 0 400 108" :preserveAspectRatio="compact ? 'xMaxYMax meet' : 'xMaxYMax slice'">
      <defs>
        <path :id="fir" d="M0 0 -4 10 -2 9 -6 17 -3 16 -8 25 8 25 3 16 6 17 2 9 4 10Z" />
      </defs>
      <path d="M0 0h400v108H0z" fill="var(--sky)" />
      <path d="M170 108Q298 12 400 30V108Z" fill="var(--horizon)" opacity=".42" />
      <circle cx="319" cy="64" r="32" fill="#ffe7a8" opacity=".4" />
      <circle cx="319" cy="64" r="22" fill="#fff1c9" />
      <g fill="white" opacity=".58">
        <path d="M198 32q3-6 12-6a14 14 0 0 1 26-2q12-3 16 4 15 0 18 4zM359 42q2-4 13-5 7-10 15-4 12-17 23-5v14Z" />
        <path d="M273 16h29m-22 4h7M328 30h15" stroke="white" stroke-width="1.6" stroke-linecap="round" />
      </g>
      <path d="m78 104 99-30 26 4 56-24 41 21 24-6 15 4 49-25 30 8v60H78" fill="var(--far)" />
      <path d="m234 65 25-11 22 11-17-4 1 3-10-5-8 5 2-3zm126-3 28-14 15 4-8 2-6-2-6 6-1-4z" fill="#fff" opacity=".62" />
      <path d="M0 77q30-9 87 12t105-2l29-12 31 4 30-11 65 19 53-20v41H0" fill="var(--near)" />
      <path d="M0 85q40 20 125 6t122 1q41 5 62-3t91-5v24H0" fill="var(--water)" />
      <path d="M264 98h45m-28 5h38m-4-12h17m-13 6h10M64 98h30" fill="none" stroke="white" stroke-opacity=".62" stroke-linecap="round" />
      <g fill="var(--ridge)">
        <path d="M400 70c-40 8-42 22-89 25q42 3 24 7l-25 6h90zM0 93l44 10 59 5H0Z" />
        <use v-for="x in trees" :key="x[0]" :href="'#'+fir" :transform="'translate('+x[0]+' '+x[1]+') scale('+x[2]+')'" />
      </g>
      <path d="M267 39q5-1 7 3 2-5 6-5m-17 9q3 0 5 2 1-3 4-3m15-14q3 0 5 2 1-3 4-3" fill="none" stroke="var(--ridge)" stroke-width="1.4" stroke-linecap="round" />
    </svg>
    <!-- Keep the floating balloon on its own surface so the landscape stays static. -->
    <svg v-if="balloon" class="balloon" viewBox="0 0 400 108" preserveAspectRatio="xMaxYMax slice">
      <g>
        <path d="M346 43l3 10h6l3-10" stroke="#9e5744" stroke-width="1.2" fill="none" />
        <path d="M345 45c-4-7-11-12-11-21a18 18 0 0 1 36 0c0 9-7 14-11 21z" fill="#ff845d" />
        <path d="M348 45c-17-31 2-39 4-39-4 3-6 20-1 39zm7 0c8-25 2-36-3-39 12 3 15 18 3 39z" fill="#fff3d4" />
        <path d="M334 24q13 17 36 0c0 7-7 14-11 21h-14q-11-14-11-21" fill="#bd3f37" opacity=".24" />
        <rect x="348" y="50" width="8" height="6" rx="1.5" fill="#97513a" />
      </g>
    </svg>
  </span>
</template>

<script setup>
import { useId } from 'vue'
defineProps({ balloon: Boolean, compact: Boolean })
const fir = useId()
const trees = [[344,80,.5],[350,74,.7],[357,76,.5],[367,66,.85],[380,52,1.24],[390,54,1.08],[398,42,1.5],[14,79,.78],[23,88,.45]]
</script>

<style scoped>
.drawer-landscape {
  --sky: color-mix(in srgb, var(--portal-accent) 17%, var(--portal-surface));
  --horizon: light-dark(#ffe0c8,#8c5161);
  --far: color-mix(in srgb, var(--portal-accent) 29%, var(--portal-surface));
  --near: color-mix(in srgb, var(--portal-accent) 62%, var(--portal-surface));
  --water: color-mix(in srgb, var(--portal-accent) 38%, var(--portal-surface));
  --ridge: color-mix(in srgb, var(--portal-accent) 57%, #181732);
  position:absolute; inset:0; z-index:-1; overflow:hidden; border-radius:inherit; pointer-events:none;
}
.drawer-landscape svg { display:block; width:100%; height:100%; }
.drawer-landscape .balloon { position:absolute; inset:0; }
.drawer-landscape::after {
  content:''; position:absolute; inset:0;
  background:linear-gradient(100deg, var(--portal-accent-soft) 31%, transparent 78%);
}
.drawer-landscape.compact { background:var(--portal-surface); }
.drawer-landscape.compact svg {
  margin-left:auto; width:min(75%, 320px);
  mask-image:linear-gradient(90deg,transparent 5%,black 55%,black 74%,transparent calc(100% - 35px));
  padding-right:35px;
}
.drawer-landscape.compact::after { display:none; }
@media (prefers-reduced-motion:no-preference) {
  html:not([data-ambient-paused],[data-ambient-inactive]) .balloon {
    transform-origin:88% 42%; animation:lift 4s ease-in-out 400ms 2;
  }
  @keyframes lift { 0%,100% { transform:translateY(2px) rotate(-3deg); } 50% { transform:translateY(-3px) rotate(3deg); } }
}
</style>
