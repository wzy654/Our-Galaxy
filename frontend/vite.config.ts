import { fileURLToPath, URL } from 'node:url'
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import AutoImport from 'unplugin-auto-import/vite'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')

  const elementPlus = ElementPlusResolver({ importStyle: mode === 'test' ? false : 'css' })
  return {
    plugins: [
      vue(),
      // Element Plus 按需引入：组件与 ElMessage/ElMessageBox 由解析器自动导入并附带样式。
      AutoImport({
        resolvers: [elementPlus],
        dts: 'src/types/auto-imports.d.ts',
      }),
      Components({
        resolvers: [elementPlus],
        dts: 'src/types/components.d.ts',
      }),
    ],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    build: {
      // three.js 体积较大但只在场景路由加载，单独成块便于长期缓存。
      chunkSizeWarningLimit: 700,
      rollupOptions: {
        output: {
          manualChunks(id) {
            if (!id.includes('node_modules')) return undefined
            if (id.includes('/world-atlas/')) return 'travel-land'
            if (id.includes('three')) return 'three'
            if (id.includes('/vue/') || id.includes('/vue-router/') || id.includes('/pinia/')) {
              return 'vue-core'
            }
            if (id.includes('/axios/')) return 'axios'
            return undefined
          },
        },
      },
    },
    server: {
      host: '0.0.0.0',
      port: 5173,
      strictPort: true,
      proxy: {
        '/api': {
          target: env.VITE_API_PROXY_TARGET || 'http://localhost:8080',
          changeOrigin: true,
        },
      },
    },
  }
})
