<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  ApiError, getSceneBackground, getSceneImageJob, saveSceneBinding, sceneAssetUrl,
  scenePreviewUrl, selectSceneBackground, startSceneImage, createRequestId,
} from '../api/client'
import type { ImageJob, SceneAsset, SceneBackground, SceneGeneration, ScenePeriod, SceneSelection, SkyMask } from '../api/types'
import SceneArtwork from './SceneArtwork.vue'
import SceneSkyEditor from './SceneSkyEditor.vue'
import SceneTypeSelect from './SceneTypeSelect.vue'
import { periodLabels } from './sceneSky'
import { commonSceneTypes, sceneTypeLabel } from './sceneTypes'

const props = defineProps<{ gameId: string; location: string; revision: number; turnCount: number }>()
const emit = defineEmits<{ background: [asset: SceneAsset | null, period: ScenePeriod] }>()
const styles = [
  { name: '奇幻插画', prompt: '奇幻插画，细腻手绘' },
  { name: '电影写实', prompt: '电影级写实，自然材质' },
  { name: '像素风', prompt: '复古 RPG 像素艺术，清晰的像素网格' },
  { name: '水彩', prompt: '透明水彩，柔和淡彩' },
]
const lights = [
  { name: '随当前场景', prompt: '' },
  { name: '柔和漫射', prompt: '柔和的漫射光影' },
  { name: '高反差', prompt: '轮廓清晰的高反差光影' },
]
const maxPromptLength = 2000
const scene = ref<SceneBackground | null>(null)
const type = ref('')
const generationType = ref('')
const timeChoice = ref<ScenePeriod | 'FOLLOW'>('FOLLOW')
const requestSky = ref(true)
const bindingPeriod = ref<ScenePeriod>('BASE')
const previewPeriod = ref<ScenePeriod>('DAY')
const skyMask = ref<SkyMask | null>(null)
const skyEditor = ref(false)
const name = ref('')
const style = ref(styles[0].prompt)
const light = ref('')
const extra = ref('')
const assetId = ref('')
const job = ref<ImageJob | null>(null)
const form = ref<'generate' | 'bind' | 'assets' | null>(null)
const editing = ref<SceneAsset | null>(null)
const makeDefault = ref(false)
const error = ref('')
const message = ref('')
const busy = ref(false)
const ready = computed(() => job.value?.state === 'READY')
const sameScene = computed(() => Boolean(job.value && job.value.sceneContextId === scene.value?.sceneContextId))
const pending = computed(() => job.value?.state === 'GENERATING')
const generationPeriod = computed(() => timeChoice.value === 'FOLLOW' ? scene.value?.period ?? 'DAY' : timeChoice.value)
const bindingSource = computed(() => {
  if (editing.value) return sceneAssetUrl(props.gameId, editing.value.id)
  return job.value?.state === 'READY' ? scenePreviewUrl(props.gameId, job.value.id) : ''
})
const prompt = computed(() => [
  scene.value?.prompt,
  generationType.value && `场景分类：${sceneTypeLabel(generationType.value, scene.value?.typeLabels)}。`,
  generationPeriod.value === 'BASE' ? '通用底图采用中性光线，减少明显的日影。' : `画面时段以${periodLabels[generationPeriod.value]}为准。`,
  requestSky.value && '输出铺满画幅的场景前景图层。仅将天际线以上及门窗缝隙中可见的天空完全镂空（Alpha=0），不绘制天空、云、纯色底或棋盘格。其余区域保持不透明，完整保留地面、山脊、远处建筑、树枝、屋顶、室内和窗框，不留透明外边距。',
  `绘图风格：${style.value}。`,
  light.value && `画面光照以${light.value}为准。`,
  extra.value.trim() && `补充描述：${extra.value.trim()}`,
].filter(Boolean).join('\n'))
const hasMatchingAsset = computed(() => (scene.value?.assets ?? []).some(asset => asset.sceneType === generationType.value
  && (asset.period ?? 'BASE') === generationPeriod.value))
