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
const { downloadLogs, lastFailedRequestId, streamNarration } = await vite.ssrLoadModule('/src/api/client.ts')

test('按回合发送筛选参数，下载附件并提示部分记录和截断', async () => {
  let clicked = false
  const link = { click: () => { clicked = true }, remove: () => {} }
  globalThis.document = { createElement: () => link, body: { append: () => {} } }
  globalThis.window = { setTimeout: callback => callback() }
  globalThis.fetch = async path => {
    assert.equal(path, '/api/settings/logs/export?gameId=game-1&turnId=a-b')
    return new Response('{}\n', { headers: {
      'Content-Type': 'text/plain; charset=UTF-8', 'Content-Disposition': 'attachment; filename="example.log"',
      'X-Log-Count': '1', 'X-Log-Partial': 'true', 'X-Log-Truncated': 'true',
    } })
  }
  const message = await downloadLogs({ gameId: 'game-1', turnId: 'a-b' })
  assert.ok(clicked)
  assert.equal(link.download, 'example.log')
  assert.match(message, /1 条摘要.*部分.*上限/)
})

test('流式回执保留请求 ID，导出空结果不覆盖原 ID', async () => {
  globalThis.fetch = async () => new Response('data: {"type":"complete","result":{"receiptOnly":true}}\n\n', {
    headers: { 'Content-Type': 'text/event-stream', 'X-Request-Id': 'original' },
  })
  await streamNarration({ gameId: 'game-1', id: 'a-b', expectedRevision: 0 }, () => {})
  assert.equal(lastFailedRequestId.value, 'original')
  globalThis.fetch = async path => {
    assert.equal(path, '/api/settings/logs/export?requestId=original')
    return Response.json({ code: 'LOGS_NOT_AVAILABLE', error: '未找到匹配记录', requestId: 'other' }, { status: 404 })
  }
  await assert.rejects(downloadLogs({ requestId: 'original' }), /未找到匹配记录/)
  assert.equal(lastFailedRequestId.value, 'original')
})
