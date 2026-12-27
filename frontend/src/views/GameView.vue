<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError, libraryImageUrl } from '../api/client'
import type { EngineActionChoice, HistoryTurn, SceneAsset, ScenePeriod } from '../api/types'
import { useGameStore } from '../stores/game'
import { useDisplaySettings } from '../stores/displaySettings'
import { useNarrationPlayback } from '../components/useNarrationPlayback'
import BattleStage from '../components/BattleStage.vue'
import type { BattlePlayback } from '../components/statusPresentation'
import ActionPopover from '../components/ActionPopover.vue'
import ExchangeConfirmation from '../components/ExchangeConfirmation.vue'
import { exchangeReceipt } from '../components/exchangePresentation'
import NarrationRetryNotice from '../components/NarrationRetryNotice.vue'
import CreateGameFlow from '../components/CreateGameFlow.vue'
import GmDialog from '../components/GmDialog.vue'
import LogExportButton from '../components/LogExportButton.vue'
import StatusSidebar from '../components/StatusSidebar.vue'
import SceneBackgroundPanel from '../components/SceneBackgroundPanel.vue'
import SceneArtwork from '../components/SceneArtwork.vue'
import { isApDefeated, parseApBattle, parseApBattlePoints, parseInventory, parseQuests } from '../components/statusPresentation'
import SavesView from './SavesView.vue'

const route = useRoute(); const router = useRouter(); const store = useGameStore()
const display = useDisplaySettings()
const showSaves = computed(() => route.query.phase === 'saves')
const gameId = computed(() => !showSaves.value && typeof route.params.gameId === 'string' ? route.params.gameId : '')
const answer = ref(''); const error = ref('')
const gm = ref<InstanceType<typeof GmDialog> | null>(null)
const gmWriting = ref(false)
const answerField = ref<HTMLInputElement | null>(null)
const currentWorld = computed(() => store.game?.world)
const sceneKey = computed(() => [currentWorld.value?.currentRegion, currentWorld.value?.location].join(' / '))
const background = ref<SceneAsset | null>(null)
const backgroundLibrary = ref('')
const backgroundPeriod = ref<ScenePeriod>('DAY')
const compactLayout = window.matchMedia('(max-width: 1000px)')
const showStatus = ref(!compactLayout.matches)
const showBackground = ref(!compactLayout.matches)
const showHistory = ref(false)
const battleHistoryToggle = ref<HTMLButtonElement | null>(null)
const historyToggle = ref<HTMLButtonElement | null>(null)
const historyClose = ref<HTMLButtonElement | null>(null)
const historyLog = ref<HTMLElement | null>(null)
const rewindDialog = ref<HTMLDialogElement | null>(null)
const rewindCancel = ref<HTMLButtonElement | null>(null)
const rewindError = ref('')
const rewindTarget = ref<{ turn: HistoryTurn; number: number; last: number; revision: number; trigger: HTMLButtonElement } | null>(null)
const page = ref(0)
const readingPane = ref<HTMLElement | null>(null)
const pages = computed(() => paragraphs(store.narration?.narration ?? ''))
const hasNext = computed(() => page.value + 1 < pages.value.length)
const playback = shallowRef<BattlePlayback | null>(null)
const turnBusy = computed(() => !!playback.value || gmWriting.value || store.acting || !!store.pendingTurn || store.rewinding)
const { solid, fading, playing, finish } = useNarrationPlayback(
  () => ({ text: pages.value[page.value] ?? '', receiptOnly: !!store.narration?.receiptOnly }),
  () => turnBusy.value || showHistory.value || store.game?.gameId !== gameId.value,
  followText,
)
const canAdvance = computed(() => !turnBusy.value && (playing.value || hasNext.value))
const prompt = computed(() => playback.value ? '正在播放战斗结果…' : store.acting ? '正在回应…' : store.pendingTurn ? '正在等待本轮确认。'
  : !pages.value[page.value] ? '告诉 GM 你想做什么。' : '')
const battle = computed(() => playback.value?.before ??
  (store.game?.rulesetId === 'ap' ? parseApBattle(store.game.rulesetState) : null))

// 同步捕获提交回执，此时请求仍在途。最终描写和重连回执不会再次跨过原修订号。
watch(() => store.game, (next, previous) => {
  const request = store.pendingTurn
  if (!next || !previous || next.gameId !== previous.gameId || store.loading) { playback.value = null; return }
  if (!request?.choiceId || request.gameId !== next.gameId || next.gameId !== gameId.value ||
      next.rulesetId !== 'ap' || previous.revision !== request.expectedRevision ||
      next.revision <= previous.revision || showHistory.value || store.rewinding ||
      window.matchMedia('(prefers-reduced-motion: reduce)').matches) return
  const before = parseApBattle(previous.rulesetState)
  if (!before) return
  const after = parseApBattle(next.rulesetState, true)
  if (after?.feedback.length && after.lastAction === before.logSize) {
    playback.value = { id: request.id, before, after }
  }
}, { flush: 'sync' })

