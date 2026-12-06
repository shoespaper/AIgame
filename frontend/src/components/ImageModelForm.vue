<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { getImageParameterProfile, getImageSettings, saveImageSettings } from '../api/client'
import type { ImageAdvancedSettings, ImageParameterProfile, ImageProtocol, ImageSettings, ImageSettingsChange } from '../api/types'

const defaults: Record<ImageProtocol, Pick<ImageSettings, 'baseUrl' | 'model'>> = {
  OPENAI: { baseUrl: 'https://api.openai.com/v1', model: 'gpt-image-1.5' },
  VOLCENGINE_ARK: { baseUrl: 'https://ark.cn-beijing.volces.com/api/v3', model: 'doubao-seedream-5-5-261028' },
}
const emptyAdvanced: ImageAdvancedSettings = {
  outputFormat: null, background: null, responseFormat: null, watermark: null, promptOptimization: null,
  aspectRatio: null, referenceImages: [], quality: null, outputCompression: null,
}
const form = reactive<ImageSettingsChange>({
  protocol: 'OPENAI', ...defaults.OPENAI, size: '', apiKey: '', clearKey: false, advanced: { ...emptyAdvanced },
})
const optionNames: Record<string, string> = {
  png: 'PNG', jpeg: 'JPEG', opaque: '不透明', transparent: '透明', auto: '自动',
  url: '图片 URL', b64_json: 'Base64',
  standard: '标准', fast: '快速', low: '低', medium: '中', high: '高',
}
const saved = ref<ImageSettings | null>(null)
const profile = ref<ImageParameterProfile | null>(null)
const referenceText = ref('')
const compression = ref('')
const profileLoading = ref(false)
const loading = ref(true)
const saving = ref(false)
const message = ref('')
const error = ref('')
const sizeChoice = computed(() => profile.value?.sizes.includes(form.size) ? form.size : 'custom')
const hasCompression = computed(() => form.protocol === 'OPENAI' && form.advanced.outputFormat === 'jpeg')
const advancedSummary = computed(() => [
  form.size,
  form.advanced.watermark === false ? '无水印' : form.advanced.watermark ? '有水印' : '',
  form.advanced.quality ? `质量${optionNames[form.advanced.quality]}` : '',
].filter(Boolean).join(' · '))
let profileRequest = 0

/** 应用后端公开设置，并清空表单内的临时密钥。
 * @param settings 后端返回的配置
 */
function applySettings(settings: ImageSettings) {
  saved.value = settings
  Object.assign(form, {
    protocol: settings.protocol, baseUrl: settings.baseUrl, model: settings.model,
    size: settings.size, apiKey: '', clearKey: false, advanced: { ...settings.advanced },
  })
  referenceText.value = settings.advanced.referenceImages.join('\n')
  compression.value = settings.advanced.outputCompression?.toString() ?? ''
}

/** 切换协议时恢复对应默认字段。 */
function changeProtocol() {
  Object.assign(form, defaults[form.protocol], { apiKey: '', clearKey: false })
  void loadProfile(true)
}

/** 对齐当前模型的选项，需要时恢复整组推荐值。
 * @param options 服务端返回的选项和推荐值
 * @param reset 是否覆盖玩家已填写的高级参数
 */
function applyProfile(options: ImageParameterProfile, reset: boolean) {
  if (reset || (!options.sizes.includes(form.size) && !/^\d+x\d+$/.test(form.size))) form.size = options.defaultSize
  const current = reset ? options.defaults : form.advanced
  const select = (value: string | null, choices: string[], fallback: string | null) =>
    value !== null && choices.includes(value) ? value : fallback
  const format = select(current.outputFormat, options.outputFormats, options.defaults.outputFormat)
  const background = select(current.background, options.backgrounds, options.defaults.background)
  form.advanced = {
    ...current,
    outputFormat: format,
    background: format === 'jpeg' && background === 'transparent' ? options.defaults.background : background,
    responseFormat: select(current.responseFormat, options.responseFormats, options.defaults.responseFormat),
    watermark: options.defaults.watermark === null ? null : current.watermark ?? options.defaults.watermark,
    promptOptimization: select(current.promptOptimization, options.promptOptimizations, options.defaults.promptOptimization),
    aspectRatio: select(current.aspectRatio, options.aspectRatios, options.defaults.aspectRatio),
    quality: select(current.quality, options.qualities, options.defaults.quality),
  }
  if (reset || !options.maxReferenceImages) referenceText.value = ''
  if (reset || !hasCompression.value) compression.value = ''
}

