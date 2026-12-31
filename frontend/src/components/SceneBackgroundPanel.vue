<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  playerKey, ApiError, getSceneBackground, getSceneImageJob, saveSceneBinding, libraryImageUrl,
  scenePreviewUrl, selectSceneBackground, startSceneImage, createRequestId,
} from '../api/client'
import type { AssetRef, ImageJob, SceneAsset, SceneBackground, SceneGeneration, ScenePeriod, SceneSelection, SkyMask } from '../api/types'
import ImageLibraryView from '../views/ImageLibraryView.vue'
import SceneArtwork from './SceneArtwork.vue'
import SceneSkyEditor from './SceneSkyEditor.vue'
import SceneTypeSelect from './SceneTypeSelect.vue'
import { periodLabels } from './sceneSky'
import { sceneTypeLabel } from './sceneTypes'

const props = defineProps<{ gameId: string; location: string; revision: number; turnCount: number }>()
const emit = defineEmits<{ background: [asset: SceneAsset | null, period: ScenePeriod, libraryId: string] }>()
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
const requestSky = ref(false)
const bindingPeriod = ref<ScenePeriod>('BASE')
const previewPeriod = ref<ScenePeriod>('DAY')
const skyMask = ref<SkyMask | null>(null)
const skyEditor = ref(false)
const name = ref('')
const style = ref(styles[0].prompt)
const light = ref('')
const promptDraft = ref<string | null>(null)
const useDraft = ref(false)
const promptDialog = ref<HTMLDialogElement>()
const picker = ref<HTMLDialogElement>()
const pickerContext = ref('')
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
const enclosed = computed(() => scene.value?.period === 'BASE')
const generationPeriod = computed(() => enclosed.value ? 'BASE'
  : timeChoice.value === 'FOLLOW' ? scene.value?.period ?? 'DAY' : timeChoice.value)
const bindingSource = computed(() => {
  if (editing.value && scene.value) return libraryImageUrl(scene.value.libraryId, editing.value.id)
  return job.value?.state === 'READY' ? scenePreviewUrl(props.gameId, job.value.id) : ''
})
const automaticPrompt = computed(() => [
  scene.value?.prompt,
  generationType.value && generationType.value !== 'unknown' && `场景分类：${sceneTypeLabel(generationType.value, scene.value?.typeLabels)}。`,
  ['room', 'cellar', 'bedroom', 'study', 'storeroom'].includes(generationType.value)
    && '画面主体是单个房间，须看清尽头墙和侧墙，不延伸成连续通道。',
  enclosed.value && '封闭空间不受外界照明，顶面与墙面均无天光、日光束或外部补光，光源照不到的区域保持暗部。',
  generationPeriod.value === 'BASE' ? '按现场已有光源表现明暗、光照范围和阴影，不额外添加光源。' : `画面时段以${periodLabels[generationPeriod.value]}为准。`,
  requestSky.value && '输出铺满画幅的场景前景图层。仅将天际线以上及门窗缝隙中可见的天空完全镂空（Alpha=0），不绘制天空、云、纯色底或棋盘格。其余区域保持不透明，完整保留地面、山脊、远处建筑、树枝、屋顶、室内和窗框，不留透明外边距。',
  `绘图风格：${style.value}。`,
  light.value && `画面光照以${light.value}为准。`,
].filter(Boolean).join('\n'))
/** 手动改写后保留全文，切回自动组合时仍可找回本次手稿。 */
const prompt = computed({
  get: () => useDraft.value ? promptDraft.value ?? '' : automaticPrompt.value,
  set: (text: string) => {
    promptDraft.value = text
    useDraft.value = true
  },
})
const promptLength = computed(() => prompt.value.trim().length)
const promptError = computed(() => !promptLength.value ? '请填写生图提示词。'
  : promptLength.value > maxPromptLength ? `提示词超出 ${promptLength.value - maxPromptLength} 字，请精简后再生成。` : '')
const promptHint = computed(() => useDraft.value
  ? '手动稿不会随选项改写。类型、时段和透明天空设置仍会生效。'
  : '自动跟随上方选项，可直接修改全文。')
const hasMatchingAsset = computed(() => Boolean(scene.value && matchesAsset(scene.value.assets,
  generationType.value, generationPeriod.value, timeChoice.value === 'FOLLOW')))
const canSubmit = computed(() => Boolean(scene.value && generationType.value
  && (hasMatchingAsset.value || scene.value.imageModelConfigured || generationType.value !== scene.value.sceneType)
  && (!scene.value.imageModelConfigured || hasMatchingAsset.value || !promptError.value)))
let polling: number | undefined
let jobLookup = 0
let lookup = 0
let alive = true
let submitted: SceneGeneration | null = null
const jobKey = playerKey(`aigame.imageJob.${props.gameId}`)

