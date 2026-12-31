<template>
  <div class="game-ink-motif" :data-game="game" aria-hidden="true">
    <svg v-if="game === 'werewolf'" viewBox="0 0 162 160">
      <circle cx="85" cy="74" r="65" fill="#ad4631" opacity=".79"/>
      <path d="M2 101Q55 91 114 95L70 99L153 102Q66 106 2 101M7 83L112 80L104 84L35 86Z" fill="#fbf6e6" opacity=".75"/>
      <path d="M4 144L29 139Q36 121 51 109L43 111L56 96L50 97L66 82L62 84Q72 67 75 53L91 70L102 66L133 36L145 42L132 64L143 61L128 73L115 77L107 91L113 107L105 102L119 133L137 136L160 148L84 144L102 151L6 147Z" fill="#203332"/>
      <path d="M48 136L73 105L61 112L84 85L84 63L96 77L101 82L87 80L88 91L75 109L79 103Z" fill="#4f6660"/>
      <path d="M114 64L108 71L112 71Z" fill="#faeacc"/><path d="M0 154L52 151L118 155L83 157Z" fill="#455954"/>
    </svg>
    <svg v-else-if="game === 'pelican'" viewBox="0 0 280 195">
      <g fill="none" stroke="#435a56" stroke-width="2" opacity=".7"><path d="M5 93L92 91M20 104L61 105M0 139L34 138M32 75L86 74M4 162L26 161M34 182L83 183M183 182L266 182"/></g>
      <ellipse cx="141" cy="181" rx="116" ry="6" fill="#536b602a"/>
      <g v-for="x in [72,214]" :key="x" :transform="`translate(${x},139)`">
        <circle r="42" fill="#f7f1e9" fill-opacity=".6" stroke="#172b29" stroke-width="7"/>
        <circle r="34" fill="none" stroke="#344943" stroke-width="1.5"/>
        <path v-for="i in 14" :key="i" d="M0 0L0 37" stroke="#546964" stroke-width="1.2" :transform="`rotate(${i * 360 / 14})`"/>
        <circle r="6" fill="#2c3a36"/>
      </g>
            <path d="M72 139L104 88L134 139L72 139M134 139L187 89L104 88M214 139L187 89L183 73H203M104 88L98 76" fill="none" stroke="#a23627" stroke-width="6" stroke-linejoin="round"/>
      <path d="M85 77H113" stroke="#263932" stroke-width="7" stroke-linecap="round"/>
      <path d="M107 83L131 108L111 138L139 137M127 83L156 106L149 130L166 133" stroke="#cb6834" stroke-width="7" fill="none" stroke-linecap="round" stroke-linejoin="round"/>
      <path d="M47 50L91 56Q106 42 136 47L148 28Q149 5 169 6Q188 6 187 25L172 42Q158 52 156 73Q123 98 90 79L77 67Z" fill="#fffdf3" stroke="#243b37" stroke-width="3"/>
      <path d="M73 54Q119 39 134 61Q105 79 73 54M134 56L178 73L188 69L168 60L142 44Z" fill="#374b42"/>
      <path d="M174 29Q201 21 246 38Q227 40 221 49Q202 68 174 37Z" fill="#e1a54a" stroke="#613d26" stroke-width="2.5"/><path d="M179 33L240 38L187 39Z" fill="#973b21"/>
      <path d="M166 40L109 21L121 31L72 21Q88 35 137 40L150 46L143 50L156 56Z" fill="#b44029"/>
      <circle cx="172" cy="23" r="4.2" fill="#1a2b2a"/><path d="M160 19L175 16" stroke="#192c2a" stroke-width="3"/>
    </svg>
    <template v-else-if="game === 'mahjong'">
      <i><svg viewBox="0 0 30 44">
        <g v-for="([x,y],i) in [[8,9],[22,9],[15,22],[8,35],[22,35]]" :key="i" :transform="`translate(${x} ${y})`" :color="i === 2 ? '#ae3f2b' : '#29574e'">
          <circle r="5" fill="none" stroke="currentColor" stroke-width="2" /><circle r="2" fill="currentColor" />
        </g>
      </svg></i>
      <i>中</i>
      <i><svg viewBox="0 0 30 44">
        <path v-for="n in 8" :key="n" :transform="`translate(${n%2?8:22} ${6+10*Math.floor((n-1)/2)})`"
              d="M-2 -4h4v3.5h-4zM-2 0h4v4h-4zM-3 -3h6v1h-6zM-3 3h6v1h-6z" :fill="n===3||n===6 ? '#ae3f2b' : '#29574e'" />
      </svg></i>
    </template>
    <template v-else-if="game === 'nms'">
      <i v-for="([title, art]) in [['上强度','pine'],['画大饼','mountain'],['摸鱼','boats']]" :key="art">
        <YunduArt :scene="art" /><b>{{ title }}</b>
      </i>
    </template>
    <template v-else-if="game === 'ddz'">
      <i v-for="([rank,suit]) in [['A','♠'],['K','♥'],['Q','♠']]" :key="rank">
        <b>{{ rank }}</b>{{ suit }}<b>{{ rank }}</b>
      </i>
    </template>
  </div>
</template>

<script setup>
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
defineProps({ game: { type: String, required: true } })
</script>