/** 仅结束当前序列，避免旧战场异步回调清除新回合。
 * @param id 已结束的请求标识
 */
function finishBattlePlayback(id: string) {
  if (playback.value?.id === id) playback.value = null
}
const battlePoints = computed(() => store.game?.rulesetId === 'ap' ? parseApBattlePoints(store.game.rulesetState) : null)
const defeated = computed(() => store.game?.rulesetId === 'ap' && isApDefeated(store.game.rulesetState))
const battleHint = computed(() => defeated.value ? '本场战败，未获得胜利奖励。可查看历史记录。'
  : battlePoints.value?.current === 0
  ? store.game?.actionChoices.find(choice => choice.id === 'retreat')?.presentation?.unavailableReason ?? ''
  : '')
/** 按实例标识补充行动菜单文案，提交时保留服务端原始选项。 */
const actionLabels = computed(() => {
  const labels = new Map<string, string>()
  const game = store.game
  if (game?.rulesetId !== 'ap') return labels
  for (const quest of parseQuests(game.rulesetState)) {
    const accept = quest.advance ? '接取并领取预付' : '接取'
    labels.set(`accept_quest:${quest.id}`, [
      `${accept}「${quest.title}」`, quest.giverName, quest.region, quest.advance,
    ].filter(Boolean).join(' · '))
  }
  for (const item of parseInventory(game.rulesetState)) {
    labels.set(`equip_item:${item.id}`, [`装备「${item.name}」`, item.typeLabel, item.damage, item.effectHint].filter(Boolean).join(' · '))
    labels.set(`use_item:${item.id}`, [`使用一份「${item.name}」`, item.effectHint, `持有 ×${item.count}`].filter(Boolean).join(' · '))
  }
  return labels
})
const exchangeCard = ref<InstanceType<typeof ExchangeConfirmation> | null>(null)
const pendingConfirmation = computed(() => store.pendingConfirmation?.confirmation)
const settledExchange = computed(() => pendingConfirmation.value ? null : exchangeReceipt(store.narration?.confirmedEvents))
const cancelChoice = computed(() => store.game?.actionChoices.find(choice => choice.id === pendingConfirmation.value?.cancelChoiceId))
const confirmationHeading = ref<HTMLElement | null>(null)

/** 分成自然段，较长的段落按句界拆分，同时保留完整正文供历史记录读取。
 * @param text 经过确认的完整叙事正文或系统回执
 */
function paragraphs(text: string): string[] {
  return text.replace(/\r\n/g, '\n').split(/\n[ \t]*\n+/).map(block => block.trim()).filter(Boolean).flatMap(block => {
    if (block.length <= 200) return [block]
    const result: string[] = []
    let paragraph = ''
    for (const sentence of block.split(/(?<=[。！？!?])/u).filter(Boolean)) {
      if (paragraph && paragraph.length + sentence.length > 200) {
        result.push(paragraph.trim())
        paragraph = ''
      }
      paragraph += sentence
    }
    if (paragraph.trim()) result.push(paragraph.trim())
    return result
  })
}

/** 先显示完整段落，再次点击才翻段。选中文字时保留当前阅读位置。 */
function advance() {
  if (!canAdvance.value || window.getSelection()?.toString()) return
  if (playing.value) return finish()
  page.value++
}
watch(() => store.narration, () => {
  page.value = 0
})
/** 渲染前仍在底部时才跟随新文字，手动上滑时保留阅读位置。 */
async function followText() {
  const pane = readingPane.value
  if (!pane || pane.scrollHeight - pane.scrollTop - pane.clientHeight > 2) return
  await nextTick()
  pane.scrollTop = pane.scrollHeight
}
watch([() => store.narration, page], () => {
  if (readingPane.value) readingPane.value.scrollTop = 0
}, { flush: 'post' })

/** 在窄屏上收起两侧面板，在宽屏上恢复并排布局。 */
function resetSidebars() {
  showStatus.value = !compactLayout.matches
  showBackground.value = !compactLayout.matches && !battle.value
}
watch(() => !!battle.value, active => {
  if (active) showBackground.value = false
})
onMounted(() => {
  resetSidebars()
  compactLayout.addEventListener('change', resetSidebars)
})
onBeforeUnmount(() => compactLayout.removeEventListener('change', resetSidebars))

/** 切换侧栏，窄屏上同时只显示一个覆盖面板。
 * @param side 要切换的侧栏，status 为状态栏，background 为背景面板
 */
function toggleSidebar(side: 'status' | 'background') {
  const panel = side === 'status' ? showStatus : showBackground
  const otherPanel = side === 'status' ? showBackground : showStatus
  panel.value = !panel.value
  if (panel.value && compactLayout.matches) otherPanel.value = false
}

