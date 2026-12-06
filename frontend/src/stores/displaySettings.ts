import { ref, watch } from 'vue'
import { defineStore } from 'pinia'

export const narrationFont = { min: 14, max: 24, defaultSize: 17 } as const
const storageKey = 'aigame.display.narrationFontSize'

/** 读取当前浏览器保存的正文字号，缺失或超出范围时使用默认值。 */
function readNarrationFontSize(): number {
  try {
    const size = Number(window.localStorage.getItem(storageKey))
    if (Number.isInteger(size) && size >= narrationFont.min && size <= narrationFont.max) return size
  } catch { /* 本地存储不可用时仍可调节本次字号。 */ }
  return narrationFont.defaultSize
}

/** 管理本机的游戏显示偏好，并在游戏页与设置菜单之间共享。 */
export const useDisplaySettings = defineStore('displaySettings', () => {
  const narrationFontSize = ref(readNarrationFontSize())
  watch(narrationFontSize, size => {
    try { window.localStorage.setItem(storageKey, String(size)) }
    catch { /* 本地存储不可用时保留本次调整。 */ }
  })
  return { narrationFontSize }
})
