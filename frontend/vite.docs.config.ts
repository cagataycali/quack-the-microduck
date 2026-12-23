import { copyFileSync, mkdirSync } from 'node:fs'
import { defineConfig } from 'vite'

// The docs site's 3D scenes: src/docs/motion.ts and the duck's model, built into docs/assets/motion/ (not committed).
// `make docs` and the docs workflow run it before MkDocs.
const out = '../docs/assets/motion'

export default defineConfig({
  publicDir: false,
  build: {
    target: 'es2022',
    outDir: out,
    emptyOutDir: true,
    assetsInlineLimit: 0,
    rollupOptions: {
      input: 'src/docs/motion.ts',
      // The 3D (src/docs/world.ts) shares small parts with the entry and takes them from there.
      preserveEntrySignatures: 'allow-extension',
      output: { format: 'es', entryFileNames: 'motion.js', chunkFileNames: '[name]-[hash].js' },
    },
  },
  plugins: [
    {
      name: 'duck-model',
      writeBundle() {
        mkdirSync(out, { recursive: true })
        copyFileSync('public/duck.bin', out + '/duck.bin')
      },
    },
  ],
})
