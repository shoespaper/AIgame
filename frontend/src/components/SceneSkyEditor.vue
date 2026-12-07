<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { SkyMask } from '../api/types'
import { drawSkySource, findConnectedColors, loadSceneArt, maxSkySeeds, paintSkySelection, skyHeight, skyWidth } from './sceneSky'

const props = defineProps<{ src: string; mask: SkyMask | null }>()
const emit = defineEmits<{ apply: [mask: SkyMask]; cancel: [] }>()
const dialog = ref<HTMLDialogElement | null>(null)
const source = ref<HTMLCanvasElement | null>(null)
const overlay = ref<HTMLCanvasElement | null>(null)
const tolerance = ref(props.mask?.mode === 'COLOR' ? props.mask.tolerance : 12)
const seeds = ref(props.mask?.mode === 'COLOR' ? [...props.mask.seeds] : [])
const history = ref<number[][]>([])
const highlight = ref(true)
const loaded = ref(false)
const error = ref('')
const selectedCount = ref(0)
const percent = computed(() => (selectedCount.value * 100 / (skyWidth * skyHeight)).toFixed(1))
let pixels: ImageData | null = null
let alive = true

/** 载入原图像素并恢复素材上一版的种子点。 */
async function load() {
  try {
    const image = await loadSceneArt(props.src)
    const context = source.value?.getContext('2d', { willReadFrequently: true })
    if (!alive || !context) return
    drawSkySource(context, image)
    pixels = context.getImageData(0, 0, skyWidth, skyHeight)
    loaded.value = true
    repaint()
  } catch {
    if (alive) error.value = '无法读取图片像素，请重新打开编辑器。'
  }
}

/** 按当前种子和容差刷新高亮与选中面积。 */
function repaint() {
  const context = overlay.value?.getContext('2d')
  if (!pixels || !context) return
  selectedCount.value = paintSkySelection(context, findConnectedColors(pixels, seeds.value, tolerance.value))
}

/** 在不改变容差的情况下替换种子，并记录上一步。
 * @param next 操作后的取色点索引
 */
function changeSeeds(next: number[]) {
  history.value.push(seeds.value)
  seeds.value = next
  repaint()
}

/** 将预览图上的点击映射到固定的像素网格。
 * @param event 原图 Canvas 的点击事件
 */
function sample(event: MouseEvent) {
  if (!pixels || !source.value || seeds.value.length >= maxSkySeeds) return
  const bounds = source.value.getBoundingClientRect()
  const x = Math.floor((event.clientX - bounds.left) * skyWidth / bounds.width)
  const y = Math.floor((event.clientY - bounds.top) * skyHeight / bounds.height)
  if (x < 0 || y < 0 || x >= skyWidth || y >= skyHeight) return
  const seed = y * skyWidth + x
  if (!seeds.value.includes(seed)) changeSeeds([...seeds.value, seed])
}

/** 恢复上一次点击或清空之前的种子，沿用当前容差。 */
function undo() {
  const previous = history.value.pop()
  if (!previous) return
  seeds.value = previous
  repaint()
}

/** 将选区返回给素材绑定表单，等待玩家确认保存。 */
function apply() {
  if (!selectedCount.value) return
  emit('apply', { mode: 'COLOR', tolerance: tolerance.value, seeds: [...seeds.value] })
}

watch(tolerance, repaint)
onMounted(() => {
  dialog.value?.showModal()
  void load()
})
onBeforeUnmount(() => { alive = false })
</script>

<template>
  <dialog ref="dialog" class="sky-editor" aria-labelledby="sky-editor-title" @cancel.prevent="emit('cancel')">
    <h2 id="sky-editor-title">点选天空</h2>
    <p>点击天空选中相连的近色区域。分开的窗格和云层可以分别加选。</p>
    <div class="sky-tools">
      <label for="sky-tolerance">容差
        <input id="sky-tolerance" v-model.number="tolerance" type="range" min="0" max="100" :disabled="!loaded" />
        <output for="sky-tolerance">{{ tolerance }}</output>
      </label>
      <label><input v-model="highlight" type="checkbox" /> 高亮选区</label>
      <button class="quiet-button sky-button" type="button" :disabled="!history.length" @click="undo">撤销</button>
      <button class="quiet-button sky-button" type="button" :disabled="!seeds.length || !loaded" @click="changeSeeds([])">清空选区</button>
    </div>
    <div class="sky-canvas">
      <canvas ref="source" :width="skyWidth" :height="skyHeight" role="img"
        aria-label="点击场景原图上的天空进行取色" @click="sample" />
      <canvas v-show="highlight" ref="overlay" :width="skyWidth" :height="skyHeight" aria-hidden="true" />
    </div>
    <footer>
      <p v-if="error" class="form-error" role="alert">{{ error }}</p>
      <p v-else role="status">
        {{ !loaded ? '正在读取图片…' : !seeds.length ? '点击图片开始取色。'
          : `已选 ${percent}% · ${seeds.length} 个取色点${seeds.length === maxSkySeeds ? '，已达上限' : ''}` }}
      </p>
      <div class="sky-tools">
        <button class="quiet-button sky-button" type="button" @click="emit('cancel')">取消</button>
        <button class="primary-button sky-button" type="button" :disabled="!selectedCount" @click="apply">应用选区</button>
      </div>
    </footer>
  </dialog>
</template>

<style scoped>
.sky-editor { width: min(820px, calc(100% - 22px)); max-height: calc(100dvh - 22px); padding: 14px; color: var(--text); background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius); }
.sky-editor::backdrop { background: #080b13ae; }
.sky-editor h2 { margin: 0 0 5px; font-size: 15px; }
.sky-editor p { margin: 0 0 8px; font-size: 12px; color: var(--muted); }
.sky-tools, .sky-editor footer { display: flex; align-items: center; flex-wrap: wrap; gap: 7px; }
.sky-tools label { display: inline-flex; align-items: center; gap: 5px; font-size: 12px; }
.sky-tools input { accent-color: var(--accent); }
#sky-tolerance { width: min(26vw, 110px); padding: 0; }
.sky-tools input[type="checkbox"] { width: auto; }
.sky-button { min-height: 28px; padding: 0 8px; font-size: 11px; }
.sky-canvas { position: relative; max-width: calc((100dvh - 178px) * 720 / 405); margin: 8px auto; }
.sky-canvas canvas { display: block; width: 100%; height: auto; border-radius: 5px; cursor: crosshair; touch-action: manipulation; }
.sky-canvas canvas[aria-hidden] { position: absolute; inset: 0; pointer-events: none; opacity: .58; }
.sky-editor footer { justify-content: space-between; }
.sky-editor footer p { margin: 0; }
</style>