/** 在场景中打开历史记录，并定位到最近的消息。 */
async function openHistory() {
  showHistory.value = true
  await nextTick()
  if (!showHistory.value) return
  const log = historyLog.value
  if (log) log.scrollTop = log.scrollHeight
  historyClose.value?.focus({ preventScroll: true })
}

/** 关闭历史浮层，恢复正文并将焦点交回历史按钮。 */
function closeHistory() {
  if (!showHistory.value) return
  showHistory.value = false
  void nextTick(() => (battleHistoryToggle.value ?? historyToggle.value)?.focus({ preventScroll: true }))
}

/** 更新当前场景背景与显示时段。
 * @param asset 服务端匹配的素材，缺图时为空
 * @param period 当前剧情对应的画面时段
 * @param libraryId 原图所属素材库，清空背景时为空字符串
 */
function showSceneArt(asset: SceneAsset | null, period: ScenePeriod, libraryId: string) {
  backgroundLibrary.value = libraryId
  background.value = asset
  backgroundPeriod.value = period
}

/** 区分开战前的文字和已在战斗中的操作；服务端会核对行动前快照。
 * @param turn 已归档的玩家行动及其确认事件
 */
function rewindKind(turn: HistoryTurn) {
  const events = turn.confirmedEvents.filter(event => event.source === 'ap' && event.type.startsWith('battle_'))
  if (events.some(event => event.type === 'battle_started')) return turn.editable ? 'encounter' : null
  if (events.length) return 'battle'
  return turn.editable ? 'text' : null
}

/** 说明回溯后的界面与操作方式。
 * @param turn 目标历史回合
 */
function rewindTitle(turn: HistoryTurn) {
  switch (rewindKind(turn)) {
    case 'battle': return '重选战斗行动'
    case 'encounter': return '回到开战前'
    default: return '回填原文'
  }
}

/** 展示即将回溯的区间和玩家原文，默认聚焦取消。
 * @param turn 目标回合的权威归档
 * @param number 目标回合的展示编号，从 1 开始
 * @param event 触发回溯按钮的点击事件
 */
async function openRewind(turn: HistoryTurn, number: number, event: MouseEvent) {
  const trigger = event.currentTarget
  if (!store.game || turnBusy.value || store.saving || !(trigger instanceof HTMLButtonElement)) return
  rewindError.value = ''
  rewindTarget.value = { turn, number, last: store.turns.length, revision: store.game.revision, trigger }
  await nextTick()
  if (!rewindTarget.value || !rewindDialog.value) return
  rewindDialog.value.showModal()
  rewindCancel.value?.focus()
}

/** 关闭回溯弹窗，按需将焦点交回目标按钮。
 * @param restoreFocus 取消时恢复触发按钮的焦点
 */
function closeRewind(restoreFocus: boolean) {
  const trigger = rewindTarget.value?.trigger
  rewindDialog.value?.close()
  rewindTarget.value = null
  if (!restoreFocus) return
  const focus = trigger?.isConnected ? trigger : historyClose.value
  focus?.focus({ preventScroll: true })
}

/** 在回溯尚未提交时取消确认。 */
function cancelRewind() {
  if (!store.rewinding) closeRewind(true)
}

/** 确认回溯，按服务端返回的状态更新场景并回填原文。 */
async function confirmRewind() {
  const target = rewindTarget.value
  const id = gameId.value
  if (!target || store.rewinding) return
  rewindError.value = ''
  try {
    const original = await store.rewind(target.turn.id, target.revision)
    if (original === undefined || id !== gameId.value) return
    closeRewind(false)
    closeHistory()
    page.value = 0
    if (battle.value) {
      answer.value = ''
      await nextTick()
      document.querySelector<HTMLElement>('.novel-stage .arena')?.focus()
      return
    }
    answer.value = original
    await nextTick()
    answerField.value?.focus()
    answerField.value?.setSelectionRange(original.length, original.length)
  } catch (cause) {
    if (id !== gameId.value) return
    const message = cause instanceof Error ? cause.message : '回溯失败，请重试。'
    if (cause instanceof ApiError && (cause.code === 'REVISION_MISMATCH' || cause.code === 'REWIND_UNAVAILABLE')) {
      closeRewind(true)
      store.error = message
    } else {
      rewindError.value = message
    }
  }
}