/** 读取当前模型的选项，忽略已切换模型的旧响应。
 * @param reset 是否主动恢复推荐值
 */
async function loadProfile(reset = false) {
  const requestId = ++profileRequest
  profileLoading.value = true
  error.value = ''
  try {
    const options = await getImageParameterProfile(form.protocol, form.model || defaults[form.protocol].model)
    if (requestId !== profileRequest) return
    profile.value = options
    applyProfile(options, reset)
  } catch (cause) {
    if (requestId !== profileRequest) return
    profile.value = null
    error.value = cause instanceof Error ? cause.message : '无法读取模型的高级选项。'
  } finally {
    if (requestId === profileRequest) profileLoading.value = false
  }
}

/** 从推荐尺寸切换到指定档位或像素宽高。
 * @param event 尺寸下拉框的改动
 */
function changeSize(event: Event) {
  const value = (event.target as HTMLSelectElement).value
  form.size = value === 'custom' ? '' : value
}

/** 同步透明度和格式，避免发送不支持的组合。 */
function changeOutput() {
  if (form.advanced.background === 'transparent' && form.advanced.outputFormat === 'jpeg') form.advanced.background = 'opaque'
}

/** 恢复当前协议下的推荐出图参数。 */
function restoreDefaults() {
  if (profile.value) applyProfile(profile.value, true)
}

/** 提交独立生图设置。 */
async function save() {
  if (loading.value || saving.value || profileLoading.value || !profile.value || !form.size) return
  saving.value = true
  message.value = ''
  error.value = ''
  try {
    const advanced = {
      ...form.advanced,
      referenceImages: profile.value.maxReferenceImages ? referenceText.value.split('\n').map(line => line.trim()).filter(Boolean) : [],
      outputCompression: hasCompression.value && compression.value !== '' ? Number(compression.value) : null,
    }
    applySettings(await saveImageSettings({ ...form, advanced }))
    message.value = '生图配置已保存。'
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '生图配置保存失败。'
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  try {
    applySettings(await getImageSettings())
    await loadProfile()
  }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '无法读取生图配置。' }
  finally { loading.value = false }
})
</script>