/** 将服务端场景投影为当前背景和右栏初始字段。
 * @param state 本次读取的场景与素材数据
 */
function showScene(state: SceneBackground) {
  const changed = scene.value?.sceneContextId !== state.sceneContextId
  scene.value = state
  if (changed) pickerContext.value = ''
  if (changed && !busy.value && form.value === 'generate' && !pending.value) {
    if (job.value?.state === 'READY') showJob(job.value)
    else closeForm()
  }
  emit('background', state.background, state.period, state.backgroundLibraryId)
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
  const restoring = job.value?.id !== result.id && submitted?.requestId !== result.id
  job.value = result
  requestSky.value = result.requestSky
  if (restoring || result.state === 'GENERATING' || result.state === 'FAILED') {
    generationType.value = result.sceneType ?? scene.value?.sceneType ?? ''
    timeChoice.value = result.period ?? 'BASE'
  }
  if (restoring || result.prompt !== prompt.value.trim()) prompt.value = result.prompt
  if (result.state === 'GENERATING') {
    form.value = 'generate'
    polling = window.setTimeout(() => void readJob(result.id), 1500)
  }
  if (result.state === 'READY') {
    editing.value = null
    if (form.value !== 'bind') {
      type.value = result.sceneType ?? ''
      bindingPeriod.value = result.period ?? 'BASE'
      previewPeriod.value = result.period && result.period !== 'BASE' ? result.period : enclosed.value ? 'DAY' : scene.value?.period ?? 'DAY'
      skyMask.value = result.requestSky && result.transparentPixels > 0 ? { mode: 'ALPHA' } : null
    }
    form.value = 'bind'
    if (!name.value) name.value = result.location || '场景背景'
  }
  if (result.state === 'FAILED') {
    if (result.sceneContextId === scene.value?.sceneContextId) {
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

/** 新开表单仅在画面明确可见天空时预选透明天空，恢复任务时沿用原选择。 */
function openGeneration() {
  if (!scene.value || busy.value) return
  promptDraft.value = null
  useDraft.value = false
  generationType.value = scene.value.sceneType ?? scene.value.background?.sceneType ?? ''
  timeChoice.value = enclosed.value || scene.value.background ? scene.value.period : 'FOLLOW'
  requestSky.value = scene.value.skyVisible === true
  form.value = 'generate'
  error.value = ''
  message.value = ''
}

/** 判断指定类型是否有可复用的图片。
 * @param assets 当前世界可用的素材
 * @param id 玩家选择的场景类型 ID
 * @param period 目标画面时段
 * @param follow 跟随剧情时允许复用通用底图，手选时段时仅查找该时段
 */
function matchesAsset(assets: SceneAsset[], id: string, period: ScenePeriod, follow: boolean): boolean {
  return assets.some(asset => asset.sceneType === id
    && (id !== 'unknown' || asset.placeId === scene.value?.placeId) && ((asset.period ?? 'BASE') === period
    || (follow && (asset.period ?? 'BASE') === 'BASE')))
}

/** 确认场景类型，先复用已有素材，无匹配时再启动生图。 */
async function generate() {
  const current = scene.value
  if (!current || !canSubmit.value || busy.value || pending.value) return
  const context = current.sceneContextId
  const selectedType = generationType.value
  const period = generationPeriod.value
  const follow = timeChoice.value === 'FOLLOW'
  const reuseOnly = hasMatchingAsset.value
  const input = prompt.value.trim()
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
    const available = matchesAsset(updated.assets, selectedType, period, follow)
      || (updated.background?.sceneType === selectedType && (follow || (updated.background.period ?? 'BASE') === period)
        && selectedType !== current.sceneType)
    if (updated.sceneContextId !== context || available || reuseOnly || !updated.imageModelConfigured) {
      if (available) message.value = '该类型已有可用素材，剧情匹配时会复用。'
      else if (reuseOnly) message.value = '匹配素材已不可用，未启动生图。'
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

/** 按打开素材库时的场景提交选择，避免将旧选择应用到新场景。
 * @param manual 玩家确认的来源库和图片标识，省略时恢复自动匹配
 */
async function applyAsset(manual?: AssetRef) {
  const context = manual ? pickerContext.value : scene.value?.sceneContextId
  if (!context || busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (await updateSelection(context, { manual })) {
      pickerContext.value = ''
      closeForm()
      message.value = manual ? '已应用到当前场景。' : '已恢复自动匹配。'
    }
  } catch (cause) { report(cause) }
  finally { busy.value = false }
}

/** 打开已匹配素材的绑定表单。 */
function editBinding() {
  if (!scene.value?.background || scene.value.backgroundLibraryId !== scene.value.libraryId) return
  editing.value = scene.value.background
  name.value = editing.value.name
  type.value = editing.value.sceneType
  bindingPeriod.value = editing.value.period ?? 'BASE'
  previewPeriod.value = enclosed.value ? 'DAY' : scene.value.period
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
      name: name.value, sceneType: type.value, makeDefault: type.value !== 'unknown' && makeDefault.value, period: bindingPeriod.value, skyMask: skyMask.value,
    }, generated)
    if (!alive) return
    closeForm()
    await refresh()
    message.value = scene.value?.background?.id === saved.id && scene.value.libraryId === scene.value.backgroundLibraryId
      ? '背景已保存并应用。' : '素材绑定已保存。'
  } catch (cause) { report(cause) }
  finally { busy.value = false }
}

/** 关闭预览或表单，结束对当前任务的追踪。 */
function closeForm() {
  promptDialog.value?.close()
  promptDraft.value = null
  useDraft.value = false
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

/** 在原表单上方打开完整素材库，取消时保留生图草稿。 */
async function openAssets() {
  if (!scene.value || busy.value) return
  error.value = ''
  pickerContext.value = scene.value.sceneContextId
  await nextTick()
  picker.value?.showModal()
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

watch(() => props.location, () => {
  pickerContext.value = ''
  emit('background', null, scene.value?.period ?? 'DAY', '')
})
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
          <SceneArtwork class="scene-preview" :src="libraryImageUrl(scene.backgroundLibraryId, scene.background.id)" :alt="scene.background.name"
            :period="scene.period" :sky-mask="scene.background.skyMask" />
        </summary>
        <div class="scene-actions">
          <button v-if="scene.libraryId === scene.backgroundLibraryId" class="quiet-button compact-button" type="button" :disabled="busy" @click="editBinding">编辑绑定</button>
          <small v-else>引用其他世界书的素材</small>
          <button v-if="scene.manualSelection" class="quiet-button compact-button" type="button" :disabled="busy" @click="applyAsset()">恢复自动匹配</button>
          <button class="quiet-button compact-button" type="button"
            :disabled="busy" @click="openAssets">更换素材</button>
          <button v-if="scene.imageModelConfigured && !enclosed" class="quiet-button compact-button" type="button"
            :disabled="busy" @click="openGeneration">生成时段差分</button>
        </div>
      </details>
      <div v-else-if="!form" class="background-empty">
        <p>当前场景暂无背景。</p>
        <button v-if="scene.manualSelection" class="quiet-button compact-button" type="button"
          :disabled="busy" @click="applyAsset()">恢复自动匹配</button>
        <button class="quiet-button compact-button" type="button"
          :disabled="busy" @click="openAssets">使用已有素材</button>
        <button class="primary-button compact-button" type="button" :disabled="busy" @click="openGeneration">生成当前场景背景</button>
      </div>

      <form v-if="form === 'generate'" class="scene-section" @submit.prevent="generate">
        <fieldset class="generation-fields" :disabled="busy || pending">
          <label for="scene-type">当前场景类型</label>
          <SceneTypeSelect id="scene-type" v-model="generationType"
            :labels="scene.typeLabels" :key="scene.sceneContextId" />
          <small v-if="enclosed">封闭场景使用通用底图，按现场光源绘制。</small>
          <template v-else>
            <label for="scene-period">画面时段</label>
            <select id="scene-period" v-model="timeChoice">
              <option value="FOLLOW">跟随剧情 · {{ periodLabels[scene.period] }}</option>
              <option v-for="(label, period) in periodLabels" :key="period" :value="period">{{ label }}</option>
            </select>
          </template>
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
          <div class="prompt-editor">
            <div class="prompt-bar">
              <label for="scene-prompt">生图提示词</label>
              <button class="quiet-button compact-button" type="button" aria-haspopup="dialog"
                @click="promptDialog?.showModal()">放大编辑</button>
            </div>
            <textarea id="scene-prompt" v-model="prompt" rows="6" aria-describedby="prompt-note"
              :aria-invalid="Boolean(promptError)" placeholder="描述画面、构图、光源和绘图风格" />
            <div class="prompt-bar">
              <button v-if="promptDraft !== null" class="quiet-button compact-button" type="button"
                @click="useDraft = !useDraft">{{ useDraft ? '恢复自动' : '找回手稿' }}</button>
              <small v-else>自动组合</small>
              <small :class="{ 'form-error': promptError }">{{ promptLength }} / {{ maxPromptLength }}</small>
            </div>
            <p id="prompt-note">{{ hasMatchingAsset ? '已有匹配背景，复用时不发送提示词。' : promptHint }}</p>
            <p v-if="promptError && !hasMatchingAsset" class="form-error" role="alert">{{ promptError }}</p>
            <dialog ref="promptDialog" class="prompt-dialog" aria-labelledby="prompt-title" @click.self="promptDialog?.close()">
              <div class="prompt-bar">
                <h3 id="prompt-title">编辑生图提示词</h3>
                <small>{{ promptLength }} / {{ maxPromptLength }}</small>
              </div>
              <textarea v-model="prompt" rows="14" autofocus aria-label="完整生图提示词" :aria-invalid="Boolean(promptError)" />
              <p :class="{ 'form-error': promptError }">{{ promptError || promptHint }}</p>
              <div class="scene-actions">
                <button v-if="promptDraft !== null" type="button" class="quiet-button"
                  @click="useDraft = !useDraft">{{ useDraft ? '恢复自动' : '找回手稿' }}</button>
                <button type="button" class="primary-button" @click="promptDialog?.close()">完成编辑</button>
              </div>
            </dialog>
          </div>
        </fieldset>
        <RouterLink v-if="!scene.imageModelConfigured" :to="{ name: 'settings', hash: '#image-model' }">配置生图模型</RouterLink>
        <button v-if="!ready && !pending" class="quiet-button compact-button assets-button" type="button"
          :disabled="busy" @click="openAssets">使用已有素材</button>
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
        <p v-else-if="enclosed && bindingPeriod !== 'BASE'">封闭场景只匹配通用底图，此时段素材仅保存到素材库。</p>
        <p v-else-if="bindingPeriod !== 'BASE' && bindingPeriod !== scene.period">剧情进入该时段时会自动匹配此素材。</p>
        <label for="asset-name">素材名称</label>
        <input id="asset-name" v-model.trim="name" maxlength="100" required />
        <label for="asset-type">绑定类型</label>
        <SceneTypeSelect id="asset-type" v-model="type" :labels="scene.typeLabels" />
        <p v-if="type">类型 ID：{{ type }}</p>
        <label for="asset-period">绑定时段</label>
        <select id="asset-period" v-model="bindingPeriod">
          <option v-for="(label, period) in periodLabels" :key="period" :value="period">{{ label }}</option>
        </select>
        <label v-if="type !== 'unknown'" class="scene-check"><input v-model="makeDefault" type="checkbox" /> 设为该类型的默认背景</label>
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
    <Teleport to="body">
      <dialog v-if="pickerContext" ref="picker" class="library-picker" aria-labelledby="gallery-title"
        @close="pickerContext = ''" @click.self="picker?.close()">
        <button class="quiet-button exit-picker" type="button" @click="picker?.close()">返回游戏</button>
        <ImageLibraryView picker :busy="busy" :selection-error="error" @select="applyAsset" @preview="error = ''" />
      </dialog>
    </Teleport>
    <p v-if="message" class="success-message" :class="{ 'background-only-feedback': scene?.background && !form }"
      role="status">{{ message }}</p>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>
  </aside>
</template>

<style scoped>
.library-picker { width: min(1200px, 96vw); max-height: 92dvh; padding: clamp(12px, 2vw, 24px); background: var(--surface); color: var(--text); border: 1px solid var(--line); border-radius: var(--radius); }
.library-picker::backdrop { background: #080e12ca; }
.exit-picker { display: block; margin: 0 0 8px auto; }
.scene-settings { display: grid; align-content: start; gap: 13px; padding: 14px; border: 1px solid #363b4c; border-radius: 13px; background: #171b27; }
.background-empty, .scene-actions { display: flex; align-items: center; gap: 6px; }
.background-empty { justify-content: space-between; flex-wrap: wrap; }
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
.prompt-editor { display: grid; min-width: 0; gap: 6px; border-top: 1px solid var(--line); padding-top: 8px; }
.background-thumbnail summary { cursor: pointer; }
.prompt-bar { display: flex; align-items: center; justify-content: space-between; gap: 6px; }
.prompt-bar small { color: var(--muted); font-size: 12px; font-variant-numeric: tabular-nums; }
.prompt-editor textarea { min-width: 0; resize: vertical; font-size: 13px; line-height: 1.65; }
.prompt-editor .form-error { color: var(--danger); }
.prompt-dialog { width: min(760px, 94vw); max-height: 92dvh; padding: 20px; border: 1px solid var(--line); border-radius: 12px; background: var(--surface); color: var(--text); }
.prompt-dialog::backdrop { background: #080e12ca; }
.prompt-dialog textarea { margin: 14px 0 8px; max-height: 55dvh; font-size: 16px; }
.prompt-dialog .scene-actions { margin-top: 16px; }
.assets-button { justify-self: start; }
.scene-check { display: flex; align-items: center; gap: 8px; }
.scene-check input { width: auto; }
.background-thumbnail summary { display: block; list-style: none; }
.background-thumbnail summary::-webkit-details-marker { display: none; }
.background-thumbnail .scene-actions { margin-top: 6px; }
.background-only-feedback { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
.scene-preview { display: block; width: 100%; aspect-ratio: 16 / 9; object-fit: cover; border-radius: 7px; background: #1e2534; }
</style>
