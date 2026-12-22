<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { downloadLogs, lastFailedRequestId } from '../api/client'
import { useLogSettings } from '../stores/logSettings'

defineOptions({ inheritAttrs: false })
const logs = useLogSettings()
const route = useRoute()
const exporting = ref(false)
const dialog = ref<HTMLDialogElement | null>(null)
const idField = ref<HTMLTextAreaElement | null>(null)
const requestId = ref<string | null>(null)
const copyStatus = ref('')
const exportError = ref('')
const label = computed(() => exporting.value ? '导出中' : logs.mode === 'id' ? '请求 ID' : '导出日志')

/** 按偏好下载文件或展示最近一次失败的请求 ID，弹窗打开后固定复制内容。 */
async function exportLogs() {
  if (exporting.value) return
  exportError.value = ''
  copyStatus.value = ''
  if (logs.mode === 'id') {
    requestId.value = lastFailedRequestId.value
    await nextTick()
    dialog.value?.showModal()
    return
  }
  exporting.value = true
  const path = route.fullPath
  try {
    await downloadLogs()
  } catch (cause) {
    if (route.fullPath !== path) return
    exportError.value = cause instanceof Error && cause.message ? cause.message : '请稍后重试。'
    await nextTick()
    dialog.value?.showModal()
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

watch(() => route.fullPath, () => { dialog.value?.close() })
</script>

<template>
  <button v-bind="$attrs" type="button" :disabled="exporting" :title="logs.mode === 'id' ? '查看最近失败的请求 ID' : '导出日志文件'"
    :aria-haspopup="logs.mode === 'id' ? 'dialog' : undefined" @click="exportLogs">{{ label }}</button>
  <Teleport to="body">
    <dialog ref="dialog" class="log-dialog" aria-labelledby="log-dialog-title" @keydown.esc.stop @click.stop
      @close="requestId = null">
      <h2 id="log-dialog-title">{{ exportError ? '导出日志失败' : '请求 ID' }}</h2>
      <p v-if="exportError" class="form-error">{{ exportError }}</p>
      <textarea v-else-if="requestId" ref="idField" :value="requestId" readonly rows="2" aria-label="最近失败的请求 ID" />
      <p v-else>暂无可用的请求 ID。</p>
      <div class="log-actions">
        <span role="status">{{ copyStatus }}</span>
        <button v-if="!exportError" type="button" class="primary-button" :disabled="!requestId" @click="copyRequestId">复制</button>
        <button type="button" class="secondary-button" @click="dialog?.close()">关闭</button>
      </div>
    </dialog>
  </Teleport>
</template>

<style scoped>
.log-dialog {
  width: min(410px, calc(100% - 32px)); padding: 20px; border: 1px solid var(--line); border-radius: 12px;
  background: var(--surface); color: var(--text); box-shadow: var(--shadow);
}
.log-dialog::backdrop { background: #080e12bc; backdrop-filter: blur(3px); }
.log-dialog h2 { margin: 0 0 16px; font-size: 18px; }
.log-dialog textarea { display: block; resize: none; font: 14px/1.5 ui-monospace, monospace; overflow-wrap: anywhere; }
.log-actions { display: flex; align-items: center; gap: 10px; margin-top: 16px; }
.log-actions span { margin-right: auto; font-size: 12px; color: var(--teal); }
</style>
