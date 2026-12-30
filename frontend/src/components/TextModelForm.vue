<script setup lang="ts">
import { computed, onMounted, ref, toRaw, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { checkModel, discoverModels, getNarrativeSettings, newProviderId, saveNarrativeSettings } from '../api/client'
import type { ModelBinding, NarrativeSettings, TextProvider } from '../api/types'

const presets = new Map<string, string>([
  ['DeepSeek', 'https://api.deepseek.com'], ['OpenAI', 'https://api.openai.com/v1'],
  ['硅基流动', 'https://api.siliconflow.cn/v1'], ['OpenRouter', 'https://openrouter.ai/api/v1'],
  ['Anthropic', 'https://api.anthropic.com/v1'], ['Ollama', 'http://127.0.0.1:11434/v1'],
  ['LM Studio', 'http://127.0.0.1:1234/v1'], ['自定义', ''],
])
const form = ref<NarrativeSettings>()
const saved = ref<NarrativeSettings>()
const selected = ref('')
const presetNames = Array.from(presets.keys())
const preset = ref('DeepSeek')
const candidate = ref('')
const catalog = ref<string[]>([])
const busy = ref('')
const notice = ref('')
const error = ref('')
const current = computed(() => form.value?.providers.find(p => p.id === selected.value))
const dirty = computed(() => JSON.stringify(form.value) !== JSON.stringify(saved.value))
const retainKey = computed(() => {
  const active = current.value
  return active && saved.value?.providers.some(p => p.keyConfigured && p.id === active.id
    && p.protocol === active.protocol && p.baseUrl === active.baseUrl.replace(/\/+$/, ''))
})
const localService = computed(() => {
  try { return ['localhost', '127.0.0.1', '[::1]'].includes(new URL(current.value?.baseUrl ?? '').hostname) }
  catch { return false }
})
const options = computed(() => form.value?.providers.flatMap(p => p.models.map(m => ({
  label: p.name + ' / ' + m.id + ' · ' + p.id.slice(0, 8),
  value: { providerId: p.id, modelId: m.id },
}))) ?? [])

/** 比较未保存改动，避免离开页面时丢失。 */
onBeforeRouteLeave(() => !dirty.value || window.confirm('放弃尚未保存的文字模型更改？'))
watch(form, () => { notice.value = ''; error.value = '' }, { deep: true, flush: 'sync' })
watch(() => [selected.value, current.value?.baseUrl, current.value?.protocol], () => {
  candidate.value = ''
  catalog.value = []
  notice.value = ''
  error.value = ''
}, { flush: 'sync' })

/** 包装异步操作，防止检测过程中修改目标。
 * @param label 操作提示
 * @param action 实际请求
 */
async function run(label: string, action: () => Promise<void>) {
  if (busy.value) return
  busy.value = label
  notice.value = error.value = ''
  try { await action() }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '操作失败，请重试。' }
  finally { busy.value = '' }
}

/** 重置凭据输入框和编辑基线。
 * @param data 后端脱敏后的完整配置
 */
function reset(data: NarrativeSettings) {
  catalog.value = []
  candidate.value = ''
  saved.value = data
  form.value = structuredClone(toRaw(data))
  if (!current.value) selected.value = data.providers.find(p => p.id === data.defaultBinding?.providerId)?.id ?? ''
}
onMounted(() => run('读取配置中…', async () => reset(await getNarrativeSettings())))

/** 将预设作为独立的新服务加入草稿。 */
function addProvider() {
  void run('创建服务中…', async () => {
    const id = await newProviderId()
    const name = preset.value
    form.value!.providers.push({ id, name, baseUrl: presets.get(name) ?? '',
      protocol: name === 'Anthropic' ? 'ANTHROPIC' : 'OPENAI_CHAT', models: [], clearKey: false, keyConfigured: false })
    selected.value = id
  })
}

/** 变更目标后清空输入的密钥，禁止凭据跟随地址。
 * @param p 正在编辑的服务
 */
function changedEndpoint(p: TextProvider) {
  p.apiKey = ''
  p.clearKey = false
  if (p.protocol === 'ANTHROPIC') {
    for (const model of p.models) { model.jsonObject = false; model.tokenField = 'max_tokens' }
  }
}

/** 仅拉取候选，保留已登记模型和手填内容。
 * @param p 当前服务
 */
