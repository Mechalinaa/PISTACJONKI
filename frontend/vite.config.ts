import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    // Zajęty port = błąd zamiast cichego przejścia na inny port.
    // Inny port oznaczałby inny origin, którego backend nie ma na liście CORS.
    strictPort: true,
  },
})
