import { ref, watch } from 'vue'
import { defineStore } from 'pinia'

export const narrationFont = { min: 14, max: 24, defaultSize: 17 } as const
export const narrationTransparency = { min: 0, max: 75, defaultSize: 5 } as const
/** 滑块最右端为即时显示，其余各档以每秒字数计。 */
export const narrationSpeed = { min: 5, max: 65, step: 5, defaultSize: 30 } as const

/** 读写本机的数值偏好，缺失或超出范围时使用默认值。
 * @param key 偏好的本地存储键名
 * @param limits 偏好的最小值、最大值、默认值和可选步长
 */
function displayValue(key: string, limits: { min: number; max: number; defaultSize: number; step?: number }) {
  const value = ref(limits.defaultSize)
  try {
    const saved = window.localStorage.getItem(key)
    const number = Number(saved)
    if (saved !== null && Number.isInteger(number) && number >= limits.min && number <= limits.max
      && (number - limits.min) % (limits.step ?? 1) === 0) value.value = number
  } catch { /* 本地存储不可用时使用默认值。 */ }
  watch(value, next => {
    try { window.localStorage.setItem(key, String(next)) }
    catch { /* 本地存储不可用时保留本次调整。 */ }
  })
  return value
}

/** 管理本机的游戏显示偏好，并在游戏页与设置菜单之间共享。 */
export const useDisplaySettings = defineStore('displaySettings', () => {
  const narrationFontSize = displayValue('aigame.display.narrationFontSize', narrationFont)
  const gmTransparency = displayValue('aigame.display.gmTransparency', narrationTransparency)
  const defaultSpeed = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    ? narrationSpeed.max : narrationSpeed.defaultSize
  const textSpeed = displayValue('aigame.display.textSpeed', { ...narrationSpeed, defaultSize: defaultSpeed })
  /** 恢复正文、播放速度和底板的默认显示设置。 */
  function reset() {
    narrationFontSize.value = narrationFont.defaultSize
    gmTransparency.value = narrationTransparency.defaultSize
    textSpeed.value = defaultSpeed
  }
  return { narrationFontSize, gmTransparency, textSpeed, reset }
})
