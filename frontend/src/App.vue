<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterView, useRoute } from 'vue-router'
import TopNav from './components/TopNav.vue'
import { health, lastFailedRequestId } from './api/client'
import { useGameStore } from './stores/game'

const route = useRoute()
const gameStore = useGameStore()
const gameSession = computed(() => route.name === 'saved-game' && route.query.phase !== 'saves')
const creatingGame = computed(() => route.name === 'game' && route.query.phase !== 'saves')
const serverState = ref<'checking' | 'online' | 'offline'>('checking')

/** 检查后端健康状态并更新连接提示。 */
async function checkHealth() {
  serverState.value = 'checking'
  try { serverState.value = (await health()).status === 'UP' ? 'online' : 'offline' } catch { serverState.value = 'offline' }
}

watch(() => route.fullPath, () => { lastFailedRequestId.value = null })
onMounted(() => { void checkHealth() })
</script>

<template>
  <div class="app-shell" :class="{ 'game-shell': gameSession || creatingGame, 'creation-shell': creatingGame }">
    <main class="page-shell" :class="{ 'game-session': gameSession || creatingGame }">
      <TopNav :show-log-export="!gameSession || gameStore.game?.gameId !== route.params.gameId" />
      <RouterView />
    </main>
    <div class="connection-pill" :class="serverState">
      <i aria-hidden="true" />{{ serverState === 'online' ? '服务在线' : serverState === 'offline' ? '服务离线' : '连接检查中' }}
    </div>
    <div class="save-toast-region" role="status" aria-atomic="true">
      <span v-if="gameSession && gameStore.saveToastTimer !== null" :key="gameStore.saveToastTimer" class="save-toast">
        <span class="save-toast-icon" aria-hidden="true">✓</span>
        保存成功
      </span>
    </div>
  </div>
</template>

<style scoped>
.save-toast-region {
  position: fixed;
  z-index: 20;
  inset: max(20px, env(safe-area-inset-top)) 12px auto;
  display: flex;
  justify-content: center;
  pointer-events: none;
}
.save-toast {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 9px 16px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--surface-raised);
  color: var(--text);
  box-shadow: 0 6px 20px rgb(0 0 0 / .25);
  font-size: 14px;
  animation: save-toast-float 1s ease both;
}
.save-toast-icon { color: var(--teal); }
@keyframes save-toast-float {
  0% { opacity: 0; transform: translateY(-6px); }
  16%, 84% { opacity: 1; transform: translateY(0); }
  100% { opacity: 0; transform: translateY(-3px); }
}
@media (prefers-reduced-motion: reduce) {
  .save-toast { animation: none; }
}
</style>
