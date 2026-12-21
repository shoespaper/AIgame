import { computed, ref, shallowRef, watch } from 'vue'
import { narrationSpeed, useDisplaySettings } from '../stores/displaySettings'

/** 按方案 B 的出字间隔计算淡入时长，使各档速度都只保留约六七个渐显字。 */
const fadeIntervals = 6.5

/** 当前仍在淡入的字素，以它在原文中的起始偏移标记。 */
interface FadingGlyph {
  offset: number
  text: string
  opacity: number
}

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
  const solid = ref('')
  const fading = shallowRef<FadingGlyph[]>([])
  const playing = computed(() => solid.value.length < paragraph.value.text.length)
  const segmenter = typeof Intl.Segmenter === 'function' ? new Intl.Segmenter() : null
  let offsets: number[] = []
  let progress = 0
  let revealed = 0

  /** 补齐当前段落，不推进页码或回合。 */
  function finish() {
    solid.value = paragraph.value.text
    fading.value = []
  }

  watch([paragraph, () => display.textSpeed, paused], ([part, speed, stopped], [previous], onCleanup) => {
    if (part !== previous) {
      progress = revealed = 0
      solid.value = ''
      fading.value = []
      offsets = []
    }
    if (part.receiptOnly || speed === narrationSpeed.max || !segmenter) return finish()
    if (stopped || !playing.value) return

    // 整段只切分一次。暂停、调速时保留出字进度和每个字的透明度。
    if (!offsets.length) offsets = Array.from(segmenter.segment(part.text), glyph => glyph.index)
    let last = performance.now()
    let frame: number

    /** 按实际经过时间匀速推进，完全显现的字合并为一个文本节点。
     * @param now 浏览器提供的当前帧时间，单位毫秒
     */
    function tick(now: number) {
      if (!playing.value) return
      progress += Math.max(0, now - last) * speed / 1000
      last = now
      const first = Math.max(0, Math.floor(progress - fadeIntervals) + 1)
      const end = Math.min(offsets.length, Math.floor(progress) + 1)
      if (first >= offsets.length) {
        finish()
      } else {
        solid.value = part.text.slice(0, offsets[first])
        const tail: FadingGlyph[] = []
        for (let i = first; i < end; i++) {
          const t = (progress - i) / fadeIntervals
          tail.push({
            offset: offsets[i],
            text: part.text.slice(offsets[i], offsets[i + 1]),
            opacity: t * t * (3 - 2 * t),
          })
        }
        fading.value = tail
      }
      if (end > revealed) {
        revealed = end
        onReveal()
      }
      if (playing.value) frame = requestAnimationFrame(tick)
    }
    frame = requestAnimationFrame(tick)
    onCleanup(() => cancelAnimationFrame(frame))
  }, { immediate: true })

  return { solid, fading, playing, finish }
}