const selectableAssets = computed(() => (scene.value?.assets ?? []).filter(asset => !asset.period || asset.period === 'BASE'
  || asset.period === scene.value?.period))
const canSubmit = computed(() => Boolean(scene.value && generationType.value
  && (hasMatchingAsset.value || scene.value.imageModelConfigured || generationType.value !== scene.value.sceneType)
  && (!scene.value.imageModelConfigured || hasMatchingAsset.value || prompt.value.length <= maxPromptLength)))
const sceneTypes = computed(() => [...new Set([
  ...commonSceneTypes,
  ...Object.keys(scene.value?.typeLabels ?? {}),
  scene.value?.sceneType,
  job.value?.sceneType,
  generationType.value,
  type.value,
  ...(scene.value?.assets.map(asset => asset.sceneType) ?? []),
].filter((id): id is string => Boolean(id)))])
let polling: number | undefined
let jobLookup = 0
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
  if (changed && !busy.value && (form.value === 'assets' || (form.value === 'generate' && !pending.value))) {
    if (job.value?.state === 'READY') showJob(job.value)
    else closeForm()
  }
  if (!state.assets.some(asset => asset.id === assetId.value)) assetId.value = ''
  emit('background', state.background, state.period)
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
  if (polling !== undefined) window.clearTimeout(polling)
  polling = undefined
  if (result.state === 'SAVED') {
    closeForm()
    void refresh()
    return
  }
  job.value = result
  requestSky.value = result.requestSky
  if (result.state === 'GENERATING') {
    generationType.value = result.sceneType ?? scene.value?.sceneType ?? ''
    timeChoice.value = result.period ?? 'BASE'
    form.value = 'generate'
    polling = window.setTimeout(() => void readJob(result.id), 1500)
  }
  if (result.state === 'READY') {
    editing.value = null
    if (form.value !== 'bind') {
      type.value = result.sceneType ?? ''
      bindingPeriod.value = result.period ?? 'BASE'
      previewPeriod.value = result.period && result.period !== 'BASE' ? result.period : scene.value?.period ?? 'DAY'
      skyMask.value = result.requestSky && result.transparentPixels > 0 ? { mode: 'ALPHA' } : null
    }
    form.value = 'bind'
    if (!name.value) name.value = result.location || '场景背景'
  }
  if (result.state === 'FAILED') {
    if (result.sceneContextId === scene.value?.sceneContextId) {
      generationType.value = result.sceneType ?? scene.value?.sceneType ?? ''
      form.value = 'generate'
    } else closeForm()
    error.value = result.error ?? '生图失败，可以重新生成。'
  }
}

/** 查询任务并按当前状态继续恢复。
 * @param id 待查询任务标识
 */
async function readJob(id: string) {
  const version = ++jobLookup
  try {
    const response = await getSceneImageJob(props.gameId, id)
    if (!alive || version !== jobLookup) return
    error.value = ''
    showJob(response)
  } catch (cause) {
    if (!alive || version !== jobLookup) return
    if (cause instanceof ApiError && cause.status === 404) {
      remember(null)
      if (!submitted) return
    }
    report(cause)
  }
}

/** 新开生图表单时沿用已有类型并默认请求透明天空，恢复旧任务时保留原选择。 */
function openGeneration() {
  if (!scene.value || busy.value) return
  generationType.value = scene.value.sceneType ?? scene.value.background?.sceneType ?? ''
  timeChoice.value = 'FOLLOW'
  requestSky.value = true
  form.value = 'generate'
  error.value = ''
  message.value = ''
}

