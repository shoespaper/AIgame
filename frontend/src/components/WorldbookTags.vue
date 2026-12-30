<script setup lang="ts">
import { computed } from 'vue'
import type { GameCatalog } from '../api/types'

const props = defineProps<{ catalog: GameCatalog; world: GameCatalog['worlds'][number]; fresh: boolean }>()
/** 只为同名书显示能区分彼此的标识前缀。 */
const shortId = computed(() => {
  const { world, catalog } = props
  const others = catalog.worlds.filter(item => item.name === world.name && item.id !== world.id)
  if (!others.length) return ''
  let size = 8
  while (size < world.id.length && others.some(item => item.id.startsWith(world.id.slice(0, size)))) size++
  return world.id.slice(0, size)
})
const labels = computed(() => props.world.genres.map(id => props.catalog.genreChoices.find(item => item.id === id)?.label).join(' / '))
</script>
<template>
  <small v-if="fresh || labels || shortId" class="tags">{{ [fresh ? '刚导入' : '', labels, shortId].filter(Boolean).join(' · ') }}</small>
</template>
<style scoped>
small.tags { color: var(--accent-strong); font-size: 12px; margin-top: 4px; }
</style>