/** 在确认卡出现时将键盘焦点移到标题，以便先阅读交付明细。 */
function focusConfirmation() { if (exchangeCard.value) exchangeCard.value.focus(); else confirmationHeading.value?.focus() }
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
  if (battle.value || !text.trim() || turnBusy.value || defeated.value || pendingConfirmation.value) return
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
  playback.value = null
  error.value = ''
  answer.value = ''
  background.value = null
  page.value = 0
  showHistory.value = false
  closeRewind(false)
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

  <section v-else-if="store.game?.gameId === gameId" class="visual-novel">
    <div class="novel-layout" :class="{ 'has-status': showStatus, 'has-background-settings': showBackground }">
      <nav class="side-rail left-rail" aria-label="游戏工具">
        <button class="rail-button" type="button" :aria-expanded="showStatus"
          aria-controls="game-status" :aria-label="showStatus ? '折叠状态栏' : '展开状态栏'"
          :title="showStatus ? '折叠状态栏' : '展开状态栏'" @click="toggleSidebar('status')">
          <span class="panel-icon" aria-hidden="true"></span>
        </button>
        <div class="rail-commands">
          <LogExportButton class="rail-button" :game-id="store.game.gameId" :turn-id="store.pendingTurn?.id || store.lastSubmittedTurnId" />
          <button class="rail-button" type="button" :disabled="store.saving || store.rewinding" @click="store.save">保存</button>
          <button class="rail-button" type="button" @click="router.push('/')">退出</button>
        </div>
      </nav>
      <StatusSidebar v-show="showStatus" id="game-status" class="status-panel-slot" aria-label="游戏状态"
        :ruleset-state="store.game.rulesetState" :world="store.game.world" :ruleset-id="store.game.rulesetId"
        :action-choices="store.game.actionChoices" />
      <div class="novel-main">
        <section class="novel-stage" :class="{ fighting: battle }" aria-label="当前场景">
          <SceneArtwork v-if="background" class="stage-image" :src="libraryImageUrl(backgroundLibrary, background.id)"
            :period="backgroundPeriod" :sky-mask="background.skyMask" alt="" />
          <BattleStage :inert="showHistory" :battle="battle" :choices="store.game.actionChoices"
            :playback="playback" :events="store.narration?.confirmedEvents" @finished="finishBattlePlayback"
            :female="store.game.character?.gender === '女'" :busy="turnBusy" :revision="store.game.revision" @execute="execute">
            <template #tools>
              <button ref="battleHistoryToggle" type="button" :aria-expanded="showHistory" aria-controls="game-history"
                @click="openHistory">历史记录</button>
              <button type="button" aria-haspopup="dialog" aria-controls="gm-dialog" @click="gm?.open()">
                询问 GM<span v-if="gm?.pending" aria-label="有未处理内容">·</span>
              </button>
            </template>
            <article class="novel-narration" :class="{ 'can-advance': canAdvance }" :inert="showHistory"
              :style="{ '--gm-alpha': 1 - display.gmTransparency / 100 }" @click="advance">
              <div class="narration-heading">
                <div>
                  <strong>{{ !turnBusy && store.narration?.receiptOnly ? '系统' : 'GM' }}</strong>
                  <button v-if="gm?.revised(store.turns.at(-1)?.id) && !store.narration?.needsInput" type="button"
                    class="quiet-button gm-link" @click.stop="gm.openRecords()">已修订 · 查看原文</button>
                  <small v-if="battle" class="battle-label">战斗中</small>
                </div>
                <span v-if="!turnBusy && pages.length > 1">第 {{ page + 1 }} / {{ pages.length }} 段</span>
              </div>
              <div class="narration-body" :style="{ fontSize: display.narrationFontSize + 'px' }">
                <!-- 以完整正文预留高度，并让读屏一次播报整段。 -->
                <div class="narration-measure" aria-live="polite" aria-atomic="true">{{ prompt || pages[page] }}</div>
                <div ref="readingPane" class="narration-text" tabindex="0"
                  @keydown.enter.prevent="advance" @keydown.space.prevent="advance">
                  <span v-if="prompt" aria-hidden="true">{{ prompt }}</span>
                  <span v-else aria-hidden="true">{{ solid }}<span v-for="glyph in fading" :key="glyph.offset"
                    :style="{ opacity: glyph.opacity }">{{ glyph.text }}</span></span>
                </div>
              </div>
              <button v-if="canAdvance" class="quiet-button advance-button" type="button" @click.stop="advance">
                {{ playing ? '显示本段全文' : '点击继续 ▾' }}
              </button>
            </article>
          </BattleStage>
          <section v-show="showHistory" id="game-history" class="history-layer"
            aria-labelledby="history-title" @keydown.esc.stop="closeHistory">
            <header>
              <h2 id="history-title">历史记录</h2>
              <button ref="historyClose" class="quiet-button history-button" type="button" @click="closeHistory">关闭</button>
            </header>
            <div ref="historyLog" class="history-log" tabindex="0" aria-label="历史消息">
              <article v-if="store.opening" class="history-entry">
                <strong>{{ store.opening.receiptOnly ? '系统' : 'GM' }}</strong>
                <small class="history-turn-label">开场</small>
                <p>{{ store.opening.narration }}</p>
                <button type="button" class="quiet-button gm-link" @click="gm?.open(null)">就这段询问</button>
              </article>
              <div v-for="(turn, index) in store.turns" :key="turn.id" class="history-group">
                <article class="history-entry player">
                  <div class="history-input">
                    <strong>你</strong><small class="history-turn-label">第 {{ index + 1 }} 回合</small>
                    <p>{{ turn.text }}</p>
                  </div>
                  <button v-if="rewindKind(turn)" class="quiet-button rewind-button" type="button"
                    :aria-label="`第 ${index + 1} 回合，${rewindTitle(turn)}`" :title="rewindTitle(turn)"
                    aria-haspopup="dialog" aria-controls="rewind-dialog" :disabled="turnBusy || store.saving"
                    @click="openRewind(turn, index + 1, $event)"><span aria-hidden="true">↶</span> {{ rewindTitle(turn) }}</button>
                </article>
                <article class="history-entry">
                  <strong>{{ turn.display.receiptOnly ? '系统' : 'GM' }}</strong>
                  <p>{{ turn.display.narration }}</p>
                  <button type="button" class="quiet-button gm-link" @click="gm?.open(turn.id)">就这段询问</button>
                  <button v-if="gm?.revised(turn.id)" type="button" class="quiet-button gm-link" @click="gm.openRecords()">已修订 · 查看原文</button>
                </article>
              </div>
              <p v-if="!store.opening && !store.turns.length">还没有历史记录。</p>
            </div>
            <footer v-if="store.turns.length || store.opening" class="history-footer">
              {{ store.turns.length ? `历史记录截至第 ${store.turns.length} 回合` : '历史记录截至开场' }}
            </footer>
          </section>
        </section>
        <div v-if="store.error || store.notice" class="message-bar" :class="{ error: store.error }" role="status">{{ store.error || store.notice }}</div>
        <NarrationRetryNotice :hint="store.retryHint" :message="store.turnError"
          :can-resume="!!store.pendingTurn && !store.acting" @resume="resumeTurn" />
        <ExchangeConfirmation v-if="pendingConfirmation?.exchange && store.pendingConfirmation" ref="exchangeCard"
          :exchange="pendingConfirmation.exchange" :busy="turnBusy" :can-cancel="!!cancelChoice"
          @confirm="execute(store.pendingConfirmation!)" @cancel="cancelChoice && execute(cancelChoice)" />
        <ExchangeConfirmation v-else-if="settledExchange" :exchange="settledExchange.exchange" :phase="settledExchange.phase" />
        <section v-else-if="pendingConfirmation && store.pendingConfirmation" class="engine-confirmation" aria-labelledby="engine-confirmation-title">
          <h3 id="engine-confirmation-title" ref="confirmationHeading" tabindex="-1">{{ pendingConfirmation.title }}</h3>
          <dl>
            <div v-for="(detail, index) in pendingConfirmation.details" :key="index">
              <dt>{{ detail.label }}</dt>
              <dd>{{ detail.value }}</dd>
            </div>
          </dl>
          <p>请先确认或取消，再继续对话。</p>
          <div class="confirmation-actions">
            <button class="primary-button" type="button" :disabled="turnBusy"
              @click="execute(store.pendingConfirmation)">{{ store.pendingConfirmation.label }}</button>
            <button v-if="cancelChoice" class="secondary-button" type="button" :disabled="turnBusy"
              @click="execute(cancelChoice)">{{ cancelChoice.label }}</button>
          </div>
        </section>
        <div v-if="!battle" class="novel-controls">
          <div v-if="!defeated && !pendingConfirmation && store.narration?.options.length" class="novel-options">
            <span>候选行动</span>
            <button v-for="(option, index) in store.narration.options" :key="index" class="secondary-button compact-control" type="button"
              :disabled="hasNext || turnBusy" :title="hasNext ? '读完本轮后可填写' : '填入输入框'" @click="choose(option)">{{ option }}</button>
          </div>
          <form class="novel-input" @submit.prevent="send">
            <div class="novel-input-tools">
              <ActionPopover v-if="!defeated && !pendingConfirmation && store.game.rulesetId" :choices="store.game.actionChoices" :labels="actionLabels"
                :acting="turnBusy" :hint="battleHint" @execute="execute" />
              <button ref="historyToggle" class="quiet-button history-button compact-control" type="button"
                :aria-expanded="showHistory" aria-controls="game-history"
                @click="showHistory ? closeHistory() : openHistory()" @keydown.esc="closeHistory">历史记录</button>
            </div>
            <template v-if="!pendingConfirmation">
              <input ref="answerField" v-model="answer" class="compact-control"
                aria-label="告诉 GM 你要做什么" placeholder="告诉 GM 你要做什么"
                :disabled="turnBusy || defeated" />
              <button class="primary-button compact-control" type="submit" :disabled="turnBusy || defeated || !answer.trim()">发送</button>
            </template>
            <button type="button" aria-haspopup="dialog" aria-controls="gm-dialog" class="secondary-button compact-control ask-gm"
              @click="gm?.open()">
              <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round" aria-hidden="true">
                <path d="M7 18H5a3 3 0 0 1-3-3V6a3 3 0 0 1 3-3h14a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3h-6l-6 4zM7 9h10M7 13h5"/>
              </svg>询问 GM<span v-if="gm?.pending" aria-label="有未处理内容">·</span>
            </button>
          </form>
        </div>
        <p v-if="battleHint" class="battle-rest-hint" role="status">{{ battleHint }}</p>
      </div>
      <nav class="side-rail right-rail" aria-label="背景工具">
        <button class="rail-button" type="button" :aria-expanded="showBackground" aria-controls="game-background"
          :aria-label="showBackground ? '折叠背景面板' : '展开背景面板'"
          :title="showBackground ? '折叠背景面板' : '展开背景面板'" @click="toggleSidebar('background')">
          <span class="panel-icon right" aria-hidden="true"></span>
        </button>
      </nav>
      <SceneBackgroundPanel v-show="showBackground" id="game-background" class="background-panel-slot"
        :key="gameId" :game-id="gameId" :location="sceneKey"
        :revision="store.game.revision" :turn-count="store.turns.length"
        @background="showSceneArt" />
    </div>
    <GmDialog :key="gameId" ref="gm" :game-id="gameId" :excerpt="pages[page] ?? ''" :busy="turnBusy || store.saving"
      @writing="gmWriting = $event" />
    <dialog id="rewind-dialog" ref="rewindDialog" class="rewind-dialog" aria-labelledby="rewind-title"
      aria-describedby="rewind-summary" @cancel.prevent="cancelRewind">
      <template v-if="rewindTarget">
        <h2 id="rewind-title"><span aria-hidden="true">↶</span>第 {{ rewindTarget.number }} 回合 · {{ rewindTitle(rewindTarget.turn) }}？</h2>
        <div id="rewind-summary">
          <p>确认后，<strong>{{ rewindTarget.last === rewindTarget.number ? `第 ${rewindTarget.number} 回合` :
            `第 ${rewindTarget.number} 至第 ${rewindTarget.last} 回合` }}</strong>的行动、叙事和进度将被清除，无法恢复。</p>
          <p v-if="rewindKind(rewindTarget.turn) === 'battle'">恢复这次行动前的战场、生命、行动点和物品，重新选择行动。</p>
          <p v-else-if="rewindKind(rewindTarget.turn) === 'encounter'">将退出本场战斗，回到遭遇前的文字界面。要保留战场，请取消并选择「重选战斗行动」。</p>
          <p v-else>人物、任务和地点等会回到当时的状态，生图素材会保留。</p>
        </div>
        <figure class="rewind-quote">
          <figcaption>{{ rewindKind(rewindTarget.turn) === 'battle' ? '将撤销的战斗行动' : '将回填到输入框的原文' }}</figcaption>
          <blockquote>{{ rewindTarget.turn.text }}</blockquote>
        </figure>
        <p v-if="answer.trim()" class="rewind-warning">未发送的草稿会被清除。</p>
        <p v-if="rewindError" class="rewind-warning" role="alert">{{ rewindError }}</p>
        <div class="rewind-actions">
          <button ref="rewindCancel" type="button" class="secondary-button" :disabled="store.rewinding" @click="cancelRewind">取消</button>
          <button type="button" class="primary-button rewind-confirm" :disabled="store.rewinding" @click="confirmRewind">
            {{ store.rewinding ? '正在回溯…' : '确认回溯' }}
          </button>
        </div>
      </template>
    </dialog>
  </section>
  <p v-else class="loading-state" role="status">正在加载存档…</p>
