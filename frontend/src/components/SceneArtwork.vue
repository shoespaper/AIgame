<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { ScenePeriod, SkyMask } from '../api/types'
import { createSkyForeground } from './sceneSky'

const props = defineProps<{ src: string; alt: string; period: ScenePeriod; skyMask?: SkyMask | null }>()
const art = ref('')
const skyVisible = ref(false)
const tone = computed(() => props.period === 'BASE' ? 'DAY' : props.period)

// 时段更新只改变天空底板，同一张图和选区无需重新计算。
watch([() => props.src, () => JSON.stringify(props.skyMask ?? null)], async ([src], _, onCleanup) => {
  let active = true
  let url: string | undefined
  onCleanup(() => {
    active = false
    if (url) URL.revokeObjectURL(url)
  })
  const mask = props.skyMask
  art.value = src
  skyVisible.value = mask?.mode === 'ALPHA'
  if (mask?.mode !== 'COLOR') return
  try {
    const png = await createSkyForeground(src, mask.tolerance, mask.seeds)
    if (!active) return
    url = URL.createObjectURL(png)
    art.value = url
    skyVisible.value = true
  } catch {
    // 素材失效或像素不可读取时，仍显示原图。
  }
}, { immediate: true })
</script>

<template>
  <div class="scene-artwork" :data-sky="skyVisible ? tone : undefined">
    <img :src="art" :alt="alt" />
  </div>
</template>

<style scoped>
.scene-artwork { position: relative; overflow: hidden; }
.scene-artwork img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; }
[data-sky="DAY"] { background: linear-gradient(#6489aa, #c2d1dc 55%); }
[data-sky="DAWN"] { background: linear-gradient(#526383, #caa9a6 52%); }
[data-sky="DUSK"] { background: linear-gradient(#485675, #d5a38d 52%); }
[data-sky="NIGHT"] {
  background:
    radial-gradient(circle at 14px 19px, #e1eafa 1px, transparent 2px) 0 0 / 73px 67px,
    radial-gradient(circle at 44px 44px, #afbfdf 1px, transparent 2px) 0 0 / 119px 103px,
    linear-gradient(#080f21, #273b5d 60%);
}
[data-sky="DAWN"] img { filter: brightness(.89) saturate(.89); }
[data-sky="DUSK"] img { filter: brightness(.81) sepia(.19) saturate(1.13); }
[data-sky="NIGHT"] img { filter: brightness(.55) saturate(.68); }
</style>
