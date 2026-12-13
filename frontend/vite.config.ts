import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const backendTarget =
    env.EXPOSYNC_BACKEND_URL || process.env.EXPOSYNC_BACKEND_URL || 'http://127.0.0.1:8080'

  return {
    plugins: [react(), tailwindcss()],
    optimizeDeps: {
      include: ['uqr'],
    },
    server: {
      host: 'localhost',
      port: 5173,
      strictPort: true,
      proxy: {
        '/api/v1': {
          target: backendTarget,
          changeOrigin: true,
        },
      },
    },
  }
})
