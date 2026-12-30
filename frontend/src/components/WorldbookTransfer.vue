<script setup lang="ts">
import { computed, ref } from 'vue'
import { ApiError, exportWorldbook, importWorldbook, loadGameCatalog, previewWorldbook } from '../api/client'
import type { GameCatalog, WorldbookFormat, WorldbookPreview } from '../api/types'

const props = defineProps<{ catalog: GameCatalog; selectAfter?: boolean }>()
const emit = defineEmits<{ imported: [catalog: GameCatalog, id: string] }>()
const panel = ref<HTMLDialogElement>()
const picker = ref<HTMLInputElement>()
const target = ref<GameCatalog['worlds'][number]>()
const format = ref<WorldbookFormat>('md')
const formats = [
  { id: 'md', title: 'Markdown · 推荐', hint: '名称、题材和正文，方便阅读和修改。' },
  { id: 'txt', title: 'TXT · 仅正文', hint: '保留原文和换行，再次导入时需自行选择题材。' },
  { id: 'json', title: 'JSON', hint: '保留名称、题材和正文的结构化数据。' },
] as const
const file = ref<File>()
const preview = ref<WorldbookPreview>()
const name = ref('')
const genres = ref<string[]>([])
const reading = ref(false)
const busy = ref(false)
const savedId = ref('')
const error = ref('')
const sameName = computed(() => props.catalog.worlds.some(world => world.name === name.value.trim()))
const invalidName = computed(() => !name.value.trim() || name.value.trim().length > 200)

/** 清除预览，使迟到的响应失效。 */
function resetFile() {
  file.value = undefined
  preview.value = undefined
  reading.value = false
  error.value = ''
  if (picker.value) picker.value.value = ''
}

/** 打开导入或导出窗口。@param world 已选导出目标，省略时导入 */
function open(world?: GameCatalog['worlds'][number]) {
  resetFile()
  savedId.value = ''
  target.value = world
  format.value = 'md'
  panel.value?.showModal()
}
defineExpose({ open })

/** 按选中文件发起只读预览，换文件后忽略此前请求。 */
async function choose() {
  const selected = picker.value?.files?.[0]
  if (!selected) return
  resetFile()
  if (selected.size > props.catalog.maxWorldbookBytes) {
    error.value = '文件过大，最大支持 ' + props.catalog.maxWorldbookBytes / 1048576 + ' MiB。'
    return
  }
  file.value = selected
  reading.value = true
  try {
    const result = await previewWorldbook(selected)
    if (file.value !== selected) return
    preview.value = result
    name.value = selected.name.replace(/\.[^.]+$/, '')
    genres.value = [...result.genres]
  } catch (cause) {
    if (file.value === selected) error.value = cause instanceof Error ? cause.message : '预览失败，请重新选择。'
  } finally {
    if (file.value === selected) reading.value = false
  }
}

/** 依次添加题材或取消已选项。@param id 题材标识 */
function toggle(id: string) {
  if (genres.value.includes(id)) genres.value = genres.value.filter(value => value !== id)
  else if (genres.value.length < props.catalog.maxGenres) genres.value.push(id)
}

/** 下载所选格式，或保存副本并刷新目录。已取得标识时只重试刷新。 */
async function submit() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (target.value) {
      const blob = await exportWorldbook(target.value.id, format.value)
      const link = document.createElement('a')
      link.href = URL.createObjectURL(blob)
      link.download = target.value.name.replace(/[\\/:*?"<>|]/g, '_') + '.' + format.value
      link.click()
      setTimeout(() => URL.revokeObjectURL(link.href), 30000)
    } else {
      if (!savedId.value) {
        if (!file.value || !preview.value || invalidName.value) return
        savedId.value = (await importWorldbook(file.value, name.value.trim(), genres.value)).worldbookId
      }
      const updated = await loadGameCatalog()
      if (!updated.worlds.some(world => world.id === savedId.value)) throw new Error('目录尚未更新。')
      emit('imported', updated, savedId.value)
    }
    panel.value?.close()
  } catch (cause) {
    if (savedId.value) error.value = '世界书已保存，目录刷新失败。请重试刷新。'
    else if (!target.value && cause instanceof ApiError && [0, 502, 503, 504].includes(cause.status)) {
      error.value = '未能确认导入结果，请先刷新页面核对目录，避免重复导入。'
    } else error.value = cause instanceof Error ? cause.message : '操作失败，请重试。'
  } finally { busy.value = false }
}
</script>

