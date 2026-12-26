<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import type { EngineActionChoice } from '../api/types'

const props = defineProps<{ choices: EngineActionChoice[]; labels: ReadonlyMap<string, string>; acting: boolean; hint: string }>()
const emit = defineEmits<{ execute: [choice: EngineActionChoice] }>()
const open = ref(false)
const anchor = ref<HTMLElement | null>(null)
const trigger = ref<HTMLButtonElement | null>(null)
const panel = ref<HTMLElement | null>(null)
const available = computed(() => props.choices.filter(choice => !choice.presentation?.unavailableReason))
const unavailable = computed(() => props.choices.filter(choice => choice.presentation?.unavailableReason))

/** 在行动按钮上方显示面板并聚焦首个合法动作。 */
async function toggle() {
  if (open.value) {
    close()
    return
  }
  open.value = true
  await nextTick()
  const focusTarget = panel.value?.querySelector('button') ?? panel.value
  focusTarget?.focus({ preventScroll: true })
}

/** 关闭行动面板并按关闭来源恢复焦点。
 * @param restoreFocus 是否将焦点返回到行动按钮
 */
function close(restoreFocus = true) {
  if (!open.value) return
  open.value = false
  if (restoreFocus) trigger.value?.focus({ preventScroll: true })
}

/** 面板外的点击关闭面板。
 * @param event 页面收到的鼠标点击事件
 */
function dismissOutside(event: MouseEvent) {
  if (event.target instanceof Node && !anchor.value?.contains(event.target)) close(false)
}

/** Escape 关闭面板并返回行动按钮。
 * @param event 页面收到的键盘事件
 */
function dismissWithEscape(event: KeyboardEvent) {
  if (event.key === 'Escape' && open.value) {
    event.preventDefault()
    close()
  }
}

/** 提交当前有效选项并关闭面板。
 * @param choice 服务端提供的当前可执行选项
 */
function execute(choice: EngineActionChoice) {
  if (props.acting) return
  close()
  emit('execute', choice)
}

watch(() => props.acting, acting => { if (acting) close(false) })
onMounted(() => {
  document.addEventListener('click', dismissOutside)
  document.addEventListener('keydown', dismissWithEscape)
})
onUnmounted(() => {
  document.removeEventListener('click', dismissOutside)
  document.removeEventListener('keydown', dismissWithEscape)
})
</script>

<template>
  <div ref="anchor" class="action-anchor">
    <button ref="trigger" class="secondary-button compact-control" type="button" :disabled="acting"
      :aria-expanded="open" aria-controls="available-actions" @click="toggle">行动</button>
    <section v-if="open" id="available-actions" ref="panel" class="action-popover"
      aria-labelledby="available-actions-title" tabindex="-1">
      <h3 id="available-actions-title">行动 · 点击立即执行</h3>
      <div v-if="available.length" class="action-list">
        <button v-for="choice in available" :key="choice.id" class="secondary-button compact-control" type="button"
          :disabled="acting" @click="execute(choice)">{{ labels.get(choice.id) ?? choice.label }}</button>
      </div>
      <p v-else-if="!hint && !unavailable.length">当前没有可执行的行动。</p>
      <p v-if="hint">{{ hint }}</p>
      <p v-for="choice in unavailable.filter(row => row.presentation?.unavailableReason !== hint)" :key="choice.id">
        {{ labels.get(choice.id) ?? choice.label }} · {{ choice.presentation?.unavailableReason }}
      </p>
    </section>
  </div>
</template>

<style scoped>
.action-anchor { position: relative; flex: 0 0 auto; }
.action-popover {
  position: absolute; bottom: calc(100% + 8px); left: 0; z-index: 3;
  width: min(360px, calc(100vw - 80px)); max-height: min(280px, 45vh); overflow-y: auto;
  padding: 12px 14px; border: 1px solid var(--line); border-radius: var(--radius);
  background: var(--surface); box-shadow: 0 8px 22px #0009;
}
.action-popover h3 { margin: 0 0 8px; font-size: 14px; }
.action-popover p { overflow-wrap: anywhere; margin: 6px 0 0; color: var(--muted); font-size: 12px; }
.action-list { display: flex; flex-wrap: wrap; gap: 6px; }
.action-list button { min-width: 0; white-space: normal; overflow-wrap: anywhere; }
</style>
