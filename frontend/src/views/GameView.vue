<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { EngineActionChoice } from '../api/types'
import { useGameStore } from '../stores/game'
import NarrativeTurn from '../components/NarrativeTurn.vue'
import ActionPopover from '../components/ActionPopover.vue'
import NarrationRetryNotice from '../components/NarrationRetryNotice.vue'
import CreateGameFlow from '../components/CreateGameFlow.vue'
import StatusSidebar from '../components/StatusSidebar.vue'
import { isApBattleActive, isApHungry, parseApBattlePoints } from '../components/statusPresentation'
import SavesView from './SavesView.vue'

const route = useRoute(); const router = useRouter(); const store = useGameStore()
const showSaves = computed(() => route.query.phase === 'saves')
const gameId = computed(() => !showSaves.value && typeof route.params.gameId === 'string' ? route.params.gameId : '')
const answer = ref(''); const error = ref('')
const answerField = ref<HTMLInputElement | null>(null)
const currentWorld = computed(() => store.game?.world)
const battleActive = computed(() => store.game?.rulesetId === 'ap' && isApBattleActive(store.game.rulesetState))
const apExhausted = computed(() => store.game?.rulesetId === 'ap' && parseApBattlePoints(store.game.rulesetState)?.current === 0)
const hungryInBattle = computed(() => battleActive.value && isApHungry(store.game?.rulesetState ?? null))
const battleHint = computed(() => {
  if (hungryInBattle.value) return apExhausted.value
    ? '饥饿时无法恢复行动力。AP 已耗尽，可选择等待。'
    : '饥饿时无法通过战斗休息恢复行动力。'
  return apExhausted.value ? 'AP 已耗尽，可选择战斗休息。' : ''
})
const latestGmIndex = computed(() => store.conversation.reduce(
  (latest, message, index) => message.role === 'gm' ? index : latest, -1))
const otherChoices = computed(() => (store.game?.actionChoices ?? []).filter(choice => !choice.id.startsWith('accept_quest:')))
const pendingConfirmation = computed(() => store.pendingConfirmation?.confirmation)
const cancelChoice = computed(() => store.game?.actionChoices.find(choice => choice.id === pendingConfirmation.value?.cancelChoiceId))
const confirmationHeading = ref<HTMLElement | null>(null)

/** 在确认卡出现时将键盘焦点移到标题，以便先阅读交付明细。 */
function focusConfirmation() { confirmationHeading.value?.focus() }
watch(pendingConfirmation, focusConfirmation, { flush: 'post' })

/** 将候选行动填入输入框，供玩家编辑和发送。 */
/** @param label 候选行动的文本 */
function choose(label: string) { answer.value = label }

/** 执行引擎已确认的选项，并保留输入框里的草稿。
 * @param choice 当前游戏状态提供的执行选项
 */
async function execute(choice: EngineActionChoice) {
  try { await store.speak(choice.label, choice.id) } catch { /* store 会暴露用户可见错误 */ }
}

/** 发送当前输入，失败时恢复本次发送的原文。 */
async function send() {
  const text = answer.value
  const id = gameId.value
  if (!text.trim() || store.acting || store.pendingTurn || pendingConfirmation.value || apExhausted.value) return
  answer.value = ''
  try {
    if (await store.speak(text)) return
  } catch { /* store 会暴露用户可见错误 */ }
  await restoreAnswer(id, text)
}

/** 使用原回合标识查询中断的回复。 */
async function resumeTurn() {
  const pending = store.pendingTurn
  if (!pending || await store.resumeTurn()) return
  if (!pending.choiceId) await restoreAnswer(pending.gameId, pending.playerInput)
}

/** 回合确认失败后恢复原文并将焦点放回输入框。
 * @param id 回合所属游戏
 * @param text 玩家原始输入
 */
async function restoreAnswer(id: string, text: string) {
  if (gameId.value !== id || store.pendingTurn || answer.value !== '') return
  answer.value = text
  await nextTick()
  answerField.value?.focus()
}

watch(gameId, async (id, _, onCleanup) => {
  error.value = ''
  answer.value = ''
  if (!id || (!store.loading && store.game?.gameId === id)) return
  let active = true
  onCleanup(() => { active = false })
  try { await store.load(id) }
  catch (cause) {
    if (active) error.value = cause instanceof Error ? cause.message : '无法加载存档。'
  }
}, { immediate: true })
</script>

