<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { libraryImageUrl, listImageLibraries } from '../api/client'
import type { AssetRef, ImageLibrary } from '../api/types'
import { periodLabels } from '../components/sceneSky'
import { sceneTypeGroups, sceneTypeLabel } from '../components/sceneTypes'

defineProps<{ picker?: boolean; busy?: boolean; selectionError?: string }>()
const emit = defineEmits<{ select: [reference: AssetRef]; preview: [] }>()
const libraries = ref<ImageLibrary[]>([])
const loading = ref(true)
const error = ref('')
const category = ref('')
const sceneType = ref('')
const query = ref('')
const failed = ref(new Set<string>())
const preview = ref<HTMLDialogElement>()

/** 仅为浏览归类已知细分类型，保留素材原始绑定和世界书内的显示名。 */
const displayTypes = new Map([
  ['guild_hall', 'hall'], ['guildhall', 'hall'], ['chapel_interior', 'hall'],
  ['tavern_interior', 'hall'], ['stone_cottage', 'room'], ['forest_path', 'forest'],
  ['mine_entrance', 'mine'],
])
const categories = [...sceneTypeGroups, { id: 'custom', label: '自定义场景', types: {} }]
const groupByType = new Map(sceneTypeGroups.flatMap(group =>
  Object.keys(group.types).map(id => [id, group.id] as const)))

/** 为已移除或同名的世界书附上库标识，方便在详情中辨认来源。
 * @param library 已保存图片所在的素材库
 */
function worldLabel(library: ImageLibrary): string {
  const name = library.worldName
  if (name && !libraries.value.some(other => other.id !== library.id && other.worldName === name)) return name
  return `${name || '未关联世界书'} · ${library.id.slice(0, 8)}`
}

