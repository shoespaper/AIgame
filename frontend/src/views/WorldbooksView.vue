<script setup lang="ts">
import { nextTick, onMounted, ref } from 'vue'
import WorldbookTransfer from '../components/WorldbookTransfer.vue'
import WorldbookTags from '../components/WorldbookTags.vue'
import { deleteWorldbook, getWorldbook, loadGameCatalog, updateWorldbook } from '../api/client'
import type { GameCatalog, WorldbookEdit } from '../api/types'

const catalog = ref<GameCatalog | null>(null)
const transfer = ref<InstanceType<typeof WorldbookTransfer>>()
const importedId = ref('')

/** 定位刚导入的世界书。
 * @param updated 已刷新的目录
 * @param id 新书的稳定标识
 */
async function imported(updated: GameCatalog, id: string) {
  catalog.value = updated
  importedId.value = id
  error.value = ''
  notice.value = '世界书已导入。'
  await nextTick()
  document.getElementById('book-' + id)?.scrollIntoView({ block: 'nearest' })
}
const busy = ref(false)
const error = ref('')
const notice = ref('')
const editing = ref<{ id: string; name: string; form: WorldbookEdit } | null>(null)

/** 加载世界书列表。 */
async function load() {
  try { catalog.value = await loadGameCatalog() } catch (cause) { error.value = cause instanceof Error ? cause.message : '无法读取世界书目录。' }
}

/** 读取单个世界书详情并填充编辑表单。
 * @param worldId 世界书标识
 */
async function startEdit(worldId: string) {
  busy.value = true; error.value = ''; notice.value = ''
  try {
    const detail = await getWorldbook(worldId)
    editing.value = { id: worldId, name: detail.name, form: detail }
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '无法读取世界书详情。' } finally { busy.value = false }
}

/** 覆盖保存当前编辑的世界书。 */
async function saveEdit() {
  if (!editing.value || busy.value) return
  busy.value = true; error.value = ''; notice.value = ''
  try {
    await updateWorldbook(editing.value.id, editing.value.form)
    editing.value = null
    notice.value = '世界书已更新。'
    await load()
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '保存失败。' } finally { busy.value = false }
}

/** 删除世界书前二次确认。
 * @param worldId 世界书标识
 */
async function remove(worldId: string) {
  if (!window.confirm('确定删除这个世界书吗？此操作不可撤销。')) return
  busy.value = true; error.value = ''; notice.value = ''
  try { await deleteWorldbook(worldId); notice.value = '世界书已删除。'; await load() } catch (cause) { error.value = cause instanceof Error ? cause.message : '删除失败。' } finally { busy.value = false }
}

onMounted(() => { void load() })
</script>

<template>
  <section class="page-content game-flow worldbooks-page">
    <div class="section-heading">
      <div><p class="eyebrow">WORLDBOOKS</p><h1>世界书</h1><p class="lede">导入、编辑或分享世界设定。内置世界书只读，可导出。</p></div>
      <button v-if="!editing" class="primary-button" type="button" :disabled="!catalog || busy" @click="transfer?.open()">导入世界书</button>
    </div>
    <WorldbookTransfer v-if="catalog" ref="transfer" :catalog="catalog" @imported="imported" />

    <p v-if="notice" class="success-message" role="status">{{ notice }}</p>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>

    <form v-if="editing" class="form-panel world-edit-panel" @submit.prevent="saveEdit">
      <div class="panel-heading"><p class="panel-kicker">EDIT</p><h2>编辑「{{ editing.name }}」</h2></div>
      <div class="form-grid">
        <label class="field wide"><span>世界名称</span>
          <input v-model="editing.form.name" required maxlength="200" :disabled="busy" />
        </label>
        <label class="field wide"><span>世界设定</span>
          <textarea v-model="editing.form.descriptionHint" rows="16" :disabled="busy"
            placeholder="描述这个世界的历史、地理、势力与故事氛围。" />
        </label>
      </div>
      <div class="form-actions">
        <button class="quiet-button" type="button" :disabled="busy" @click="editing = null">取消</button>
        <button class="primary-button" type="submit" :disabled="busy">{{ busy ? '保存中…' : '保存修改' }}</button>
      </div>
    </form>

    <div v-else class="save-list">
      <div v-for="world in catalog?.worlds || []" :key="world.id" :id="'book-' + world.id" class="save-row world-row">
        <div class="world-row-main">
          <strong>{{ world.name }}</strong>
          <WorldbookTags v-if="catalog" :catalog="catalog" :world="world" :fresh="world.id === importedId" />
          <small class="world-summary">{{ world.description || '暂无描述' }}</small>
        </div>
        <div class="world-row-actions">
          <span v-if="!world.editable" class="world-builtin">内置 · 只读</span>
          <button class="secondary-button" type="button" :disabled="busy" @click="transfer?.open(world)">导出</button>
          <button v-if="world.editable" class="secondary-button" type="button" :disabled="busy" @click="startEdit(world.id)">编辑</button>
          <button v-if="world.editable" class="quiet-button" type="button" :disabled="busy" @click="remove(world.id)">删除</button>
        </div>
      </div>
      <p v-if="catalog && !catalog.worlds.length" class="empty-timeline">暂无世界书。</p>
    </div>
  </section>
</template>
