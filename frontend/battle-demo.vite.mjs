import { randomUUID } from 'node:crypto'
import { readFile, writeFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 仅本机试玩进程加载。独立目录只存放本次验收的快照和试玩副本。
const root = resolve('../.evaluation/2026-12-26-battle/playground')
const host = '127.0.0.1:5199'
const presets = new Set(['ready', 'start', 'charge', 'history'])

/**
 * 复制独立试玩档，连同行动前快照一起绑定新游戏标识。
 * @param preset 白名单内的场景名
 */
async function createTrial(preset) {
  const game = JSON.parse(await readFile(resolve(root, 'seeds', preset + '.json'), 'utf8'))
  const id = 'battle-' + randomUUID()
  game.gameId = game.state.gameId = id
  for (const turn of game.timeline.turns ?? []) turn.before.gameId = id
  await writeFile(resolve(root, 'saves', id + '.json'), JSON.stringify(game), { flag: 'wx' })
  return id
}

export default defineConfig({
  plugins: [vue(), {
    name: 'local-battle-demo',
    /** 注册本机试玩页和新建副本入口。@param server 开发服务器 */
    configureServer(server) {
      server.middlewares.use('/battle-lab', async (req, res, next) => {
        try {
          res.setHeader('Cache-Control', 'no-store')
          if (req.headers.host !== host) return res.writeHead(403).end()
          if (req.method === 'GET' && req.url === '/') {
            const page = await readFile(resolve('../docs/battle-lab.html'))
            return res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' }).end(page)
          }
          const preset = req.url.slice(1)
          if (req.method !== 'POST' || req.headers.origin !== 'http://' + host || !presets.has(preset))
            return res.writeHead(403).end()
          const id = await createTrial(preset)
          res.writeHead(303, { Location: '/game/' + id }).end()
        } catch (error) { next(error) }
      })
    }
  }],
  server: { host: '127.0.0.1', port: 5199, strictPort: true,
    proxy: { '/api': { target: 'http://127.0.0.1:59259', changeOrigin: true } } }
})
