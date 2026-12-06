<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  ApiError, getSceneBackground, getSceneImageJob, saveSceneBinding, sceneAssetUrl,
  scenePreviewUrl, selectSceneBackground, startSceneImage, createRequestId,
} from '../api/client'
import type { ImageJob, SceneAsset, SceneBackground, SceneGeneration, SceneSelection } from '../api/types'
import SceneTypeSelect from './SceneTypeSelect.vue'
import { commonSceneTypes, sceneTypeLabel } from './sceneTypes'

const props = defineProps<{ gameId: string; location: string; revision: number; turnCount: number }>()
const emit = defineEmits<{ background: [url: string] }>()
const scene = ref<SceneBackground | null>(null)
const type = ref('')
const name = ref('')
const prompt = ref('')
const assetId = ref('')
const job = ref<ImageJob | null>(null)
const form = ref<'generate' | 'bind' | null>(null)
const editing = ref<SceneAsset | null>(null)
const makeDefault = ref(false)
const error = ref('')
const message = ref('')
const busy = ref(false)
const ready = computed(() => job.value?.state === 'READY')
const sameScene = computed(() => Boolean(job.value && job.value.sceneContextId === scene.value?.sceneContextId))
const pending = computed(() => job.value?.state === 'GENERATING')
const canGenerate = computed(() => Boolean(scene.value?.imageModelConfigured && !scene.value.background))
const sceneTypes = computed(() => [...new Set([
  ...commonSceneTypes,
  ...Object.keys(scene.value?.typeLabels ?? {}),
  scene.value?.sceneType,
  job.value?.sceneType,
  ...(scene.value?.assets.map(asset => asset.sceneType) ?? []),
].filter((id): id is string => Boolean(id)))])
let polling: number | undefined
let lookup = 0
let alive = true
let submitted: SceneGeneration | null = null
const jobKey = `aigame.imageJob.${props.gameId}`

/** 将服务端场景投影为当前背景和右栏初始字段。
 * @param state 本次读取的场景与素材数据
 */
function showScene(state: SceneBackground) {
  const changed = scene.value?.sceneContextId !== state.sceneContextId
  scene.value = state
  if (changed && form.value === 'generate' && !pending.value && !busy.value) closeForm()
  if (changed && !form.value) prompt.value = state.prompt
  if (!form.value) type.value = state.sceneType ?? ''
  if (!state.assets.some(asset => asset.id === assetId.value)) assetId.value = ''
  emit('background', state.background ? sceneAssetUrl(props.gameId, state.background.id) : '')
}

/** 刷新当前匹配，包括同地点的新叙述与回执换场。 */
async function refresh() {
  const version = ++lookup
  try {
    const data = await getSceneBackground(props.gameId)
    if (alive && version === lookup) showScene(data)
  } catch (cause) {
    if (alive && version === lookup) report(cause)
  }
}

/** 向玩家显示可读的请求失败信息。
 * @param cause 请求错误
 */
function report(cause: unknown) { error.value = cause instanceof Error ? cause.message : '场景背景操作失败。' }

/** 记住任务，刷新页面后可以继续查看。
 * @param id 生图任务标识，空值清除恢复记录
 */
function remember(id: string | null) {
  try {
    if (id) localStorage.setItem(jobKey, id)
    else localStorage.removeItem(jobKey)
  } catch { /* 浏览器禁用本地存储时仅在本页跟踪任务。 */ }
}

/** 接收任务状态、补齐绑定表单并安排下次查询。
 * @param result 服务端确认的状态
 */
function showJob(result: ImageJob) {
  if (!alive) return
  if (result.state === 'SAVED') {
    remember(null)
    form.value = null
    job.value = null
    submitted = null
    return
  }
  job.value = result
  if (result.state === 'GENERATING') {
    if (polling !== undefined) window.clearTimeout(polling)
    polling = window.setTimeout(() => void readJob(result.id), 1500)
  }
  if (result.state === 'READY') {
    editing.value = null
    if (form.value !== 'bind') type.value = result.sceneType ?? ''
    form.value = 'bind'
    if (!name.value) name.value = result.location || '场景背景'
  }
  if (result.state === 'FAILED') {
    error.value = result.error ?? '生图失败，可以重新生成。'
    form.value = 'generate'
  }
}

/** 查询任务并按当前状态继续恢复。
 * @param id 待查询任务标识
 */