<template>
  <form id="image-model" class="form-panel settings-panel image-settings" @submit.prevent="save">
    <h2>生图模型</h2>
    <div class="form-grid">
      <label class="field"><span>接口协议</span>
        <select v-model="form.protocol" @change="changeProtocol">
          <option value="OPENAI">OpenAI Images</option>
          <option value="VOLCENGINE_ARK">火山方舟 Seedream</option>
        </select>
      </label>
      <label class="field"><span>模型 ID</span><input v-model.trim="form.model" maxlength="200" :placeholder="defaults[form.protocol].model" @change="loadProfile()" /></label>
      <label class="field"><span>Base URL</span><input v-model.trim="form.baseUrl" type="url" :placeholder="defaults[form.protocol].baseUrl" /></label>
      <label class="field"><span>API Key</span>
        <input v-model="form.apiKey" :disabled="form.clearKey" type="password" autocomplete="new-password"
          :placeholder="saved?.keyConfigured && saved.protocol === form.protocol && saved.baseUrl === form.baseUrl ? '已配置，留空沿用' : '输入生图服务 API Key'" />
      </label>
    </div>
    <details class="advanced-panel">
      <summary><strong>高级配置</strong><span v-if="advancedSummary">{{ advancedSummary }}</span></summary>
      <p v-if="profileLoading" class="advanced-status" role="status">正在读取模型选项…</p>
      <fieldset v-else-if="profile" class="advanced-fields" :disabled="saving || loading">
        <div class="form-grid">
          <label class="field"><span>出图尺寸</span>
            <select :value="sizeChoice" @change="changeSize">
              <option v-for="size in profile.sizes" :key="size" :value="size">{{ optionNames[size] || size }}</option>
              <option value="custom">自定义像素尺寸</option>
            </select>
          </label>
          <label v-if="sizeChoice === 'custom'" class="field"><span>宽 × 高</span>
            <input v-model.trim="form.size" required placeholder="例如 2048x1152" />
          </label>
          <label v-if="profile.aspectRatios.length && sizeChoice !== 'custom'" class="field"><span>构图比例</span>
            <select v-model="form.advanced.aspectRatio">
              <option v-for="ratio in profile.aspectRatios" :key="ratio">{{ ratio }}</option>
            </select>
            <small>方舟会根据比例提示选择最终像素尺寸。</small>
          </label>
          <label v-if="profile.qualities.length" class="field"><span>出图质量</span>
            <select v-model="form.advanced.quality">
              <option v-for="option in profile.qualities" :key="option" :value="option">{{ optionNames[option] }}</option>
            </select>
          </label>
          <label v-if="profile.outputFormats.length" class="field"><span>接口图片格式</span>
            <select v-model="form.advanced.outputFormat" @change="changeOutput">
              <option v-for="option in profile.outputFormats" :key="option" :value="option">{{ optionNames[option] }}</option>
            </select>
            <small>预览和素材统一保存为 PNG。</small>
          </label>
          <label v-if="profile.backgrounds.length" class="field"><span>背景模式</span>
            <select v-model="form.advanced.background">
              <option v-for="option in profile.backgrounds" :key="option" :value="option"
                :disabled="option === 'transparent' && form.advanced.outputFormat === 'jpeg'">{{ optionNames[option] }}</option>
            </select>
          </label>
          <label v-if="hasCompression" class="field"><span>JPEG 质量</span>
            <input v-model="compression" type="number" min="0" max="100" step="1" placeholder="留空使用模型默认值" />
          </label>
          <label v-if="profile.responseFormats.length" class="field"><span>返回方式</span>
            <select v-model="form.advanced.responseFormat">
              <option v-for="option in profile.responseFormats" :key="option" :value="option">{{ optionNames[option] }}</option>
            </select>
          </label>
          <label v-if="profile.promptOptimizations.length > 1" class="field"><span>提示词优化</span>
            <select v-model="form.advanced.promptOptimization">
              <option v-for="option in profile.promptOptimizations" :key="option" :value="option">{{ optionNames[option] }}</option>
            </select>
          </label>
          <label v-else-if="profile.promptOptimizations.length" class="field"><span>提示词优化</span>
            <span class="read-only-option">{{ optionNames[profile.promptOptimizations[0]] }}</span>
          </label>
          <label v-if="profile.maxReferenceImages" class="field wide"><span>参考图片地址 <small>可选</small></span>
            <textarea v-model="referenceText" rows="3" :placeholder="`每行一个地址，最多 ${profile.maxReferenceImages} 张`"></textarea>
            <small>地址需能被方舟访问。</small>
          </label>
        </div>
        <div class="advanced-actions">
          <label v-if="profile.defaults.watermark !== null" class="watermark">
            <input v-model="form.advanced.watermark" type="checkbox" /> 添加方舟水印
          </label>
          <button class="quiet-button" type="button" @click="restoreDefaults">恢复推荐值</button>
        </div>
      </fieldset>
      <button v-else class="quiet-button" type="button" @click="loadProfile()">重新读取模型选项</button>
    </details>
    <p v-if="message" class="success-message" role="status">{{ message }}</p>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>
    <div class="form-actions">
      <button v-if="saved?.keyConfigured && saved.protocol === form.protocol" class="quiet-button" type="button"
        :disabled="loading || saving" @click="form.clearKey = !form.clearKey">
        {{ form.clearKey ? '撤销清除密钥' : '清除已保存的密钥' }}
      </button>
      <button class="primary-button" type="submit" :disabled="loading || saving || profileLoading || !profile || !form.size">{{ saving ? '保存中…' : '保存生图配置' }}</button>
    </div>
  </form>
</template>

<style scoped>
.image-settings { margin-top: 20px; scroll-margin-top: 80px; }
h2 { margin: 0 0 15px; }
.advanced-panel { margin-top: 18px; border: 1px solid var(--line); border-radius: 8px; background: var(--surface-soft); }
.advanced-panel summary { padding: 12px 15px; cursor: pointer; }
.advanced-panel summary span { margin-left: 9px; color: var(--muted); font-size: 12px; }
.advanced-fields { min-width: 0; margin: 0; padding: 14px 15px; border: 0; border-top: 1px solid var(--line); }
.advanced-fields textarea { resize: vertical; }
.advanced-status { padding: 0 15px; color: var(--muted); }
.read-only-option { display: block; padding: 10px 0; color: var(--muted); }
.advanced-actions { display: flex; align-items: center; gap: 12px; justify-content: space-between; margin-top: 12px; }
.watermark { display: inline-flex; align-items: center; gap: 8px; }
.watermark input { width: auto; accent-color: var(--accent); }
</style>