/** 确认场景类型，先复用已有素材，无匹配时再启动生图。 */
async function generate() {
  const current = scene.value
  if (!current || !canSubmit.value || busy.value || pending.value) return
  const context = current.sceneContextId
  const selectedType = generationType.value
  const period = generationPeriod.value
  const input = prompt.value
  const sky = requestSky.value
  busy.value = true
  error.value = ''
  message.value = ''
  const previousJobFinished = job.value?.id === submitted?.requestId && (ready.value || job.value?.state === 'FAILED')
  const reusingRequest = submitted?.sceneContextId === context && submitted.prompt === input && submitted.period === period
    && submitted.requestSky === sky && !previousJobFinished && selectedType === current.sceneType
  try {
    const updated = selectedType === current.sceneType ? current : await updateSelection(context, { sceneType: selectedType })
    if (!updated) return
    const available = updated.assets.some(asset => asset.sceneType === selectedType && (asset.period ?? 'BASE') === period)
    if (updated.sceneContextId !== context || available || !updated.imageModelConfigured) {
      if (available) message.value = '该类型和时段已有素材，剧情匹配时会复用。'
      closeForm()
      return
    }
    if (!reusingRequest || !submitted) submitted = { requestId: createRequestId(), sceneContextId: context, prompt: input, period, requestSky: sky }
    remember(submitted.requestId)
    showJob(await startSceneImage(props.gameId, submitted))
  } catch (cause) {
    if (alive) report(cause)
  } finally {
    busy.value = false
    if (form.value === 'generate' && !pending.value && !ready.value && scene.value?.sceneContextId !== context) closeForm()
  }
}

/** 保存人工场景类型或应用素材，并采用仍对应当前请求的结果。
 * @param context 用户操作时看到的场景标识
 * @param selection 需要更新的类型或图片标识
 */
async function updateSelection(context: string, selection: Omit<SceneSelection, 'sceneContextId'>) {
  const version = ++lookup
  const result = await selectSceneBackground(props.gameId, { ...selection, sceneContextId: context })
  if (!alive || version !== lookup) return null
  showScene(result)
  return result
}

/** 将玩家明确选择的已有素材应用到当前场景。 */
async function applyAsset() {
  const current = scene.value
  if (!current || !assetId.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (await updateSelection(current.sceneContextId, { assetId: assetId.value })) closeForm()
  } catch (cause) { report(cause) }
  finally { busy.value = false }
}

/** 打开已匹配素材的绑定表单。 */
function editBinding() {
  if (!scene.value?.background) return
  editing.value = scene.value.background
  name.value = editing.value.name
  type.value = editing.value.sceneType
  bindingPeriod.value = editing.value.period ?? 'BASE'
  previewPeriod.value = scene.value.period
  skyMask.value = editing.value.skyMask ?? null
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
  busy.value = true
  error.value = ''
  try {
    const saved = await saveSceneBinding(props.gameId, target, {
      name: name.value, sceneType: type.value, makeDefault: makeDefault.value, period: bindingPeriod.value, skyMask: skyMask.value,
    }, generated)
    if (!alive) return
    closeForm()
    await refresh()
    message.value = scene.value?.background?.id === saved.id ? '背景已保存并应用。' : '素材绑定已保存。'
  } catch (cause) { report(cause) }
  finally { busy.value = false }
}

/** 关闭预览或表单，结束对当前任务的追踪。 */
function closeForm() {
  if (!editing.value) {
    jobLookup++
    if (polling !== undefined) window.clearTimeout(polling)
    polling = undefined
    remember(null)
    submitted = null
    job.value = null
  }
  form.value = null
  editing.value = null
  skyEditor.value = false
  skyMask.value = null
  type.value = ''
  makeDefault.value = false
  name.value = ''
  assetId.value = ''
  error.value = ''
}

/** 返回生成配置，保留当前预览供玩家继续确认。 */
function adjustGeneration() {
  if (!sameScene.value || busy.value) return
  generationType.value = job.value?.sceneType ?? scene.value?.sceneType ?? ''
  timeChoice.value = job.value?.period ?? 'BASE'
  form.value = 'generate'
  error.value = ''
}

/** 从素材库返回上一入口。 */
function cancelAssetSelection() {
  if (scene.value?.background) closeForm()
  else form.value = 'generate'
}