function discover(p: TextProvider) {
  void run('读取目录中…', async () => {
    catalog.value = await discoverModels(p)
    notice.value = catalog.value.length ? '获得 ' + catalog.value.length + ' 个候选，请选择或手填后添加。' : '目录为空，请手动添加模型。'
  })
}

/** 按上游标识登记模型，首个模型直接选作默认 GM。
 * @param p 当前服务
 */
function addModel(p: TextProvider) {
  const id = candidate.value.trim()
  if (!id || p.models.some(m => m.id === id)) { error.value = '请输入尚未添加的模型 ID。'; return }
  p.models.push({ id, maxTokens: 2048, jsonObject: p.protocol === 'OPENAI_CHAT',
    tokenField: p.baseUrl === presets.get('OpenAI') ? 'max_completion_tokens' : 'max_tokens' })
  if (!form.value!.defaultBinding) {
    form.value!.defaultBinding = { providerId: p.id, modelId: id }
    if (!saved.value?.revision) form.value!.enabled = true
  }
  candidate.value = ''
}

/** 判断用途引用，删除前须先解绑。
 * @param p 服务商
 * @param id 可选模型标识
 */
function used(p: TextProvider, id?: string) {
  return [form.value?.defaultBinding, form.value?.judgeBinding].some((b: ModelBinding | null | undefined) =>
    b?.providerId === p.id && (id === undefined || b.modelId === id))
}

/** 删除未绑定条目，保存后生效。
 * @param p 服务商
 * @param id 仅删除指定模型，缺省删除整个服务
 */
function remove(p: TextProvider, id?: string) {
  if (used(p, id)) { error.value = '请先在用途分配中更换或解除绑定。'; return }
  if (!window.confirm('从配置中移除「' + (id ?? p.name) + '」？保存后生效。')) return
  if (id) p.models = p.models.filter(m => m.id !== id)
  else { form.value!.providers = form.value!.providers.filter(item => item.id !== p.id); selected.value = '' }
}

/** 检测单个模型，不携带游戏数据。
 * @param p 当前服务
 * @param id 上游模型标识
 */
function check(p: TextProvider, id: string) {
  void run('正在检测 ' + id + '…', async () => {
    await checkModel(p, id)
    notice.value = id + ' 的 JSON 样例通过。游戏提案与描写仍需实际验证。'
  })
}

/** 保存全部草稿并采用服务端返回的版本。 */
function save() {
  const data = form.value
  if (!data) return
  if (data.enabled && !data.defaultBinding) { error.value = '请先添加模型并选定默认 GM。'; return }
  if (data.providers.some(p => !p.name.trim() || !p.baseUrl.trim() || p.models.some(m =>
    !Number.isInteger(m.maxTokens) || m.maxTokens < 256 || m.maxTokens > 65536))) {
    error.value = '请补齐所有服务的名称、地址和 256 至 65536 之间的整数预算。'; return
  }
  if (data.requiresSetup && !window.confirm('保存前会在配置目录备份含密钥的旧文件，然后替换为新配置。继续？')) return
  void run('正在保存…', async () => {
    reset(await saveNarrativeSettings(data))
    notice.value = '已保存。新操作使用新配置，进行中的回合继续使用原配置。'
  })
}
</script>

