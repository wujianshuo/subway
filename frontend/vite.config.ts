import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  // 默认打到本机 8080；用 Docker 起后端时把 VITE_API_PROXY 指到 http://localhost:18080。
  const apiProxy = env.VITE_API_PROXY || 'http://localhost:8080'
  return {
    plugins: [vue()],
    server: { port: 5173, proxy: { '/api': { target: apiProxy, changeOrigin: true } } },
    preview: { port: 4173, proxy: { '/api': { target: apiProxy, changeOrigin: true } } },
  }
})
