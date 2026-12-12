import { readFileSync } from 'node:fs'
import { Agent } from 'node:https'
import { join } from 'node:path'
import { defineConfig } from 'vite'

export default defineConfig(({ command }) => {
  if (command === 'build' || process.env.VITEST) return {}
  const home = join(process.env.LOCALAPPDATA!, 'qianyanIM', 'dev-001')
  const target = readFileSync(join(home, 'app-url'), 'utf8').trim()
  const ca = readFileSync(join(home, 'app.crt'))
  const server = {
    host: 'localhost',
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': { target, changeOrigin: true, agent: new Agent({ ca }), secure: true },
      '/ws': { target, changeOrigin: true, agent: new Agent({ ca }), ws: true, secure: true },
    },
  }
  return { server, preview: server }
})
