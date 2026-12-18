import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  plugins: [vue()],
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  server: {
    port: 18112,
    strictPort: true,
    proxy: { '/api': process.env.VITE_API_TARGET || 'http://127.0.0.1:28092' }
  }
})
