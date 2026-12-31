<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { playerId, signOut } from '../api/client'
import LogExportButton from './LogExportButton.vue'
import { useLogSettings } from '../stores/logSettings'
import { narrationFont, narrationSpeed, narrationTransparency, useDisplaySettings } from '../stores/displaySettings'

defineProps<{ showLogExport: boolean }>()
const route = useRoute()
const router = useRouter()
const display = useDisplaySettings()
const speedLabel = computed(() => display.textSpeed === narrationSpeed.max ? '即时显示' : `${display.textSpeed} 字/秒`)
const settingsOpen = ref(false)
const panel = ref<'display' | 'logs' | null>(null)
const logs = useLogSettings()
const settingsGroup = ref<HTMLElement | null>(null)
const settingsToggle = ref<HTMLButtonElement | null>(null)

/** 顶部主导航项，带 phase 的项通过查询参数区分同一路径下的不同视图。 */
interface NavItem { label: string; path: string; phase?: string }

const items: NavItem[] = [
  { label: '总览', path: '/' },
  { label: '创建新冒险', path: '/game', phase: 'selection' },
  { label: '世界书', path: '/worldbooks' },
  { label: '存档', path: '/game', phase: 'saves' },
  { label: '图片素材库', path: '/images' },
]

/** 判断导航项是否对应当前页面。
 * @param item 导航项
 */
function isActive(item: NavItem): boolean {
  if (item.phase !== undefined) {
    const phase = route.query.phase ?? 'selection'
    return route.path === item.path && phase === item.phase
  }
  return route.path === item.path
}

/** 跳转到导航项。
 * @param item 导航项
 */
function go(item: NavItem) {
  if (item.phase !== undefined) router.push({ path: item.path, query: item.phase === 'saves' ? { phase: 'saves' } : {} })
  else router.push(item.path)
}

/** 点击设置区域外时收起子项。
 * @param event 页面上的点击事件
 */
function closeOnOutsideClick(event: MouseEvent) {
  if (event.target instanceof Node && !settingsGroup.value?.contains(event.target)) settingsOpen.value = false
}

/** 按 Escape 收起设置子项，并把键盘焦点移回触发按钮。
 * @param event 页面上的键盘事件
 */
function closeOnEscape(event: KeyboardEvent) {
  if (!settingsOpen.value || event.key !== 'Escape') return
  settingsOpen.value = false
  settingsToggle.value?.focus()
}

/** 收起菜单并进入现有模型配置页面。 */
function openModelSettings() {
  settingsOpen.value = false
  void router.push('/settings')
}

watch(settingsOpen, open => { if (!open) panel.value = null })
watch(() => route.fullPath, () => { settingsOpen.value = false })
onMounted(() => {
  document.addEventListener('click', closeOnOutsideClick)
  document.addEventListener('keydown', closeOnEscape)
})
onBeforeUnmount(() => {
  document.removeEventListener('click', closeOnOutsideClick)
  document.removeEventListener('keydown', closeOnEscape)
})
</script>

