import vue from '@vitejs/plugin-vue'

import createAutoImport from './auto-import'
import createSvgIcon from './svg-icon'
import createCompression from './compression'
import createSetupExtend from './setup-extend'

export default function createVitePlugins(viteEnv, isBuild = false) {
  const vitePlugins = [
    vue({
      template: {
        compilerOptions: {
          // kite-player 是 Lit 自定义元素（@violetjs/kite-player），Vue 编译器按原生标签放行
          isCustomElement: (tag) => tag === 'kite-player' || tag === 'kite-track' || tag === 'kite-playlist' || tag === 'kizuna-card'
        }
      }
    })
  ]
  vitePlugins.push(createAutoImport())
  vitePlugins.push(createSetupExtend())
  vitePlugins.push(createSvgIcon(isBuild))
  isBuild && vitePlugins.push(...createCompression(viteEnv))
  return vitePlugins
}
