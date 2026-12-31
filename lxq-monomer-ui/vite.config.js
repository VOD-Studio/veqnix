import { defineConfig, loadEnv } from 'vite'
import path from 'path'
import createVitePlugins from './vite/plugins'

// https://vitejs.dev/config/
function appCallback(server) {
  server.middlewares.use((req, res, next) => {
    if (req.url?.split('?')[0] === '/app/oauth/callback') {
      res.setHeader('Cache-Control', 'no-store')
      res.setHeader('Referrer-Policy', 'no-referrer')
      req.url = '/app-oauth-callback.html'
    }
    next()
  })
}

export default defineConfig(({ mode, command }) => {
  const env = loadEnv(mode, process.cwd())
  const { VITE_APP_ENV } = env

  return {
    // 部署生产环境和开发环境下的URL。
    // 默认情况下，vite 会假设你的应用是被部署在一个域名的根路径上
    // 例如 https://example.com/。如果应用被部署在一个子路径上，你就需要用这个选项指定这个子路径。例如，如果你的应用被部署在 https://example.com/admin/，则设置 base 为 /admin/。
    base: VITE_APP_ENV === 'production' ? '/' : '/',
    plugins: [...createVitePlugins(env, command === 'build'), {
      name: 'app-link-fallback',
      configureServer: appCallback,
      configurePreviewServer: appCallback
    }],
    resolve: {
      // https://cn.vitejs.dev/config/#resolve-alias
      alias: {
        // 设置路径
        '~': path.resolve(__dirname, './'),
        // 设置别名
        '@': path.resolve(__dirname, './src')
      },
      // https://cn.vitejs.dev/config/#resolve-extensions
      extensions: ['.mjs', '.js', '.ts', '.jsx', '.tsx', '.json', '.vue']
    },
    // 打包配置
    build: {
      // https://vite.dev/config/build-options.html
      sourcemap: command === 'build' ? false : 'inline',
      outDir: 'dist',
      assetsDir: 'assets',
      chunkSizeWarningLimit: 2000,
      rollupOptions: {
        // 独立发布政策页面和骑行游戏，门户首屏无需加载三维引擎。
        input: {
          index: path.resolve(__dirname, 'index.html'),
          privacy: path.resolve(__dirname, 'privacy.html'),
          unsupportedBrowser: path.resolve(__dirname, 'html/ie.html'),
          terms: path.resolve(__dirname, 'terms.html'),
          pelican: path.resolve(__dirname, 'pelican.html')
        },
        output: {
          // 拆出独立缓存分包：AI 图表 / 框架基础 / Element Plus / 旧门户公共件
          manualChunks(id) {
            if (
              id.includes('/echarts/core') ||
              id.includes('/echarts/charts') ||
              id.includes('/echarts/components') ||
              id.includes('/echarts/renderers') ||
              id.includes('\\echarts\\core') ||
              id.includes('\\echarts\\charts') ||
              id.includes('\\echarts\\components') ||
              id.includes('\\echarts\\renderers')
            ) {
              return 'ai-charts'
            }
            if (id.includes('node_modules')) {
              if (
                id.includes('vue-router') ||
                id.includes('pinia') ||
                id.includes('@vue/') ||
                id.includes('@vue\\') ||
                id.includes('/vue/') ||
                id.includes('\\vue\\') ||
                id.includes('axios') ||
                id.includes('dayjs')
              ) {
                return 'vendor'
              }
            }
          },
          chunkFileNames: 'static/js/[name]-[hash].js',
          entryFileNames: 'static/js/[name]-[hash].js',
          assetFileNames: 'static/[ext]/[name]-[hash].[ext]'
        }
      }
    },
    // vite 相关配置
    server: {
      port: 80,
      host: true,
      open: true,
      // 放行 natapp 内网穿透域名（免费版子域随机变，故放行整个 natappfree.cc 及其子域）
      allowedHosts: ['.natappfree.cc'],
      proxy: {
        // https://cn.vitejs.dev/config/#server-proxy

        '/screen-api': { target: env.VITE_PROXY_TARGET || 'http://localhost:9299', changeOrigin: true, ws: true,

          rewrite: (p) => p.replace(/^\/screen-api/, '') },

        '/statics': { target: env.VITE_PROXY_TARGET || 'http://localhost:9299', changeOrigin: true },

        '/dev-api': {
          target: 'http://localhost:9299',
          changeOrigin: true,
          rewrite: (p) => p.replace(/^\/dev-api/, '')
        }
      }
    },
    //fix:error:stdin>:7356:1: warning: "@charset" must be the first rule in the file
    css: {
      postcss: {
        plugins: [
          {
            postcssPlugin: 'internal:charset-removal',
            AtRule: {
              charset: (atRule) => {
                if (atRule.name === 'charset') {
                  atRule.remove()
                }
              }
            }
          }
        ]
      }
    }
  }
})
