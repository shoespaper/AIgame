import { computed, ref, watch } from 'vue'
import { narrationSpeed, useDisplaySettings } from '../stores/displaySettings'

/** 只播放当前段落的可见副本，保留原文供历史记录和读屏使用。
 * @param current 返回当前段落及是否为系统回执，换段或换回合时提供新对象
 * @param paused 正在等待回复或查看历史时暂停播放
 * @param onReveal 逐字更新时跟随阅读位置，立即补全时不调用
 */
export function useNarrationPlayback(
  current: () => { text: string; receiptOnly: boolean },
  paused: () => boolean,
  onReveal: () => void,
) {
  const display = useDisplaySettings()
  const paragraph = computed(current)
  const offset = ref(0)
  const playing = computed(() => offset.value < paragraph.value.text.length)
  const visible = computed(() => paragraph.value.text.slice(0, offset.value))
  const segmenter = typeof Intl.Segmenter === 'function' ? new Intl.Segmenter() : null

  /** 补齐当前段落，不推进页码或回合。 */
  function finish() {
    offset.value = paragraph.value.text.length
  }

  watch([paragraph, () => display.textSpeed, paused], ([part, speed, stopped], [previous], onCleanup) => {
    if (part !== previous) offset.value = 0
    if (part.receiptOnly || speed === narrationSpeed.max || !segmenter) return finish()
    if (stopped || !playing.value) return

    // 按字素分割，组合表情、重音字符以及生僻汉字不会被截断。
    const remaining = segmenter.segment(part.text.slice(offset.value))[Symbol.iterator]()
    const start = performance.now()
    let shown = offset.value === 0 ? 0 : 1
    let frame: number

    /** 按实际经过时间补齐本帧应显示的字数，避免低帧率拖慢播放。
     * @param now 浏览器提供的当前帧时间，单位毫秒
     */
    function tick(now: number) {
      const target = Math.floor((now - start) * speed / 1000) + 1
      if (!playing.value) return
      let end = offset.value
      while (shown < target && end < part.text.length) {
        const next = remaining.next()
        if (next.done) return finish()
        end += next.value.segment.length
        shown++
      }
      if (end !== offset.value) {
        offset.value = end
        onReveal()
      }
      if (playing.value) frame = requestAnimationFrame(tick)
    }
    frame = requestAnimationFrame(tick)
    onCleanup(() => cancelAnimationFrame(frame))
  }, { immediate: true })

  return { visible, playing, finish }
}
