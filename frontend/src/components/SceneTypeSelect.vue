<script setup lang="ts">
import { nextTick, ref } from 'vue'
import { sceneTypeLabel } from './sceneTypes'

defineProps<{ id: string; types: string[]; labels: Record<string, string> }>()
const type = defineModel<string>({ required: true })
const custom = ref(false)
const customInput = ref<HTMLInputElement | null>(null)
const customOption = ':custom'

/** 更换中文场景分类，选择自定义项时打开类型 ID 输入框。
 * @param event 场景类型下拉框的 change 事件
 */
async function changeType(event: Event) {
  const selection = (event.target as HTMLSelectElement).value
  custom.value = selection === customOption
  type.value = custom.value ? '' : selection
  if (custom.value) {
    await nextTick()
    customInput.value?.focus()
  }
}
</script>

<template>
  <div class="scene-type-select">
    <select :id="id" :value="custom ? customOption : type" @change="changeType">
      <option value="" disabled>请选择场景类型</option>
      <option v-for="key in types" :key="key" :value="key">{{ sceneTypeLabel(key, labels) }}</option>
      <option :value="customOption">输入自定义类型</option>
    </select>
    <label v-if="custom" class="custom-type">
      自定义类型 ID
      <input ref="customInput" v-model.trim="type" maxlength="64" required
        placeholder="使用小写字母、数字、下划线或连字符" />
    </label>
  </div>
</template>

<style scoped>
.scene-type-select, .custom-type { display: grid; gap: 6px; min-width: 0; }
.custom-type { font-size: 13px; }
</style>
