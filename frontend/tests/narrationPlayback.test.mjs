import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { fileURLToPath } from 'node:url'
import { createPinia, setActivePinia } from 'pinia'
import { createServer } from 'vite'
import { effectScope, nextTick, ref } from 'vue'

// 复用项目的 TypeScript 加载器，仅替换浏览器环境和帧时钟。
const vite = await createServer({
  root: fileURLToPath(new URL('../', import.meta.url)),
  configFile: false, optimizeDeps: { noDiscovery: true },
  server: { middlewareMode: true, hmr: false, watch: null },
})
after(() => vite.close())
const { useNarrationPlayback } = await vite.ssrLoadModule('/src/components/useNarrationPlayback.ts')
const { useDisplaySettings, narrationSpeed } = await vite.ssrLoadModule('/src/stores/displaySettings.ts')
const frames = new Map()
const saved = new Map()
let frameId = 0
before(() => {
  globalThis.performance = { now: () => 0 }
  globalThis.window = {
    matchMedia: () => ({ matches: false }),
    localStorage: { getItem: key => saved.get(key) ?? null, setItem: (key, value) => saved.set(key, value) },
  }
  globalThis.requestAnimationFrame = callback => {
    frames.set(++frameId, callback)
    return frameId
  }
  globalThis.cancelAnimationFrame = id => frames.delete(id)
})

/** 推进一帧，验证旧段落的动画已注销。
 * @param elapsed 从本次播放开始经过的毫秒数
 */
function tick(elapsed) {
  assert.equal(frames.size, 1)
  const [callback] = frames.values()
  frames.clear()
  callback(performance.now() + elapsed)
}

test('按字素播放，暂停和调速保持进度，同文换段重新播放，卸载时释放动画', async () => {
  saved.clear()
  setActivePinia(createPinia())
  const display = useDisplaySettings()
  display.textSpeed = 5
  const text = '👩‍🚀e\u0301𠮷沿着小径走向码头。'
  const current = ref({ text, receiptOnly: false })
  const paused = ref(false)
  const scope = effectScope()
  const playback = scope.run(() => useNarrationPlayback(() => current.value, () => paused.value, () => {}))
  tick(0)
  assert.equal(playback.visible.value, '👩‍🚀')
  tick(410)
  assert.equal(playback.visible.value, '👩‍🚀e\u0301𠮷')
  paused.value = true
  await nextTick()
  assert.equal(frames.size, 0)
  paused.value = false
  display.textSpeed = 10
  await nextTick()
  tick(210)
  assert.equal(playback.visible.value, '👩‍🚀e\u0301𠮷沿着')
  playback.finish()
  assert.equal(playback.visible.value, text)
  tick(300)
  assert.equal(frames.size, 0)
  current.value = { text, receiptOnly: false }
  await nextTick()
  tick(0)
  assert.equal(playback.visible.value, '👩‍🚀')
  scope.stop()
  assert.equal(frames.size, 0)
})

test('回执直接显示，切换即时档补全，恢复默认不重播已读文字', async () => {
  saved.set('aigame.display.textSpeed', '10')
  setActivePinia(createPinia())
  const display = useDisplaySettings()
  assert.equal(display.textSpeed, 10)
  const current = ref({ text: '系统回执', receiptOnly: true })
  const scope = effectScope()
  const playback = scope.run(() => useNarrationPlayback(() => current.value, () => false, () => {}))
  assert.equal(playback.visible.value, '系统回执')
  assert.equal(frames.size, 0)
  current.value = { text: '河水拍打着石阶。', receiptOnly: false }
  await nextTick()
  tick(0)
  assert.equal(playback.playing.value, true)
  display.textSpeed = narrationSpeed.max
  await nextTick()
  assert.equal(playback.visible.value, current.value.text)
  display.reset()
  await nextTick()
  assert.equal(display.textSpeed, narrationSpeed.defaultSize)
  assert.equal(playback.playing.value, false)
  assert.equal(frames.size, 0)
  scope.stop()
})
