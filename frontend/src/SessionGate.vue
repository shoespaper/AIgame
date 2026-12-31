<script setup lang="ts">
import { onMounted, ref } from 'vue'
import App from './App.vue'
import AccountForm from './components/AccountForm.vue'
import { playerId, playerUsername, playerSession, watchSessionChanges } from './api/client'

const state = ref<'checking' | 'offline' | 'account' | 'ready'>('checking')
/** 只在登录确认后挂载游戏页面。 */
async function check() {
  state.value = 'checking'
  try {
    const current = await playerSession()
    if (typeof current.shared !== 'boolean' || typeof current.player !== 'string') throw new Error()
    playerId.value = current.player
    playerUsername.value = current.username
    state.value = current.shared && !current.player ? 'account' : 'ready'
    if (current.shared) {
      watchSessionChanges()
      window.addEventListener('pageshow', event => { if (event.persisted) window.location.reload() })
    }
  } catch { state.value = 'offline' }
}

onMounted(check)
</script>

<template>
  <App v-if="state === 'ready'" />
  <main v-else class="gate">
    <section>
      <strong>AIgame</strong>
      <p v-if="state === 'checking'" role="status">正在确认登录状态…</p>
      <template v-else-if="state === 'offline'">
        <p role="alert">暂时无法连接游戏服务。</p>
        <button class="primary-button" @click="check">重新连接</button>
      </template>
      <AccountForm v-else initial="login" />
    </section>
  </main>
</template>

<style scoped>
.gate { min-height: 100dvh; display: grid; place-items: center; padding: 18px; background: radial-gradient(ellipse at top, #203b3c, var(--canvas) 70%); }
section { width: min(100%, 430px); min-width: 0; padding: clamp(18px,5vw,32px); background: var(--surface); border: 1px solid var(--line); border-radius: 12px; }
strong { color: var(--accent-strong); letter-spacing: .08em; }
</style>