<template>
  <SavesView v-if="showSaves" />
  <CreateGameFlow v-else-if="!gameId" />

  <section v-else-if="error" class="page-content game-flow">
    <h1>无法加载存档</h1>
    <p class="form-error" role="alert">{{ error }}</p>
    <button class="secondary-button" type="button" @click="router.push({ name: 'game', query: { phase: 'saves' } })">
      返回存档列表
    </button>
  </section>

  <section v-else-if="store.game?.gameId === gameId" class="play-page">
    <div v-if="store.error || store.notice" class="message-bar" :class="{ error: store.error }" role="status">{{ store.error || store.notice }}</div>
    <div class="play-layout">
      <StatusSidebar :ruleset-state="store.game.rulesetState" :world="store.game.world" :ruleset-id="store.game.rulesetId"
        :action-choices="store.game.actionChoices" :acting="store.acting || !!store.pendingTurn" @execute="execute" />
      <main class="story-column">
        <div class="story-heading">
          <h2>GM 对话 <small v-if="battleActive && latestGmIndex < 0 && !store.acting" class="battle-label">战斗中</small></h2>
          <span class="revision-badge">第 {{ currentWorld?.day }} 天 · {{ currentWorld?.time || '未知时刻' }}</span>
        </div>
        <div class="conversation-log" aria-live="polite">
          <article v-for="(message, index) in store.conversation" :key="`${index}-${message.role}`" class="conversation-message" :class="message.role">
            <span>
              {{ message.role === 'player' ? '你' : message.role === 'system' ? '系统' : 'GM' }}
              <small v-if="battleActive && !store.acting && index === latestGmIndex" class="battle-label">战斗中</small>
            </span>
            <p>{{ message.text }}</p>
          </article>
          <article v-if="store.pendingTurn" class="conversation-message player">
            <span>你</span>
            <p>{{ store.pendingTurn.playerInput }}</p>
          </article>
          <div v-if="store.acting" class="conversation-message gm">
            <span>GM <small v-if="battleActive" class="battle-label">战斗中</small></span>
            <p class="processing-label">正在回应…</p>
          </div>
          <p v-if="!store.conversation.length && !store.acting" class="empty-timeline">还没有对话。</p>
        </div>
        <div v-if="!pendingConfirmation && (store.narration || apExhausted)" class="current-options">
          <NarrativeTurn :turn="store.narration && { ...store.narration, narration: '', options: apExhausted ? [] : store.narration.options }"
            :action-choices="[]" :acting="store.acting || !!store.pendingTurn" @choose="choose" />
          <p v-if="apExhausted" class="battle-rest-hint" role="status">{{ battleHint }}</p>
        </div>
        <NarrationRetryNotice :hint="store.retryHint" :message="store.turnError"
          :can-resume="!!store.pendingTurn && !store.acting" @resume="resumeTurn" />
        <section v-if="pendingConfirmation && store.pendingConfirmation" class="engine-confirmation" aria-labelledby="engine-confirmation-title">
          <h3 id="engine-confirmation-title" ref="confirmationHeading" tabindex="-1">{{ pendingConfirmation.title }}</h3>
          <dl>
            <div v-for="(detail, index) in pendingConfirmation.details" :key="index">
              <dt>{{ detail.label }}</dt>
              <dd>{{ detail.value }}</dd>
            </div>
          </dl>
          <p>请先确认或取消，再继续对话。</p>
          <div class="confirmation-actions">
            <button class="primary-button" type="button" :disabled="store.acting || !!store.pendingTurn"
              @click="execute(store.pendingConfirmation)">{{ store.pendingConfirmation.label }}</button>
            <button v-if="cancelChoice" class="secondary-button" type="button" :disabled="store.acting || !!store.pendingTurn"
              @click="execute(cancelChoice)">{{ cancelChoice.label }}</button>
          </div>
        </section>
        <div v-else class="free-input">
          <ActionPopover v-if="store.game.rulesetId" :choices="otherChoices"
            :acting="store.acting || !!store.pendingTurn" :hint="battleHint" @execute="execute" />
          <input ref="answerField" v-model="answer" placeholder="告诉 GM 你要做什么" :disabled="!!store.pendingTurn || apExhausted" @keyup.enter="send" />
          <button class="primary-button" type="button" :disabled="store.acting || !!store.pendingTurn || apExhausted || !answer.trim()" @click="send">发送</button>
          <button class="secondary-button" type="button" :disabled="store.saving" @click="store.save">保存游戏</button>
          <button class="quiet-button" type="button" @click="router.push('/')">退出</button>
        </div>
      </main>
    </div>
  </section>
  <p v-else class="loading-state" role="status">正在加载存档…</p>
</template>

<style scoped>
.battle-label { margin-left: 6px; padding: 1px 6px; border: 1px solid var(--accent); border-radius: 10px; color: var(--accent-strong); font: 11px/1.4 system-ui, sans-serif; vertical-align: middle; }
.battle-rest-hint { margin: 0 20px 12px; color: var(--muted); font-size: 13px; }
.free-input { flex-wrap: wrap; }
.free-input input { min-width: min(100%, 140px); }
.engine-confirmation { margin: 0; padding: 16px 20px; border-top: 1px solid var(--accent); background: var(--surface); }
.engine-confirmation h3 { margin: 0 0 10px; font-size: 15px; color: var(--accent-strong); }
.engine-confirmation dl { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin: 0; }
.engine-confirmation dl > div { padding: 8px 12px; border: 1px solid var(--line); border-radius: 6px; background: var(--surface-soft); }
.engine-confirmation dt, .engine-confirmation p { color: var(--muted); font-size: 13px; }
.engine-confirmation dd { margin: 2px 0 0; font-weight: 600; overflow-wrap: anywhere; }
.engine-confirmation .confirmation-actions { display: flex; flex-wrap: wrap; gap: 8px; }
</style>
