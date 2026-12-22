<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { libraryImageUrl, listImageLibraries } from '../api/client'
import type { ImageLibrary } from '../api/types'
import { periodLabels } from '../components/sceneSky'
import { sceneTypeLabel } from '../components/sceneTypes'

const libraries = ref<ImageLibrary[]>([])
const loading = ref(true)
const error = ref('')
const world = ref('')
const query = ref('')
const failed = ref(new Set<string>())
const preview = ref<HTMLDialogElement>()

/** 为已移除或同名的世界书附上库标识，筛选始终使用完整标识。
 * @param library 已保存图片所在的素材库
 */
function worldLabel(library: ImageLibrary): string {
  const name = library.worldName
  if (name && !libraries.value.some(other => other.id !== library.id && other.worldName === name)) return name
  return `${name || '未关联世界书'} · ${library.id.slice(0, 8)}`
}

const images = computed(() => libraries.value.flatMap(library => {
  const label = worldLabel(library)
  return library.assets.map(asset => ({
    asset, libraryId: library.id, world: label,
    src: libraryImageUrl(library.id, asset.id),
    type: sceneTypeLabel(asset.sceneType, library.typeLabels),
    period: periodLabels[asset.period ?? 'BASE'],
  }))
}).sort((a, b) => Date.parse(b.asset.createdAt) - Date.parse(a.asset.createdAt)))
const visible = computed(() => {
  const text = query.value.trim().toLowerCase()
  return images.value.filter(image => (!world.value || image.libraryId === world.value)
    && (!text || [image.asset.name, image.type, image.asset.location].some(value => value?.toLowerCase().includes(text))))
})
type LibraryImage = (typeof images.value)[number]
const selected = ref<LibraryImage | null>(null)

/** 加载已保存素材，清单读取失败时允许原地重试。 */
async function load() {
  loading.value = true
  error.value = ''
  try {
    libraries.value = await listImageLibraries()
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '无法读取图片素材库。'
  } finally {
    loading.value = false
  }
}

/** 预览所选原图，关闭后保留列表筛选和滚动位置。
 * @param image 由素材库标识和素材标识确定的图片
 */
async function openPreview(image: LibraryImage) {
  selected.value = image
  await nextTick()
  preview.value?.showModal()
}

onMounted(load)
</script>

<template>
  <section class="gallery" aria-labelledby="gallery-title">
    <header class="gallery-header">
      <div>
        <p class="eyebrow">IMAGE LIBRARY</p>
        <h1 id="gallery-title">图片素材库 <small v-if="!loading && !error" aria-live="polite">{{ visible.length }} 张</small></h1>
      </div>
      <div v-if="images.length" class="filters">
        <select v-model="world" aria-label="按世界书筛选">
          <option value="">全部世界书</option>
          <option v-for="library in libraries" :key="library.id" :value="library.id">{{ worldLabel(library) }}</option>
        </select>
        <input v-model="query" type="search" aria-label="搜索素材" placeholder="搜索名称、场景类型或地点" />
      </div>
    </header>

    <p v-if="loading" class="notice" role="status">正在读取图片素材…</p>
    <div v-else-if="error" class="notice" role="alert">
      <p>{{ error }}</p>
      <button class="secondary-button" type="button" @click="load">重新加载</button>
    </div>
    <p v-else-if="!images.length" class="notice">还没有图片素材。在游戏中保存场景背景后，就能在这里查看。</p>
    <div v-else-if="!visible.length" class="notice" role="status">
      <p>没有匹配的图片。</p>
      <button class="quiet-button" type="button" @click="world = ''; query = ''">清除筛选</button>
    </div>
    <div v-else class="grid">
      <button v-for="image in visible" :key="image.src" class="tile" type="button" aria-haspopup="dialog"
        @click="openPreview(image)">
        <span class="thumbnail">
          <span v-if="failed.has(image.src)">图片加载失败</span>
          <img v-else :src="image.src" alt="" loading="lazy" @error="failed.add(image.src)" />
          <span class="period">{{ image.period }}</span>
        </span>
        <strong>{{ image.asset.name }}</strong>
        <span class="caption">{{ image.world }} · {{ image.type }}</span>
      </button>
    </div>

    <dialog ref="preview" aria-labelledby="image-title" @close="selected = null" @click.self="preview?.close()">
      <article v-if="selected">
        <header>
          <h2 id="image-title">{{ selected.asset.name }}</h2>
          <button type="button" class="quiet-button" @click="preview?.close()">关闭</button>
        </header>
        <p v-if="failed.has(selected.src)" class="notice">图片加载失败，请刷新页面后重试。</p>
        <img v-else :src="selected.src" :alt="selected.asset.name" @error="failed.add(selected.src)" />
        <footer>
          <span>{{ selected.world }} · {{ selected.type }} · {{ selected.period }}</span>
          <span v-if="selected.asset.location">{{ selected.asset.location }}</span>
          <span>{{ selected.asset.width }} × {{ selected.asset.height }}</span>
        </footer>
      </article>
    </dialog>
  </section>
</template>

<style scoped>
.gallery { max-width: 1160px; margin: auto; padding: 38px 0 80px; }
.gallery-header, dialog header, dialog footer { display: flex; justify-content: space-between; align-items: center; gap: 16px; }
.gallery-header { align-items: end; flex-wrap: wrap; margin-bottom: 24px; }
.eyebrow { margin-bottom: 10px; }
h1, h2 { margin: 0; }
h1 { font-size: clamp(28px, 4vw, 38px); }
small { font: 14px system-ui; color: var(--muted); white-space: nowrap; }
.filters { display: flex; gap: 10px; width: min(100%, 440px); font-size: 14px; }
.filters select { width: 46%; }
.filters input { min-width: 0; flex: 1; }
.notice { padding: 54px 16px; text-align: center; color: var(--muted); background: var(--surface); border-radius: var(--radius); }
.grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(min(100%, 290px), 1fr)); gap: 20px; }
.tile, dialog { padding: 0; color: var(--text); border: 1px solid var(--line); border-radius: var(--radius); background: var(--surface); overflow-wrap: anywhere; }
.tile { display: flex; flex-direction: column; text-align: left; overflow: hidden; cursor: zoom-in; }
.tile:hover, .tile:focus-visible { border-color: var(--accent); }
.thumbnail { position: relative; display: grid; place-items: center; width: 100%; aspect-ratio: 16/9; }
.thumbnail, dialog img { background: conic-gradient(#394751 25%, #45545e 0 50%, #394751 0 75%, #45545e 0) 0 0 / 20px 20px; }
.thumbnail img { position: absolute; width: 100%; height: 100%; object-fit: cover; }
.period { position: absolute; right: 10px; bottom: 10px; padding: 4px 8px; border-radius: 5px; background: rgb(8 17 24 / 82%); font-size: 12px; }
.tile strong { margin: 14px 16px 5px; }
.caption, dialog footer { color: var(--muted); font-size: 13px; }
.caption { margin: 0 16px 16px; }
dialog { width: min(1100px, 95vw); max-height: 94dvh; }
dialog::backdrop { background: rgb(0 0 0 / 80%); }
dialog header, dialog footer { padding: 14px 18px; }
dialog button { flex: none; min-height: 36px; }
dialog img { display: block; max-width: 100%; max-height: 70dvh; margin: auto; }
dialog footer { flex-wrap: wrap; gap: 8px 20px; }
@media (max-width: 510px) {
  .gallery { padding-top: 16px; }
  .filters { flex-direction: column; }
  .filters select { width: 100%; }
}
</style>
