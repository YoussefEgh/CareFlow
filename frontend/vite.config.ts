import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// Keep browser requests same-origin while Spring Boot handles provider lookups.
export default defineConfig({
  plugins: [react()],
  server: { proxy: { '/api': 'http://127.0.0.1:8080' } },
})