async function readJob(id: string) {
  try {
    const response = await getSceneImageJob(props.gameId, id)
    if (!alive) return
    prompt.value = response.prompt
    showJob(response)
  } catch (cause) {
    if (!alive) return
    if (cause instanceof ApiError && cause.status === 404) {
      remember(null)
      if (!submitted) return
    }
    report(cause)
  }
}

/** 打开绘图描述表单，供玩家确认后提交。 */
function openGeneration() {
  if (!canGenerate.value) return
  form.value = 'generate'
  error.value = ''
  message.value = ''
  if (!submitted || submitted.sceneContextId !== scene.value?.sceneContextId) prompt.value = scene.value?.prompt ?? ''
}

/** 提交一次生图请求，连接失败时可用原请求 ID 重试。 */
async function generate() {
  const context = scene.value?.sceneContextId
  if (!context || !canGenerate.value || !prompt.value.trim() || busy.value || pending.value) return
  busy.value = true
  error.value = ''
  message.value = ''
  const input = prompt.value.trim()
  if (!submitted || submitted.sceneContextId !== context || submitted.prompt !== input || job.value?.state === 'FAILED') {
    submitted = { requestId: createRequestId(), sceneContextId: context, prompt: input }
  }
  try {
    remember(submitted.requestId)
    showJob(await startSceneImage(props.gameId, submitted))
  } catch (cause) { report(cause) }
  finally { busy.value = false }
}

/** 保存人工场景类型或应用素材。
 * @param selection 需要更新的类型或图片标识
 */
async function select(selection: Omit<SceneSelection, 'sceneContextId'>) {
  if (!scene.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    const version = ++lookup
    const result = await selectSceneBackground(props.gameId, { ...selection, sceneContextId: scene.value.sceneContextId })
    if (alive && version === lookup) showScene(result)
  } catch (cause) { report(cause) }
  finally { busy.value = false }
}

/** 打开已匹配素材的绑定表单。 */
function editBinding() {
  if (!scene.value?.background) return
  editing.value = scene.value.background
  name.value = editing.value.name
  type.value = editing.value.sceneType
  makeDefault.value = false
  form.value = 'bind'
  message.value = ''
  error.value = ''
}

/** 保存素材绑定并刷新当前场景。 */
async function bind() {
  const target = editing.value?.id ?? job.value?.id
  if (!target || busy.value) return
  const generated = editing.value === null
  const apply = generated && sameScene.value
  busy.value = true
  error.value = ''
  try {
    await saveSceneBinding(props.gameId, target, { name: name.value, sceneType: type.value, makeDefault: makeDefault.value }, generated)
    if (!alive) return
    closeForm()
    message.value = apply ? '背景已保存并应用。' : '素材绑定已保存。'
    await refresh()
  } catch (cause) { report(cause) }
  finally { busy.value = false }
}

/** 关闭预览或表单，结束对当前任务的追踪。 */
function closeForm() {
  if (form.value && !editing.value) {
    remember(null)
    submitted = null
    job.value = null
  }
  form.value = null
  editing.value = null
  type.value = scene.value?.sceneType ?? ''
  makeDefault.value = false
  name.value = ''
  error.value = ''
}

watch(() => props.location, () => emit('background', ''))
watch(() => [props.revision, props.turnCount, props.location], () => void refresh())
onMounted(async () => {
  await refresh()
  try {
    const id = localStorage.getItem(jobKey)
    if (id && alive) void readJob(id)
  } catch { /* 浏览器限制本地存储时无需恢复。 */ }
})
onBeforeUnmount(() => {
  alive = false
  if (polling !== undefined) window.clearTimeout(polling)
})
</script>

