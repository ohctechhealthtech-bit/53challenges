import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'
import { fileURLToPath, URL } from 'node:url'

// The Base44 Vite plugin is gone. Of what it did, this site needs two
// things, done here: the "@/" import alias, and in development a proxy for
// /api. What it also did is why it went: it injected a page-view tracker that
// posted every page change to Base44 whatever the visitor chose about
// analytics, and editor hooks for the Base44 builder.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  // Where `npm run dev` sends /api: the Java API, or a deployed site.
  const apiTarget = env.VITE_API_PROXY || env.VITE_BASE44_APP_BASE_URL || ''
  return {
    plugins: [react()],
    resolve: {
      alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
    },
    server: apiTarget
      ? { proxy: { '/api': { target: apiTarget, changeOrigin: true, secure: true } } }
      : {},
  }
})
