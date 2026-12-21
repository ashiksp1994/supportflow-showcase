import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  // The Markdown pages live in ../docs (so they also read well on GitHub); let the dev server serve them.
  server: { fs: { allow: ['..'] } },
})