const images = computed(() => libraries.value.flatMap(library => {
  const label = worldLabel(library)
  return library.assets.map(asset => {
    const id = displayTypes.get(asset.sceneType) ?? asset.sceneType
    const group = groupByType.get(id) ?? 'custom'
    const type = sceneTypeLabel(asset.sceneType, library.typeLabels)
    return {
      asset, libraryId: library.id, world: label, group, typeId: id, type,
      categoryLabel: group === 'custom' ? type : sceneTypeLabel(id),
      src: libraryImageUrl(library.id, asset.id),
      period: periodLabels[asset.period ?? 'BASE'],
    }
  })
}).sort((a, b) => Date.parse(b.asset.createdAt) - Date.parse(a.asset.createdAt)))
const groups = computed(() => categories.map(group => {
  const items = images.value.filter(image => image.group === group.id)
  const ids = new Set(items.map(image => image.typeId))
  const types = group.id === 'custom' ? [...ids].sort() : Object.keys(group.types).filter(id => ids.has(id))
  return { ...group, count: items.length, ids: types }
}).filter(group => group.count))
const typeOptions = computed(() => groups.value.filter(group => !category.value || group.id === category.value))
const visible = computed(() => {
  const text = query.value.trim().toLowerCase()
  return images.value.filter(image => (!category.value || image.group === category.value)
    && (!sceneType.value || image.typeId === sceneType.value)
    && (!text || [image.asset.name, image.categoryLabel, image.type, image.asset.sceneType, image.typeId,
      image.asset.location, image.world].some(value => value?.toLowerCase().includes(text))))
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
  emit('preview')
  selected.value = image
  await nextTick()
  preview.value?.showModal()
}

onMounted(load)
</script>

<template>
  <section class="gallery" :class="{ picker }" aria-labelledby="gallery-title">
    <header class="gallery-header">
      <div>
        <p class="eyebrow">IMAGE LIBRARY</p>
        <h1 id="gallery-title">{{ picker ? '选择已有背景' : '图片素材库' }} <small v-if="!loading && !error" aria-live="polite">{{ visible.length }} 张</small></h1>
      </div>
      <div v-if="images.length" class="filters">
        <select v-model="category" aria-label="按场景大类筛选" @change="sceneType = ''">
          <option value="">全部场景</option>
          <option v-for="group in groups" :key="group.id" :value="group.id">{{ group.label }}（{{ group.count }}）</option>
        </select>
        <select v-model="sceneType" aria-label="按场景类型筛选">
          <option value="">全部类型</option>
          <optgroup v-for="group in typeOptions" :key="group.id" :label="group.label">
            <option v-for="id in group.ids" :key="id" :value="id">{{ sceneTypeLabel(id) }}</option>
          </optgroup>
        </select>
        <input v-model="query" type="search" aria-label="搜索素材" placeholder="搜索名称、类型、地点或世界书" />
      </div>
    </header>

    <p v-if="picker" class="hint">点击图片预览，确认后应用到当前场景。可跨世界书、跨时段选择。</p>
    <p v-if="loading" class="notice" role="status">正在读取图片素材…</p>
    <div v-else-if="error" class="notice" role="alert">
      <p>{{ error }}</p>
      <button class="secondary-button" type="button" @click="load">重新加载</button>
    </div>
    <p v-else-if="!images.length" class="notice">还没有图片素材。在游戏中保存场景背景后，就能在这里查看。</p>
    <div v-else-if="!visible.length" class="notice" role="status">
      <p>没有匹配的图片。</p>
      <button class="quiet-button" type="button" @click="category = ''; sceneType = ''; query = ''">清除筛选</button>
    </div>
    <div v-else class="grid">
      <button v-for="image in visible" :key="image.src" class="tile" type="button" aria-haspopup="dialog"
        @click="openPreview(image)">
        <span class="thumbnail">
          <span v-if="failed.has(image.src)">图片加载失败</span>
          <img v-else :src="image.src" alt="" loading="lazy" @error="failed.add(image.src)" />
        </span>
        <span class="caption" :title="[image.asset.name, image.categoryLabel, image.period].join(' · ')">
          <strong>{{ image.asset.name }}</strong>
          <span>{{ image.categoryLabel }}</span>
          <span>{{ image.period }}</span>
        </span>
      </button>
    </div>

    <dialog ref="preview" aria-labelledby="image-title" @close="selected = null" @cancel="busy && $event.preventDefault()" @click.self="!busy && preview?.close()">
      <article v-if="selected">
        <header>
          <h2 id="image-title">{{ selected.asset.name }}</h2>
          <button type="button" class="quiet-button" :disabled="busy" @click="preview?.close()">关闭</button>
        </header>
        <p v-if="failed.has(selected.src)" class="notice">图片加载失败，请刷新页面后重试。</p>
        <img v-else :src="selected.src" :alt="selected.asset.name" @error="failed.add(selected.src)" />
        <footer>
          <span>{{ selected.world }} · {{ selected.type }} · {{ selected.period }}</span>
          <span v-if="selected.asset.location">{{ selected.asset.location }}</span>
          <span>{{ selected.asset.width }} × {{ selected.asset.height }}</span>
          <button v-if="picker" type="button" class="primary-button" :disabled="busy || failed.has(selected.src)"
            @click="emit('select', { libraryId: selected.libraryId, assetId: selected.asset.id })">
            {{ busy ? '应用中…' : '应用到当前场景' }}
          </button>
        </footer>
        <p v-if="selectionError" class="form-error" role="alert">{{ selectionError }}</p>
      </article>
    </dialog>
  </section>
</template>

<style scoped>
.gallery { max-width: 1160px; margin: auto; padding: 38px 0 80px; }
.gallery.picker { padding: 0; }
.picker h1 { font-size: 24px; }
.hint { margin: 0 0 16px; color: var(--muted); font-size: 14px; }
dialog .form-error { padding: 0 18px 16px; }
.gallery-header, dialog header, dialog footer { display: flex; justify-content: space-between; align-items: center; gap: 16px; }
.gallery-header { align-items: end; flex-wrap: wrap; margin-bottom: 24px; }
.eyebrow { margin-bottom: 10px; }
h1, h2 { margin: 0; }
h1 { font-size: clamp(28px, 4vw, 38px); }
small { font: 14px system-ui; color: var(--muted); white-space: nowrap; }
.filters { display: grid; grid-template-columns: 1.2fr 1fr 1.8fr; gap: 10px; width: min(100%, 600px); font-size: 14px; }
.filters select, .filters input { min-width: 0; width: 100%; }
.notice { padding: 54px 16px; text-align: center; color: var(--muted); background: var(--surface); border-radius: var(--radius); }
.grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(min(100%, 290px), 1fr)); gap: 20px; }
.tile, dialog { padding: 0; color: var(--text); border: 1px solid var(--line); border-radius: var(--radius); background: var(--surface); overflow-wrap: anywhere; }
.tile { display: flex; flex-direction: column; text-align: left; overflow: hidden; cursor: zoom-in; }
.tile:hover, .tile:focus-visible { border-color: var(--accent); }
.thumbnail { position: relative; display: grid; place-items: center; width: 100%; aspect-ratio: 16/9; }
.thumbnail, dialog img { background: conic-gradient(#394751 25%, #45545e 0 50%, #394751 0 75%, #45545e 0) 0 0 / 20px 20px; }
.thumbnail img { position: absolute; width: 100%; height: 100%; object-fit: cover; }
.caption, dialog footer { color: var(--muted); font-size: 13px; }
.caption { display: flex; align-items: baseline; gap: 10px; width: 100%; box-sizing: border-box; padding: 12px 14px; white-space: nowrap; }
.caption strong, .caption span { overflow: hidden; text-overflow: ellipsis; }
.caption strong { flex: 1; color: var(--text); font-size: 14px; }
.caption span:first-of-type { max-width: 38%; }
.caption span:last-child { flex: none; }
dialog { width: min(1100px, 95vw); max-height: 94dvh; }
dialog::backdrop { background: rgb(0 0 0 / 80%); }
dialog header, dialog footer { padding: 14px 18px; }
dialog button { flex: none; min-height: 36px; }
dialog img { display: block; max-width: 100%; max-height: 70dvh; margin: auto; }
dialog footer { flex-wrap: wrap; gap: 8px 20px; }
@media (max-width: 640px) {
  .gallery { padding-top: 16px; }
  .filters { grid-template-columns: 1.2fr 1fr; }
  .filters input { grid-column: 1 / -1; }
}
</style>
