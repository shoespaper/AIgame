import assert from 'node:assert/strict'
import { after, test } from 'node:test'
import { fileURLToPath } from 'node:url'
import { createServer } from 'vite'

const vite = await createServer({
  root: fileURLToPath(new URL('../', import.meta.url)),
  configFile: false, optimizeDeps: { noDiscovery: true },
  server: { middlewareMode: true, ws: false, hmr: false, watch: null },
})
after(() => vite.close())
const client = await vite.ssrLoadModule('/src/api/client.ts')

test('登录通知只让其他标签页刷新，当前页面保留设置深链接', async () => {
  const channels = []
  const navigation = []
  /** 用同步分发模拟浏览器只排除发送通道的行为。 */
  class Channel {
    /** 注册当前通道。 */
    constructor() { channels.push(this) }
    /** 通知同站点的其他通道。 */
    postMessage() { channels.filter(item => item !== this).forEach(item => item.onmessage?.()) }
    /** 关闭测试通道。 */
    close() { channels.splice(channels.indexOf(this), 1) }
  }
  globalThis.BroadcastChannel = Channel
  globalThis.window = { BroadcastChannel: Channel, location: { replace: path => navigation.push(path) } }
  const other = new Channel()
  client.watchSessionChanges()
  client.notifySessionChange()
  assert.deepEqual(navigation, [])
  other.postMessage()
  assert.deepEqual(navigation, ['/'])
})

test('修改密码绑定当前玩家，登录只使用公开操作请求头', async () => {
  client.playerId.value = 'current-player'
  const sent = []
  globalThis.fetch = async (url, init) => {
    sent.push([url, init.method, init.headers.get('X-AIgame-Player')])
    return new Response(null, { status: 204 })
  }
  await client.submitAccount('password', { current: 'example' })
  await client.submitAccount('login', { username: 'Test_User', password: 'test' })
  assert.deepEqual(sent, [
    ['/api/account/password', 'POST', 'current-player'],
    ['/api/account/login', 'POST', 'account'],
  ])
})
