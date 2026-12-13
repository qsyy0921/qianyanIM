import { readFileSync } from 'node:fs'
import { Agent } from 'node:https'
import { join } from 'node:path'
import { defineConfig } from 'vite'

export default defineConfig(({ command }) => {
  if (command === 'build' || process.env.VITEST) return {}
  const home = join(process.env.LOCALAPPDATA!, 'qianyanIM', 'dev-001')
  const target = readFileSync(join(home, 'app-url'), 'utf8').trim()
  const ca = readFileSync(join(home, 'app.crt'))
  const split = process.env.QY_SIX === '1'
  const peer = (port: number) => {
    const address = new URL(target)
    if (split) address.port = String(port)
    return { target: address.origin, changeOrigin: true, agent: new Agent({ ca }), secure: true }
  }
  const server = {
    host: 'localhost',
    port: split ? 5174 : 5173,
    strictPort: true,
    proxy: {
      '^/api/v2/(session|registrations)': peer(18610),
      '^/api/v2/(workspace|directory|friend|blocks)': peer(18611),
      '^/api/v4/groups([?]|$)': peer(18612),
      '^/api/(v3/|v[45]/workspace|v4/groups/[^/]+/read-position|v5/conversations/[^/]+/view)': peer(18614),
      '/api': peer(18613),
      '/ws': { ...peer(18615), ws: true },
    },
  }
  return { server, preview: server }
})