/** 切换待保存的天空模式，手动选区确认后才替换当前设置。
 * @param event 天空模式下拉框的变更事件
 */
function changeSkyMode(event: Event) {
  const select = event.target as HTMLSelectElement
  if (select.value === 'COLOR') {
    skyEditor.value = true
    return
  }
  skyMask.value = select.value === 'ALPHA' ? { mode: 'ALPHA' } : null
}

/** 将编辑器确认的选区应用到待保存的素材草稿。
 * @param next 取色模式和已确认的取色点
 */
function applySkyMask(next: SkyMask) {
  skyMask.value = next
  skyEditor.value = false
}

watch(() => props.location, () => emit('background', null, scene.value?.period ?? 'DAY'))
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
      <details v-if="!form && scene.background" :key="scene.background.id" class="background-thumbnail">
        <summary aria-label="管理当前背景" title="管理当前背景">
          <SceneArtwork class="scene-preview" :src="sceneAssetUrl(gameId, scene.background.id)" :alt="scene.background.name"
            :period="scene.period" :sky-mask="scene.background.skyMask" />
        </summary>
        <div class="scene-actions">
          <button class="quiet-button compact-button" type="button" :disabled="busy" @click="editBinding">编辑绑定</button>
          <button v-if="selectableAssets.length > 1" class="quiet-button compact-button" type="button"
            :disabled="busy" @click="form = 'assets'">更换素材</button>
          <button v-if="scene.imageModelConfigured" class="quiet-button compact-button" type="button"
            :disabled="busy" @click="openGeneration">生成时段差分</button>
        </div>
      </details>
      <div v-else-if="!form" class="background-empty">
        <p>当前场景暂无背景。</p>
        <button class="primary-button compact-button" type="button" :disabled="busy" @click="openGeneration">生成当前场景背景</button>
      </div>

      <form v-if="form === 'generate'" class="scene-section" @submit.prevent="generate">
        <fieldset class="generation-fields" :disabled="busy || pending">
          <label for="scene-type">当前场景类型</label>
          <SceneTypeSelect id="scene-type" v-model="generationType" :types="sceneTypes"
            :labels="scene.typeLabels" :key="scene.sceneContextId" />
          <label for="scene-period">画面时段</label>
          <select id="scene-period" v-model="timeChoice">
            <option value="FOLLOW">跟随剧情 · {{ periodLabels[scene.period] }}</option>
            <option v-for="(label, period) in periodLabels" :key="period" :value="period">{{ label }}</option>
          </select>
          <label class="scene-check"><input v-model="requestSky" type="checkbox" /> 请求透明天空</label>
          <small v-if="requestSky && !hasMatchingAsset">本次使用透明 PNG，不改全局设置。请在预览中检查镂空范围。</small>
          <fieldset class="style-field">
            <legend>绘图风格</legend>
            <div class="style-options">
              <label v-for="preset in styles" :key="preset.name">
                <input v-model="style" type="radio" name="background-style" :value="preset.prompt" />
                <span>{{ preset.name }}</span>
              </label>
            </div>
          </fieldset>
          <label for="image-light">光照与氛围</label>
          <select id="image-light" v-model="light">
            <option v-for="preset in lights" :key="preset.name" :value="preset.prompt">{{ preset.name }}</option>
          </select>
          <details class="prompt-editor">
            <summary>查看提示词</summary>
            <p class="prompt-text">{{ prompt }}</p>
            <label for="extra-prompt">补充描述（可选）</label>
            <textarea id="extra-prompt" v-model="extra" rows="2" :maxlength="maxPromptLength"
              placeholder="例如：门边挂一盏油灯" />
          </details>
          <p v-if="prompt.length > maxPromptLength" class="form-error" role="alert">提示词超过 {{ maxPromptLength }} 字，请缩短补充描述。</p>
        </fieldset>
        <RouterLink v-if="!scene.imageModelConfigured" :to="{ name: 'settings', hash: '#image-model' }">配置生图模型</RouterLink>
        <button v-if="selectableAssets.length && !ready && !pending" class="quiet-button compact-button assets-button" type="button"
          :disabled="busy" @click="form = 'assets'">使用已有素材</button>
        <div class="scene-actions">
          <button v-if="ready && sameScene" class="quiet-button compact-button" type="button"
            :disabled="busy" @click="form = 'bind'">返回预览</button>
          <button v-else class="quiet-button compact-button" type="button"
            :disabled="busy || pending" @click="closeForm">取消</button>
          <button class="primary-button compact-button" type="submit" :disabled="busy || pending || !canSubmit">
            {{ pending ? '正在生成…' : hasMatchingAsset ? '使用匹配背景' : !scene.imageModelConfigured ? '应用类型' : ready ? '重新生成' : '生成预览' }}
          </button>
        </div>
      </form>

      <form v-else-if="form === 'assets'" class="scene-section" @submit.prevent="applyAsset">
        <label for="scene-assets">选择已有素材</label>
        <select id="scene-assets" v-model="assetId" :disabled="busy">
          <option value="">选择背景</option>
          <option v-for="asset in selectableAssets" :key="asset.id" :value="asset.id">
            {{ asset.name }} · {{ sceneTypeLabel(asset.sceneType, scene.typeLabels) }}
          </option>
        </select>
        <div class="scene-actions">
          <button class="quiet-button compact-button" type="button" :disabled="busy" @click="cancelAssetSelection">返回</button>
          <button class="primary-button compact-button" type="submit" :disabled="busy || !assetId">应用</button>
        </div>
      </form>

      <form v-else-if="form === 'bind'" class="scene-section" @submit.prevent="bind">
        <h3>{{ editing ? '编辑背景绑定' : '保存生成预览' }}</h3>
        <SceneArtwork v-if="bindingSource" class="scene-preview" :src="bindingSource" alt="场景背景预览"
          :period="previewPeriod" :sky-mask="skyMask" />
        <template v-if="bindingSource">
          <p v-if="!editing && job?.requestSky" role="status">
            <template v-if="job.transparentPixels">
              透明及半透明像素占 {{ (100 * job.transparentPixels / (job.width * job.height)).toFixed(2) }}%。请切换昼夜检查前景是否完整。
            </template>
            <template v-else>原图没有透明区域，可手动点选天空或保留原图。</template>
          </p>
          <label for="sky-mode">天空模式</label>
          <select id="sky-mode" :value="skyEditor ? 'COLOR' : (skyMask?.mode ?? 'OFF')" :disabled="busy" @change="changeSkyMode">
            <option value="OFF">关闭</option>
            <option value="COLOR">手动点选</option>
            <option value="ALPHA" :disabled="!editing && job?.requestSky && !job.transparentPixels">使用原图透明区域</option>
          </select>
          <button v-if="skyMask?.mode === 'COLOR'" class="quiet-button compact-button sky-edit-button" type="button"
            :disabled="busy" @click="skyEditor = true">编辑选区</button>
        </template>
        <label v-if="skyMask" for="sky-preview-period">天空预览时段</label>
        <select v-if="skyMask" id="sky-preview-period" v-model="previewPeriod">
          <option v-for="(label, period) in periodLabels" v-show="period !== 'BASE'" :key="period" :value="period">{{ label }}</option>
        </select>
        <p v-if="!editing && !sameScene">场景已切换。这张图会保存到素材库。</p>
        <p v-else-if="bindingPeriod !== 'BASE' && bindingPeriod !== scene.period">剧情进入该时段时会自动匹配此素材。</p>
        <label for="asset-name">素材名称</label>
        <input id="asset-name" v-model.trim="name" maxlength="100" required />
        <label for="asset-type">绑定类型</label>
        <SceneTypeSelect id="asset-type" v-model="type" :types="sceneTypes" :labels="scene.typeLabels" />
        <p v-if="type">类型 ID：{{ type }}</p>
        <label for="asset-period">绑定时段</label>
        <select id="asset-period" v-model="bindingPeriod">
          <option v-for="(label, period) in periodLabels" :key="period" :value="period">{{ label }}</option>
        </select>
        <label class="scene-check"><input v-model="makeDefault" type="checkbox" /> 设为该类型的默认背景</label>
        <div class="scene-actions">
          <button v-if="!editing && sameScene" class="quiet-button compact-button" type="button"
            :disabled="busy" @click="adjustGeneration">返回调整</button>
          <button v-else class="quiet-button compact-button" type="button" :disabled="busy" @click="closeForm">关闭</button>
          <button class="primary-button compact-button" type="submit" :disabled="busy || !name || !type">
            {{ !editing && sameScene && (bindingPeriod === 'BASE' || bindingPeriod === scene.period) ? '保存并应用' : '保存' }}
          </button>
        </div>
      </form>
      <SceneSkyEditor v-if="skyEditor && bindingSource" :src="bindingSource" :mask="skyMask"
        @apply="applySkyMask" @cancel="skyEditor = false" />
      <p v-if="pending" role="status">正在生成背景，你可以继续游玩。</p>
      <button v-if="job && pending && error" type="button" class="secondary-button compact-button" @click="readJob(job.id)">查询任务</button>
    </template>
    <p v-if="message" class="success-message" :class="{ 'background-only-feedback': scene?.background && !form }"
      role="status">{{ message }}</p>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>
  </aside>