<template>
  <Teleport to="body">
    <dialog ref="panel" aria-labelledby="transfer-heading" @cancel="busy && $event.preventDefault()" @close="resetFile">
      <form @submit.prevent="submit">
        <h2 id="transfer-heading">{{ target ? '导出「' + target.name + '」' : '导入世界书' }}</h2>
        <template v-if="target">
          <p>仅导出已保存的世界设定，不含角色和游戏进度。分享前请检查私人信息。</p>
          <label v-for="option in formats" :key="option.id" class="format" :class="{ active: format === option.id }">
            <input v-model="format" type="radio" name="format" :value="option.id"
              :disabled="busy || (option.id === 'txt' && !target.description.trim())" />
            <span>{{ option.title }}<small>{{ option.id === 'txt' && !target.description.trim() ? '正文为空，无法导出 TXT。' : option.hint }}</small></span>
          </label>
        </template>
        <template v-else-if="!savedId">
          <p>支持 MD、TXT 和 AIgame JSON。文件将上传到游戏服务器预览，不调用 AI。</p>
          <input ref="picker" type="file" hidden accept=".md,.markdown,.txt,.json" @change="choose" />
          <div class="actions">
            <button class="secondary-button" type="button" :disabled="busy" @click="picker?.click()">{{ file ? '换一份文件' : '选择文件' }}</button>
            <small>{{ reading ? '正在读取…' : file?.name }}</small>
          </div>
          <template v-if="preview">
            <label class="field"><span>世界名称</span><input v-model="name" maxlength="200" required :disabled="busy" /></label>
            <button v-if="preview.name && preview.name !== name" class="quiet-button" type="button" :disabled="busy"
              @click="name = preview.name">使用书内名称「{{ preview.name }}」</button>
            <p v-if="invalidName" class="form-error">请填写 1 至 200 个字符的名称。</p>
            <p v-else-if="sameName" class="warning">已有同名世界书，将新建副本，原书保持不变。</p>
            <fieldset :disabled="busy">
              <legend>世界题材 · 可选</legend>
              <div class="actions">
                <button v-for="item in catalog.genreChoices" :key="item.id" type="button" class="genre"
                  :aria-pressed="genres.includes(item.id)" :disabled="!genres.includes(item.id) && genres.length >= catalog.maxGenres"
                  @click="toggle(item.id)">{{ genres.includes(item.id) ? (genres.indexOf(item.id) === 0 ? '主 · ' : '次 · ') : '' }}{{ item.label }}</button>
              </div>
              <small>最多选 {{ catalog.maxGenres }} 项，先选主题材。再次点击可取消。玩法与规则在开局第二阶段选择。</small>
            </fieldset>
            <small>世界设定 · 原文预览</small>
            <pre tabindex="0">{{ preview.descriptionHint || '未填写世界设定' }}</pre>
          </template>
        </template>
        <p v-if="error" class="form-error" role="alert">{{ error }}</p>
        <footer>
          <button type="button" class="quiet-button" :disabled="busy" @click="panel?.close()">{{ savedId ? '关闭' : '取消' }}</button>
          <button class="primary-button" :disabled="busy || (!target && !savedId && (!preview || invalidName))">
            {{ busy ? '处理中…' : target ? '下载 .' + format : savedId ? '刷新目录' : selectAfter ? '导入并选中' : '导入到世界书' }}
          </button>
        </footer>
      </form>
    </dialog>
  </Teleport>
</template>

<style scoped>
dialog { width: min(620px, 94vw); max-height: 92dvh; padding: clamp(16px, 4vw, 28px); border: 1px solid var(--line); border-radius: 14px; background: var(--surface); color: var(--text); overflow-wrap: anywhere; }
dialog::backdrop { background: #030a10ce; }
form { display: grid; gap: 14px; grid-template-columns: minmax(0, 1fr); }
p, h2 { margin: 0; }
p:not(.form-error), small { display: block; color: var(--muted); font-size: 14px; line-height: 1.6; }
p.warning:not(.form-error) { color: var(--accent-strong); }
.actions, footer, .format { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
footer { justify-content: flex-end; }
fieldset, .format, .genre { border: 1px solid var(--line); border-radius: 8px; padding: 12px; min-width: 0; }
fieldset small { margin-top: 10px; }
.format, .genre { cursor: pointer; background: var(--surface-soft); color: inherit; }
.genre { padding: 7px 10px; font-size: 14px; }
.format input { accent-color: var(--accent); }
.active, [aria-pressed=true] { border-color: var(--accent); color: var(--accent-strong); background: #302b22; }
pre { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; max-height: 22vh; overflow: auto; padding: 12px; background: var(--canvas); font: inherit; line-height: 1.7; }
</style>