<template>
  <section class="form-panel settings-panel text-models">
    <h2>文字模型</h2>
    <fieldset v-if="form" :disabled="!!busy">
      <p v-if="form.requiresSetup" class="form-error">检测到旧版单模型配置，请重新登记服务和密钥。首次保存会备份原文件。</p>
      <label><input v-model="form.enabled" type="checkbox"> 启用文字模型</label>
      <div class="tools">
        <select v-model="preset" aria-label="新服务预设"><option v-for="name in presetNames" :key="name">{{ name }}</option></select>
        <button type="button" class="quiet-button" @click="addProvider">＋ 新增服务</button>
      </div>
      <div class="tools">
        <button v-for="p in form.providers" :key="p.id" type="button" class="choice-chip" :aria-pressed="selected === p.id"
          @click="selected = p.id">{{ p.name || '未命名' }} · {{ p.id.slice(0, 8) }}</button>
      </div>
      <template v-if="current">
        <div class="form-grid">
          <label class="field">服务名称<input v-model="current.name"></label>
          <label class="field">协议<select v-model="current.protocol" @change="changedEndpoint(current)">
            <option value="OPENAI_CHAT">OpenAI Chat Completions</option><option value="ANTHROPIC">Anthropic Messages</option>
          </select></label>
        </div>
        <label class="field">基础地址<input v-model.trim="current.baseUrl" type="url" @input="changedEndpoint(current)">
          <small>含版本路径，不含具体接口。本地地址指后端所在机器，回环地址可免密。</small></label>
        <label class="field">API Key<input v-model="current.apiKey" type="password" autocomplete="new-password" :disabled="current.clearKey"
          :placeholder="retainKey ? '已配置，留空沿用' : '云端必填，变更地址或协议后请重新输入'"></label>
        <label v-if="retainKey && localService"><input v-model="current.clearKey" type="checkbox" @change="current.apiKey = ''"> 清除本地服务密钥</label>
        <div class="tools">
          <button class="quiet-button" @click="discover(current)">获取模型列表</button>
          <button class="quiet-button" @click="remove(current)">删除服务</button>
        </div>
        <div class="tools">
          <input v-model="candidate" list="model-catalog" placeholder="选择或输入模型 ID" aria-label="候选模型" @keydown.enter.prevent="addModel(current)">
          <datalist id="model-catalog"><option v-for="id in catalog" :key="id" :value="id"/></datalist>
          <button class="quiet-button" @click="addModel(current)">添加模型</button>
        </div>
        <small>检测向上述地址发送一次短请求，可能计费。仅检查 JSON 样例，不发送游戏资料。</small>
        <article v-for="m in current.models" :key="m.id">
          <strong>{{ m.id }}</strong>
          <div class="tools">
            <label class="field">首轮输出上限<input v-model.number="m.maxTokens" type="number" min="256" max="65536"></label>
            <template v-if="current.protocol === 'OPENAI_CHAT'">
              <label class="field">预算字段<select v-model="m.tokenField"><option>max_tokens</option><option>max_completion_tokens</option></select></label>
              <label><input v-model="m.jsonObject" type="checkbox"> 请求 JSON 模式</label>
            </template>
          </div>
          <small v-if="!m.jsonObject">通过提示约束输出，后端仍严格校验 JSON。</small>
          <div class="tools"><button class="quiet-button" @click="check(current, m.id)">检测此模型</button>
            <button class="quiet-button" @click="remove(current, m.id)">移除模型</button></div>
        </article>
      </template>
      <h3>用途分配</h3>
      <label class="field">默认 GM<select v-model="form.defaultBinding"><option :value="null">未选择</option>
        <option v-for="o in options" :key="JSON.stringify(o.value)" :value="o.value">{{ o.label }}</option></select></label>
      <label class="field">世界草案验收 · Judge<select v-model="form.judgeBinding"><option :value="null">跟随默认 GM</option>
        <option v-for="o in options" :key="JSON.stringify(o.value)" :value="o.value">{{ o.label }}</option></select>
        <small>始终独立验收。指定其他服务后，验收所需的世界资料将发给该服务。</small></label>
      <div class="tools"><button class="primary-button" :disabled="!dirty" @click="save">保存全部配置</button>
        <button v-if="dirty && saved" class="quiet-button" @click="reset(saved)">撤销更改</button>
        <small v-if="dirty">有未保存的更改</small></div>
    </fieldset>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>
    <p v-if="busy || notice" class="success-message" role="status">{{ busy || notice }}</p>
  </section>
</template>

<style scoped>
fieldset { display:grid; gap:16px; min-width:0; margin:0; padding:0; border:0 }
.tools { display:flex; align-items:center; gap:10px; flex-wrap:wrap }
.tools > input, .tools > select { flex:1; min-width:150px }
select, input:not([type=checkbox]) { color:var(--text); background:var(--surface-soft); border:1px solid var(--line); padding:10px; border-radius:var(--radius); max-width:100% }
article { display:grid; gap:12px; padding:15px; border:1px solid var(--line); border-radius:var(--radius); min-width:0; overflow-wrap:anywhere }
small { color:var(--muted); line-height:1.6 }
[aria-pressed=true] { border-color:var(--accent); color:var(--accent-strong) }
h3 { margin:8px 0 0 }
</style>