</template>

<style scoped>
.battle-label { margin-left: 6px; padding: 1px 6px; border: 1px solid var(--accent); border-radius: 10px; color: var(--accent-strong); font: 11px/1.4 system-ui, sans-serif; vertical-align: middle; }
.battle-rest-hint { margin: 0; color: var(--muted); font-size: 13px; }
.novel-stage.fighting { flex-direction: column; align-items: stretch; justify-content: space-between; padding: 8px; gap: 8px; }
.fighting .novel-narration { min-height: 96px; padding: 10px 3%; border: 0; border-block: 1px solid #d7bb824f; border-radius: 0; color: #f4efde; }
.fighting .narration-heading strong { color: #f5d797; letter-spacing: 2px; }
.fighting .narration-heading { padding-right: 106px; font-size: 13px; flex-wrap: wrap; gap: 4px; }
.fighting .advance-button { top: 4px; right: 8px; bottom: auto; }
.fighting .narration-body { margin: 6px 0 0; }
.fighting .narration-measure { max-height: clamp(84px, 15dvh, 155px); }
.visual-novel { --compact-control-height: 28px; display: flex; flex: 1 0 auto; flex-direction: column; }
.novel-layout {
  --rail-width: 44px;
  --status-width: 0px;
  --background-width: 0px;
  position: relative;
  isolation: isolate;
  display: grid;
  flex: 1 0 auto;
  grid-template-columns: var(--rail-width) var(--status-width) minmax(0, 1fr) var(--background-width) var(--rail-width);
}
.novel-layout.has-status { --status-width: clamp(215px, 19vw, 250px); }
.novel-layout.has-background-settings { --background-width: clamp(250px, 22vw, 290px); }
.side-rail {
  display: flex; flex-direction: column; align-items: center; gap: 9px;
  padding: 5px 0; background: #171b27; border: 1px solid var(--line); border-radius: 8px;
}
.left-rail { grid-area: 1 / 1; }
.right-rail { grid-area: 1 / 5; }
.side-rail :deep(.rail-button) {
  display: grid; place-items: center; width: 32px; min-height: 32px; padding: 0;
  color: var(--muted); background: transparent; border: 1px solid transparent; border-radius: 6px; font-size: 11px;
}
.side-rail :deep(.rail-button:hover:not(:disabled)), .rail-button[aria-expanded="true"] {
  color: var(--accent-strong); background: var(--surface-raised); border-color: var(--line);
}
.rail-commands { display: grid; gap: 4px; border-top: 1px solid var(--line); padding-top: 6px; }
.panel-icon {
  display: block; width: 17px; height: 13px; position: relative; border: 1px solid currentColor; border-radius: 3px;
}
.panel-icon::before {
  content: ''; position: absolute; inset: 0 auto 0 0; width: 5px; border-right: 1px solid currentColor;
}
.panel-icon.right::before { inset: 0 0 0 auto; border-right: 0; border-left: 1px solid currentColor; }
.rail-button[aria-expanded="true"] .panel-icon::before { background: currentColor; opacity: .7; }
.status-panel-slot { grid-area: 1 / 2; }
.background-panel-slot { grid-area: 1 / 4; }
.status-panel-slot, .background-panel-slot {
  min-width: 0; align-self: stretch; max-height: none; overflow: auto; overflow-wrap: anywhere;
  /* 两侧栏随中央布局定高，内容过多时在栏内滚动。 */
  contain: size;
}
.novel-main { grid-area: 1 / 3; min-width: 0; display: flex; flex-direction: column; gap: 10px; padding-inline: 10px; }
.novel-main .message-bar { margin: 0; overflow-wrap: anywhere; }
.novel-stage {
  position: relative; isolation: isolate; display: flex; flex: 1 0 auto; align-items: end; justify-content: center;
  min-height: 300px; padding: clamp(10px, 2vw, 22px); border-radius: 0 0 14px 14px; overflow: hidden;
  border: 1px solid #3e465b; border-top: 0;
  background: radial-gradient(ellipse at 54% 35%, #313c56 0%, #1b2335 52%, #141926 100%);
}
.novel-stage > .stage-image { position: absolute; z-index: -2; inset: 0; }
.novel-stage::after { content: ''; position: absolute; inset: 0; z-index: -1; background: linear-gradient(0deg, #101521bc, transparent 65%); pointer-events: none; }
.novel-narration { position: relative; width: 100%; min-width: 0; min-height: 142px; padding: 13px 16px calc(13px + var(--compact-control-height)); background: rgb(18 23 37 / var(--gm-alpha, .95)); border: 1px solid #767689; border-left: 3px solid var(--accent); border-radius: 9px; }
.novel-narration.can-advance { cursor: pointer; }
.arena[inert], .novel-narration[inert] { visibility: hidden; }
.narration-heading { display: flex; align-items: center; justify-content: space-between; gap: 12px; color: var(--accent-strong); }
.narration-heading span { color: #cdd1dd; font-size: 12px; }
.narration-body { position: relative; margin: 8px 0; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.65; }
.narration-measure { max-height: clamp(110px, 30dvh, 230px); overflow: hidden; opacity: 0; pointer-events: none; user-select: none; }
.narration-text { position: absolute; inset: 0; overflow: auto; }
.advance-button { position: absolute; inset-inline-end: 16px; inset-block-end: 13px; color: var(--accent-strong); white-space: nowrap; }
.novel-controls { display: grid; gap: 8px; padding: 10px 14px; border: 1px solid #363b4c; border-radius: 11px; background: #171b27; }
.novel-input, .novel-input-tools, .novel-options, .history-layer header { display: flex; align-items: center; gap: 9px; }
.novel-options { flex-wrap: wrap; min-width: 0; }
.novel-options > span { color: var(--muted); font-size: 13px; }
.advance-button, .novel-controls :deep(.compact-control) {
  min-height: var(--compact-control-height); padding: 0 8px; font-size: 11px; line-height: 1.3;
}
.novel-options .compact-control { min-width: 0; overflow-wrap: anywhere; }
.novel-input { flex-wrap: wrap; }
.ask-gm { display: inline-flex; align-items: center; gap: 6px; color: var(--accent-strong); border-color: #82734e; white-space: nowrap; }
.gm-link { color: var(--accent-strong); font-size: 12px; margin-left: 8px; }
.novel-input input { min-width: 0; width: auto; flex: 1 1 120px; }
.history-button { min-height: 28px; padding: 3px 7px; border-color: transparent; font-size: 11px; white-space: nowrap; }
.history-layer {
  position: absolute; inset: 0; z-index: 1; display: grid;
  grid-template-rows: auto minmax(0, 1fr) auto; background: #101622c7; backdrop-filter: blur(2px);
}
.history-layer header { justify-content: space-between; padding: 9px clamp(12px, 3vw, 30px); border-bottom: 1px solid #c0c7db38; }
.history-layer h2 { margin: 0; font-size: 13px; font-weight: 650; }
.history-log { overflow-y: auto; padding: 0 clamp(12px, 3vw, 30px) 10px; font-size: 13px; }
.history-entry { padding: 10px 0; border-bottom: 1px solid #c0c7db38; }
.history-entry strong { color: var(--accent-strong); font-size: 12px; }
.history-entry.player {
  display: flex; align-items: start; justify-content: space-between; gap: 9px;
  margin-top: 9px; padding: 7px 9px; border: 1px solid #405653; border-radius: 7px; background: #1a2b2c;
}
.history-entry.player strong { color: var(--teal); }
.history-turn-label { margin-left: 8px; color: var(--muted); font-size: 11px; }
.history-entry p { margin: 3px 0 0; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.65; }
.history-input { min-width: 0; }
.rewind-button { flex: 0 0 auto; padding-inline: 8px; font-size: 12px; min-height: 34px; line-height: 1.4; color: var(--accent-strong); }
.rewind-button:focus-visible { outline: 2px solid var(--accent-strong); outline-offset: 2px; }
.history-footer { padding: 7px clamp(12px, 3vw, 30px); border-top: 1px solid var(--line); color: var(--muted); font-size: 12px; }
.rewind-dialog {
  width: min(470px, calc(100% - 24px)); max-height: calc(100dvh - 24px); padding: clamp(15px, 4vw, 23px);
  border: 1px solid #736052; border-radius: 12px; background: #192427; color: var(--text);
  box-shadow: 0 24px 76px #000b;
}
.rewind-dialog::backdrop { background: #080e12bc; backdrop-filter: blur(3px); }
.rewind-dialog h2 { display: flex; align-items: center; gap: 10px; font-size: clamp(18px, 4vw, 23px); }
.rewind-dialog h2 span { padding: 5px 8px; color: var(--danger); border: 1px solid #775247; border-radius: 6px; font: 24px/1 system-ui; }
.rewind-dialog p { margin: 0 0 6px; line-height: 1.55; }
.rewind-dialog strong, .rewind-warning { color: #f2b5a5; }
.rewind-quote { margin: 12px 0; padding: 9px 12px; border-left: 2px solid var(--teal); border-radius: 0 5px 5px 0; background: #111d21; }
.rewind-quote figcaption { color: var(--teal); font-size: 12px; }
.rewind-quote blockquote { margin: 4px 0 0; max-height: 124px; overflow: auto; white-space: pre-wrap; overflow-wrap: anywhere; }
.rewind-actions { display: flex; flex-wrap: wrap; justify-content: end; gap: 8px; margin-top: 12px; }
.rewind-dialog button:focus-visible { outline: 2px solid var(--accent-strong); outline-offset: 2px; }
.rewind-confirm { background: #ebad9d; border-color: #ebad9d; }
.rewind-confirm:hover { background: #f8c3b5; border-color: #f8c3b5; }
@media (max-width: 1000px) {
  .novel-layout { --rail-width: 36px; grid-template-columns: var(--rail-width) 0 minmax(0, 1fr) 0 var(--rail-width); }
  .novel-main { padding-inline: 6px; }
  .status-panel-slot, .background-panel-slot {
    position: absolute; top: 0; z-index: 4; grid-area: auto;
    max-height: min(80dvh, 720px); contain: none; box-shadow: 0 8px 28px #050710ad;
  }
  .status-panel-slot { left: var(--rail-width); width: min(250px, calc(100% - 2 * var(--rail-width))); }
  .background-panel-slot { right: var(--rail-width); width: min(290px, calc(100% - 2 * var(--rail-width))); }
}
@media (max-width: 560px) {
  .novel-input-tools { flex-basis: 100%; }
  .novel-input input { flex-basis: 70px; }
  .novel-controls { padding-inline: 8px; }
}
.engine-confirmation { margin: 0; padding: 16px 20px; border-top: 1px solid var(--accent); background: var(--surface); }
.engine-confirmation h3 { margin: 0 0 10px; font-size: 15px; color: var(--accent-strong); }
.engine-confirmation dl { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin: 0; }
.engine-confirmation dl > div { padding: 8px 12px; border: 1px solid var(--line); border-radius: 6px; background: var(--surface-soft); }
.engine-confirmation dt, .engine-confirmation p { color: var(--muted); font-size: 13px; }
.engine-confirmation dd { margin: 2px 0 0; font-weight: 600; overflow-wrap: anywhere; }
.engine-confirmation .confirmation-actions { display: flex; flex-wrap: wrap; gap: 8px; }
</style>