</template>

<style scoped>
.scene-settings { display: grid; align-content: start; gap: 13px; padding: 14px; border: 1px solid #363b4c; border-radius: 13px; background: #171b27; }
.background-empty, .scene-actions { display: flex; align-items: center; gap: 6px; }
.background-empty { justify-content: space-between; }
.background-empty p { min-width: 0; font-size: 12px; }
.scene-actions { justify-content: flex-end; flex-wrap: wrap; }
.sky-edit-button { justify-self: start; }
.compact-button { flex: 0 0 auto; min-height: 28px; padding: 0 7px; font-size: 11px; white-space: nowrap; }
h2, h3, p { margin: 0; }
h2 { font-size: 15px; }
h3 { font-size: 15px; }
p, label, legend, summary { font-size: 12px; }
p { color: var(--muted); line-height: 1.55; }
.scene-section, .generation-fields { display: grid; gap: 9px; min-width: 0; }
.generation-fields, .style-field { margin: 0; padding: 0; min-width: 0; border: 0; }
.generation-fields:disabled .style-options { opacity: .6; }
.style-field legend { margin: 0 0 6px; padding: 0; }
.style-options { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 5px; }
.style-options label { position: relative; }
.style-options input { position: absolute; opacity: 0; width: 1px; height: 1px; padding: 0; }
.style-options span {
  display: block; padding: 5px; background: var(--surface-soft); border: 1px solid var(--line);
  border-radius: 5px; text-align: center; cursor: pointer;
}
.style-options input:checked + span { border-color: var(--accent); color: var(--accent-strong); }
.style-options input:focus-visible + span { outline: 2px solid var(--accent); outline-offset: 2px; }
.prompt-editor { border-top: 1px solid var(--line); padding-top: 8px; }
.prompt-editor summary, .background-thumbnail summary { cursor: pointer; }
.prompt-editor .prompt-text { margin: 6px 0; white-space: pre-wrap; overflow-wrap: anywhere; }
.prompt-editor textarea { resize: vertical; margin-top: 4px; font-size: 12px; }
.assets-button { justify-self: start; }
.scene-check { display: flex; align-items: center; gap: 8px; }
.scene-check input { width: auto; }
.background-thumbnail summary { display: block; list-style: none; }
.background-thumbnail summary::-webkit-details-marker { display: none; }
.background-thumbnail .scene-actions { margin-top: 6px; }
.background-only-feedback { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
.scene-preview { display: block; width: 100%; aspect-ratio: 16 / 9; object-fit: cover; border-radius: 7px; background: #1e2534; }
</style>