<template>
  <header class="onboarding-nav top-nav">
    <button class="onboarding-brand" type="button" aria-label="返回首页" @click="router.push('/')">AIgame</button>
    <nav aria-label="主导航">
      <template v-for="item in items" :key="item.label">
        <span v-if="isActive(item)" class="active">{{ item.label }}</span>
        <button v-else type="button" @click="go(item)">{{ item.label }}</button>
      </template>
      <div ref="settingsGroup" class="nav-settings">
        <button ref="settingsToggle" type="button" :class="{ active: route.path === '/settings' }"
                :aria-expanded="settingsOpen" aria-controls="settings-options" @click="settingsOpen = !settingsOpen">
          设置
        </button>
        <div v-show="settingsOpen" id="settings-options" class="nav-settings-options">
          <button type="button" @click="openModelSettings">{{ playerId ? '账号与模型' : '模型配置' }}</button>
          <button type="button" :aria-expanded="panel === 'display'" aria-controls="display-settings"
            @click="panel = panel === 'display' ? null : 'display'">显示设置</button>
          <button v-if="playerId" type="button" @click="signOut">退出登录</button>
          <button v-else type="button" :aria-expanded="panel === 'logs'" aria-controls="log-settings"
            @click="panel = panel === 'logs' ? null : 'logs'">日志设置</button>
          <section v-if="!playerId" v-show="panel === 'logs'" id="log-settings" class="settings-panel" aria-labelledby="log-settings-title">
            <h2 id="log-settings-title">导出内容</h2>
            <label><input v-model="logs.mode" type="radio" name="log-mode" value="file" />日志文件（.log）</label>
            <label><input v-model="logs.mode" type="radio" name="log-mode" value="id" />请求 ID</label>
            <LogExportButton v-if="showLogExport" />
            <p v-else>从左侧「保存」上方操作</p>
          </section>
          <section v-show="panel === 'display'" id="display-settings" class="settings-panel"
            aria-labelledby="display-settings-title">
            <h2 id="display-settings-title">显示设置</h2>
            <div class="font-size-row">
              <label for="narration-font-size">正文大小</label>
              <output for="narration-font-size">{{ display.narrationFontSize }} px</output>
            </div>
            <input id="narration-font-size" v-model.number="display.narrationFontSize" type="range"
              :min="narrationFont.min" :max="narrationFont.max" step="1" />
            <div class="font-size-row">
              <label for="gm-text-speed">GM 文字速度</label>
              <output for="gm-text-speed">{{ speedLabel }}</output>
            </div>
            <input id="gm-text-speed" v-model.number="display.textSpeed" type="range" :aria-valuetext="speedLabel"
              :min="narrationSpeed.min" :max="narrationSpeed.max" :step="narrationSpeed.step" />
            <div class="font-size-row">
              <label for="gm-transparency">GM 输出框透明度</label>
              <output for="gm-transparency">{{ display.gmTransparency }}%</output>
            </div>
            <input id="gm-transparency" v-model.number="display.gmTransparency" type="range"
              :min="narrationTransparency.min" :max="narrationTransparency.max" step="5" />
            <button class="reset-font-size" type="button" @click="display.reset">恢复默认</button>
          </section>
        </div>
      </div>
    </nav>
  </header>
</template>

<style scoped>
.top-nav { position: relative; z-index: 5; }
.top-nav nav { white-space: nowrap; }
.nav-settings-options { max-height: calc(100dvh - 72px); overflow-y: auto; }
.settings-panel { width: 200px; margin: 4px 5px 0; padding: 10px 4px 4px; border-top: 1px solid var(--line); }
.settings-panel h2 { margin: 0 0 9px; color: var(--text); font-family: inherit; font-size: 13px; font-weight: 600; }
#log-settings label { display: flex; align-items: center; gap: 8px; min-height: 32px; cursor: pointer; color: var(--text); }
.settings-panel input[type="radio"] { width: auto; margin: 0; accent-color: var(--accent); }
.settings-panel p { margin: 6px 0 0; font-size: 12px; color: var(--muted); }
.font-size-row { display: flex; justify-content: space-between; gap: 10px; }
.font-size-row output { color: var(--accent-strong); font-variant-numeric: tabular-nums; }
.settings-panel input[type="range"] { display: block; margin: 8px 0; padding: 0; accent-color: var(--accent); }
.top-nav nav .settings-panel .reset-font-size { min-height: 28px; padding: 3px 5px; text-align: right; font-size: 11px; }
@media (max-width: 460px) {
  .top-nav { gap: 10px; padding-inline: 8px; }
  .top-nav nav { gap: 8px; flex-wrap: wrap; }
  .nav-settings { position: static; }
  .nav-settings-options { top: 100%; }
}
@media (max-width: 390px) {
  .top-nav { flex-direction: column; align-items: stretch; }
  .onboarding-brand { align-self: flex-start; }
  .top-nav nav { justify-content: space-between; gap: 6px; }
}
</style>
