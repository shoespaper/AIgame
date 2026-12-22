import { ref, watch } from 'vue'
import { defineStore } from 'pinia'

/** 在设置菜单和游戏工具栏之间共享导出方式，只在本机保存选项。 */
export const useLogSettings = defineStore('logSettings', () => {
  const key = 'aigame.logs.mode'
  const mode = ref<'file' | 'id'>('file')
  try {
    if (window.localStorage.getItem(key) === 'id') mode.value = 'id'
  } catch { /* 本地存储不可用时沿用文件导出。 */ }
  watch(mode, value => {
    try { window.localStorage.setItem(key, value) }
    catch { /* 本次选择仍在当前页面生效。 */ }
  })
  return { mode }
})
