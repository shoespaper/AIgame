<script setup lang="ts">
import { sceneTypeGroups, sceneTypeLabel } from './sceneTypes'

defineProps<{ id: string; labels: Record<string, string> }>()
const type = defineModel<string>({ required: true })
</script>

<template>
  <select :id="id" v-model="type" required>
    <option value="" disabled>请选择场景类型</option>
    <optgroup v-for="group in sceneTypeGroups" :key="group.id" :label="group.label">
      <option v-for="key in Object.keys(group.types)" :key="key" :value="key">{{ sceneTypeLabel(key, labels, true) }}</option>
    </optgroup>
  </select>
  <small v-if="type === 'unknown'">未分类背景仅自动用于当前画面，其他地点可手动选用。</small>
</template>
