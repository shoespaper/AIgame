<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { playerId, downloadLogs, lastFailedRequestId } from '../api/client'
import { useGameStore } from '../stores/game'
import { useLogSettings } from '../stores/logSettings'

defineOptions({ inheritAttrs: false })
const props = defineProps<{ gameId?: string; turnId?: string }>()
const scope = ref<'recent' | 'turn' | 'request'>('recent')
const game = ref('')
const turn = ref('')
const request = ref('')
const valid = computed(() => scope.value === 'recent' || (scope.value === 'turn'
  ? !!game.value.trim() && !!turn.value.trim() : !!request.value.trim()))
const logs = useLogSettings()
const route = useRoute()
const exporting = ref(false)
const dialog = ref<HTMLDialogElement | null>(null)
const idField = ref<HTMLTextAreaElement | null>(null)
const requestId = ref<string | null>(null)
const store = useGameStore()
const requests = ref<{ label: string; id: string }[]>([])
const copyStatus = ref('')
const exportError = ref('')
const idOnly = computed(() => !!playerId.value || logs.mode === 'id')
const label = computed(() => exporting.value ? '导出中' : idOnly.value ? '请求 ID' : '导出日志')

/** 按偏好选择导出范围或展示当前可复制的请求 ID。 */
async function exportLogs() {
  if (exporting.value) return
  exportError.value = ''
  copyStatus.value = ''
  const options: { label: string; id: string }[] = []
  if (props.gameId && props.gameId === store.game?.gameId) {
    const opening = store.opening?.requestId
    if (opening) options.push({ label: '开局', id: opening })
    store.turns.forEach(({ text, display }, index) => {
      if (display.requestId) {
        const summary = text.length > 28 ? text.slice(0, 28) + '…' : text
        options.push({ label: `第 ${index + 1} 回合 · ${summary}`, id: display.requestId })
      }
    })
    if (store.narration?.needsInput && store.narration.requestId) {
      options.push({ label: '本次咨询或澄清', id: store.narration.requestId })
    }
  }
  options.reverse()
  const failed = lastFailedRequestId.value
  if (failed && !options.some(item => item.id === failed)) options.push({ label: '本页最近失败', id: failed })
  requests.value = options
  requestId.value = options.at(0)?.id ?? null
  request.value = lastFailedRequestId.value ?? requestId.value ?? ''
  game.value = props.gameId ?? ''
  turn.value = props.turnId ?? ''
  scope.value = game.value && turn.value ? 'turn' : 'recent'
  await nextTick()
  dialog.value?.showModal()
}

/** 下载当前范围的摘要，保留弹窗以显示缺卷或截断提示。 */
async function download() {
  if (!valid.value || exporting.value) return
  const filter: Record<string, string> = {}
  if (scope.value === 'turn') {
    filter.gameId = game.value.trim()
    filter.turnId = turn.value.trim()
  } else if (scope.value === 'request') filter.requestId = request.value.trim()
  exportError.value = ''
  copyStatus.value = ''
  exporting.value = true
  const path = route.fullPath
  try {
    const status = await downloadLogs(filter)
    if (route.fullPath === path) copyStatus.value = status
  } catch (cause) {
    if (route.fullPath !== path) return
    exportError.value = cause instanceof Error && cause.message ? cause.message : '请稍后重试。'
  } finally {
    exporting.value = false
  }
}

/** 复制弹窗中的 ID，浏览器拒绝写入时选中全文供手动复制。 */
async function copyRequestId() {
  const id = requestId.value
  if (!id) return
  try {
    await navigator.clipboard.writeText(id)
    if (requestId.value === id) copyStatus.value = '已复制'
  } catch {
    if (!dialog.value?.open || requestId.value !== id) return
    idField.value?.focus()
    idField.value?.select()
    copyStatus.value = '已选中，请手动复制'
  }
}

watch([scope, game, turn, request], () => { copyStatus.value = ''; exportError.value = '' })
watch(() => route.fullPath, () => { dialog.value?.close() })
</script>

<template>
  <button v-bind="$attrs" type="button" :disabled="exporting" :title="idOnly ? '查看并复制请求 ID' : '导出日志文件'"
    aria-haspopup="dialog" @click="exportLogs">{{ label }}</button>
  <Teleport to="body">
    <dialog ref="dialog" class="log-dialog" aria-labelledby="log-dialog-title" @keydown.esc.stop @click.stop
      @close="requestId = null">
      <h2 id="log-dialog-title">{{ idOnly ? '请求 ID' : '导出诊断日志' }}</h2>
      <template v-if="idOnly">
        <template v-if="requestId">
          <label>请求来源
            <select v-model="requestId" @change="copyStatus = ''">
              <option v-for="item in requests" :key="item.id" :value="item.id">{{ item.label }}</option>
            </select>
          </label>
          <textarea ref="idField" :value="requestId" readonly rows="2" aria-label="请求 ID" />
        </template>
        <p v-else>暂无可用的请求 ID。</p>
      </template>
      <fieldset v-else :disabled="exporting">
        <legend>仅导出摘要，不含玩家对话、提示词和模型回复原文。</legend>
        <label>导出范围
          <select v-model="scope">
            <option value="turn">游戏回合</option>
            <option value="request">单次请求</option>
            <option value="recent">最近 300 条摘要</option>
          </select>
        </label>
        <template v-if="scope === 'turn'">
          <label>游戏 ID<input v-model="game" autocomplete="off" /></label>
          <label>回合 ID<input v-model="turn" autocomplete="off" /></label>
        </template>
        <label v-if="scope === 'request'">请求 ID<input v-model="request" autocomplete="off" /></label>
        <small>{{ scope === 'recent' ? '可能包含多个存档的记录。' : '只查询保留范围内的记录，最多 2,000 条或 5 MiB。' }}</small>
      </fieldset>
      <p v-if="exportError" class="form-error" role="alert">{{ exportError }}</p>
      <div class="log-actions">
        <span role="status">{{ copyStatus }}</span>
        <button v-if="idOnly" type="button" class="primary-button" :disabled="!requestId" @click="copyRequestId">复制</button>
        <button v-else type="button" class="primary-button" :disabled="!valid || exporting" @click="download">{{ exporting ? '导出中' : '下载 .log' }}</button>
        <button type="button" class="secondary-button" @click="dialog?.close()">关闭</button>
      </div>
    </dialog>
  </Teleport>
</template>

<style scoped>
.log-dialog {
  width: min(490px, calc(100% - 32px)); padding: 20px; border: 1px solid var(--line); border-radius: 12px;
  background: var(--surface); color: var(--text); box-shadow: var(--shadow);
}
.log-dialog::backdrop { background: #080e12bc; backdrop-filter: blur(3px); }
.log-dialog h2 { margin: 0 0 16px; font-size: 18px; }
.log-dialog fieldset { padding: 0; border: 0; min-width: 0; margin: 0; }
.log-dialog label { display: grid; gap: 4px; margin: 12px 0; font-size: 14px; }
.log-dialog input, .log-dialog select { width: 100%; min-width: 0; padding: 8px; color: inherit; background: var(--surface); border: 1px solid var(--line); border-radius: 6px; }
.log-dialog legend, .log-dialog small { font-size: 13px; line-height: 1.6; }
.log-actions button { flex-shrink: 0; }
.log-dialog textarea { display: block; resize: none; font: 14px/1.5 ui-monospace, monospace; overflow-wrap: anywhere; }
.log-actions { display: flex; align-items: center; gap: 10px; margin-top: 16px; }
.log-actions span { margin-right: auto; font-size: 12px; color: var(--teal); }
</style>