<template>
  <aside class="scene-settings" aria-labelledby="scene-settings-heading">
    <h2 id="scene-settings-heading">场景背景</h2>
    <p v-if="!scene && !error" role="status">正在读取背景…</p>
    <template v-if="scene">
      <form v-if="!form" class="scene-section" @submit.prevent="select({ sceneType: type })">
        <label for="scene-type">当前场景类型</label>
        <SceneTypeSelect id="scene-type" v-model="type" :types="sceneTypes" :labels="scene.typeLabels" :key="scene.sceneContextId" />
        <button type="submit" class="secondary-button scene-type-apply" :disabled="busy || !type || type === scene.sceneType">应用</button>
      </form>

      <div v-if="!form" class="scene-section">
        <h3>当前背景</h3>
        <template v-if="scene.background">
          <img class="scene-preview" :src="sceneAssetUrl(gameId, scene.background.id)" :alt="scene.background.name" />
          <span>{{ scene.background.name }} · {{ sceneTypeLabel(scene.background.sceneType, scene.typeLabels) }}</span>
          <button class="secondary-button" type="button" :disabled="busy" @click="editBinding">编辑绑定</button>
        </template>
        <p v-else>当前场景暂无背景。</p>
        <label v-if="scene.assets.length" for="scene-assets">选择已有素材</label>
        <div v-if="scene.assets.length" class="scene-row">
          <select id="scene-assets" v-model="assetId">
            <option value="">选择背景</option>
            <option v-for="asset in scene.assets" :key="asset.id" :value="asset.id">{{ asset.name }} · {{ sceneTypeLabel(asset.sceneType, scene.typeLabels) }}</option>
          </select>
          <button type="button" class="secondary-button" :disabled="busy || !assetId" @click="select({ assetId })">应用</button>
        </div>
        <button v-if="canGenerate && !job" class="primary-button" type="button" @click="openGeneration">生成当前场景背景</button>
        <RouterLink v-if="!scene.background && !scene.imageModelConfigured" :to="{ name: 'settings', hash: '#image-model' }">配置生图模型</RouterLink>
      </div>

      <form v-if="form === 'generate'" class="scene-section" @submit.prevent="generate">
        <label for="scene-prompt">绘图描述</label>
        <textarea id="scene-prompt" v-model="prompt" rows="5" maxlength="2000" :disabled="busy || pending" required></textarea>
        <div class="scene-row">
          <button class="primary-button" type="submit" :disabled="busy || pending || !canGenerate || !prompt.trim()">{{ pending ? '正在生成…' : '确认生成' }}</button>
          <button class="quiet-button" type="button" :disabled="busy || pending" @click="closeForm">关闭</button>
        </div>
      </form>

      <form v-if="form === 'bind'" class="scene-section" @submit.prevent="bind">
        <h3>{{ editing ? '编辑背景绑定' : '保存生成预览' }}</h3>
        <img v-if="job && ready && !editing" class="scene-preview" :src="scenePreviewUrl(gameId, job.id)" alt="生成的场景背景预览" />
        <p v-if="!editing && !sameScene">场景已切换。这张图会保存到素材库。</p>
        <label for="asset-name">素材名称</label>
        <input id="asset-name" v-model.trim="name" maxlength="100" required />
        <label for="asset-type">绑定类型</label>
        <SceneTypeSelect id="asset-type" v-model="type" :types="sceneTypes" :labels="scene.typeLabels" />
        <p v-if="type">类型 ID：{{ type }}</p>
        <label class="scene-check"><input v-model="makeDefault" type="checkbox" /> 设为该类型的默认背景</label>
        <div class="scene-row">
          <button class="primary-button" type="submit" :disabled="busy || !name || !type">{{ !editing && sameScene ? '保存并应用' : '保存' }}</button>
          <button class="quiet-button" type="button" :disabled="busy" @click="closeForm">关闭</button>
        </div>
      </form>
      <p v-if="pending" role="status">正在生成背景，你可以继续游玩。</p>
      <button v-if="job && pending && error" type="button" class="secondary-button" @click="readJob(job.id)">查询任务</button>
    </template>
    <p v-if="message" class="success-message" role="status">{{ message }}</p>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>
  </aside>
</template>

<style scoped>
.scene-settings { display: grid; align-content: start; gap: 14px; padding: 18px; border: 1px solid #363b4c; border-radius: 13px; background: #171b27; }
.scene-row { display: flex; align-items: center; gap: 8px; }
h2, h3, p { margin: 0; }
h2 { font-size: 18px; }
h3 { font-size: 15px; }
p, label, .scene-section span { font-size: 13px; }
p { color: var(--muted); line-height: 1.55; }
.scene-section { display: grid; gap: 10px; border-top: 1px solid #363b4c; padding-top: 15px; }
.scene-row input, .scene-row select { flex: 1; min-width: 0; }
.scene-row .secondary-button { flex: 0 0 auto; }
.scene-type-apply { justify-self: end; }
.scene-section textarea { resize: vertical; }
.scene-section input:not([type=checkbox]), .scene-section select, .scene-section textarea { width: 100%; }
.scene-check { display: flex; align-items: center; gap: 8px; }
.scene-check input { width: auto; }
.scene-preview { display: block; width: 100%; aspect-ratio: 16 / 9; object-fit: cover; border-radius: 7px; background: #1e2534; }
</style>
