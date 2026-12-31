import { defineStore } from 'pinia'
import { playerKey, loadGame, rewindGame, saveGame, streamNarration, ApiError, finalizeInitialization, createRequestId } from '../api/client'
import type { ConfirmedEvent, CreationProgress, GameInstanceResponse, HistoryTurn, NarrativeResponse, NarrationDisplay, NarrationTurnRequest } from '../api/types'

export interface TimelineEvent {
  id: number
  kind: 'system' | 'action' | 'result' | 'error'
  title: string
  detail: string
  time: string
}

const CURRENT_GAME_KEY = 'aigame.currentGameId'
function nowLabel(): string { return new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit' }).format(new Date()) }

function event(kind: TimelineEvent['kind'], title: string, detail: string): TimelineEvent {
  return { id: Date.now() + Math.floor(Math.random() * 1000), kind, title, detail, time: nowLabel() }
}
/** 将服务端确认事件转换为时间线展示项。 */
/** @param item 引擎或世界处理后确认的事件 */
function confirmedEvent(item: ConfirmedEvent): TimelineEvent {
  return event('result', `${item.domain} · ${item.type}`, `${item.subject}${item.target ? ` → ${item.target}` : ''}${item.amount === null ? '' : ` · ${item.amount}`}：${item.outcome}`)
}

/** 判断服务端是否已废弃流中收到的状态或删除存档。
 * @param cause 流式请求或回执恢复返回的错误
 */
function isStaleTurn(cause: unknown): boolean {
  return cause instanceof ApiError && (cause.code === 'REVISION_MISMATCH' || cause.code === 'SAVE_NOT_FOUND')
}

export const useGameStore = defineStore('game', {
  state: () => ({
    game: null as GameInstanceResponse | null,
    events: [] as TimelineEvent[],
    loading: false,
    loadRequestId: 0,
    saving: false,
    saveToastTimer: null as number | null,
    acting: false,
    rewinding: false,
    error: '',
    notice: '',
    narration: null as NarrationDisplay | null,
    opening: null as NarrationDisplay | null,
    turns: [] as HistoryTurn[],
    lastSubmittedTurnId: '',
    pendingTurn: null as NarrationTurnRequest | null,
    turnError: '',
    retryHint: '',
    retryQueue: [] as string[],
    retryTimer: null as number | null,
  }),
  getters: {
    currentGameId: (state) => state.game?.gameId || localStorage.getItem(playerKey(CURRENT_GAME_KEY)) || '',
    /** 当前引擎要求优先处理的确认选项。 */
    pendingConfirmation: (state) => state.game?.actionChoices.find(choice => choice.confirmation),
  },
  actions: {
    remember(gameId: string) { localStorage.setItem(playerKey(CURRENT_GAME_KEY), gameId) },
    clearMessages() { this.error = ''; this.notice = '' },
    /** 清除保存成功提示及其自动关闭计时器。 */
    clearSaveToast() {
      if (this.saveToastTimer !== null) window.clearTimeout(this.saveToastTimer)
      this.saveToastTimer = null
    },
    /** 清理上一条消息的浮现提示和游玩回合错误。 */
    clearTurnMessages() {
      if (this.retryTimer !== null) window.clearTimeout(this.retryTimer)
      this.retryTimer = null
      this.retryHint = ''
      this.retryQueue = []
      this.turnError = ''
    },
    /** 按失败顺序逐条显示提示，服务端重试无需等待动画。
     * @param message 单次失败的简短文案，可省略以继续显示队列中的下一条
     */
    showRetryHint(message?: string) {
      if (message) this.retryQueue.push(message)
      if (this.retryTimer !== null) return
      this.retryHint = this.retryQueue.shift() ?? ''
      if (!this.retryHint) return
      this.retryTimer = window.setTimeout(() => {
        this.retryTimer = null
        this.showRetryHint()
      }, 1000)
    },
    /** 在服务端确认删除后清理对应的游戏状态和最近游玩记录。
     * @param gameId 已删除的游戏存档标识
     */
    forgetSave(gameId: string) {
      if (this.game?.gameId === gameId) {
        this.game = null
        this.events = []
        this.narration = null
        this.opening = null
        this.lastSubmittedTurnId = ''
        this.turns = []
        this.pendingTurn = null
        this.clearSaveToast()
        this.clearTurnMessages()
        this.clearMessages()
      }
      try {
        if (localStorage.getItem(playerKey(CURRENT_GAME_KEY)) === gameId) localStorage.removeItem(playerKey(CURRENT_GAME_KEY))
      } catch { /* 浏览器限制本地存储时，服务端删除结果仍然有效。 */ }
    },
    /** 确认已校验的角色表单并保存游玩页需要的开场和提示。
     * @param id 初始化会话标识
     * @param version 确认页使用的表单版本
     * @param onProgress 接收开局确认中的模板和开场进度
     */
    async finalizeInitialization(id: string, version: number, onProgress: (progress: CreationProgress) => void) {
      this.clearMessages()
      try {
        const result = await finalizeInitialization(id, version, onProgress)
        this.game = result.game
        this.pendingTurn = null
        this.clearTurnMessages()
        this.remember(this.game.gameId)
        this.lastSubmittedTurnId = ''
        this.turns = []
        this.opening = result.opening ?? null
        this.narration = this.opening
        this.events = [event('system', '新的远征已建立', '世界状态和角色初始状态已由服务器确认。')]
        if (result.opening) {
          result.opening.confirmedEvents.forEach((item) => this.events.push(confirmedEvent(item)))
        }
        return this.game
      } catch (cause) { this.error = cause instanceof Error ? cause.message : '创建游戏失败'; throw cause
      }
    },
    /** 加载指定权威存档，恢复服务端历史及当前的候选行动。
     * @param gameId 待加载的游戏存档标识
     */
    async load(gameId: string) {
      const requestId = ++this.loadRequestId
      this.loading = true; this.clearMessages()
      this.clearSaveToast()
      try {
        const game = await loadGame(gameId)
        if (requestId !== this.loadRequestId) return
        this.remember(gameId)
        this.applyPlayState(game)
        if (this.pendingTurn?.gameId !== gameId) this.pendingTurn = null
        this.clearTurnMessages()
        this.events = [event('system', '已恢复存档', `已读取第 ${game.revision} 次状态修订。`)]
        return game
      } catch (cause) {
        if (requestId !== this.loadRequestId) return
        this.error = cause instanceof Error ? cause.message : '读取存档失败'
        throw cause
      } finally {
        if (requestId === this.loadRequestId) this.loading = false
      }
    },
    /** 用服务端返回的同一修订更新当前游戏、历史及叙述窗口。
     * @param game 带当前时间线的权威游戏实例
     */
    applyPlayState(game: GameInstanceResponse) {
      this.game = game
      this.opening = game.history?.opening ?? null
      this.turns = game.history?.turns ?? []
      this.lastSubmittedTurnId = this.turns.at(-1)?.id ?? ''
      const last = this.turns.at(-1)
      this.narration = last ? { ...last.display, confirmedEvents: last.confirmedEvents.map(item => ({
        domain: item.source, type: item.type, subject: item.subject, target: item.target,
        amount: item.amount, outcome: item.description, details: item.details,
      })) } : this.opening
    },
    /** 执行玩家确认的回溯，并返回待回填的原文。
     * @param turnId 可回溯的文本或战斗回合标识
     * @param expectedRevision 玩家打开弹窗时观察到的修订号
     */
    async rewind(turnId: string, expectedRevision: number) {
      const gameId = this.game?.gameId
      if (!gameId || this.saving || this.acting || this.pendingTurn || this.rewinding) return
      this.rewinding = true
      this.clearMessages()
      try {
        const result = await rewindGame(gameId, turnId, expectedRevision)
        if (this.game?.gameId !== gameId) return
        this.applyPlayState(result.game)
        this.clearTurnMessages()
        this.events = [event('system', '回溯完成', '人物、任务和世界状态已恢复。')]
        this.notice = result.playerInput === '' ? '已恢复行动前的战场，请重新选择行动。' : `已回到第 ${this.turns.length + 1} 回合输入前，原文已回填。`
        return result.playerInput
      } catch (cause) {
        if (this.game?.gameId === gameId && cause instanceof ApiError
            && (cause.code === 'REVISION_MISMATCH' || cause.code === 'REWIND_UNAVAILABLE')) {
          try { await this.load(gameId) } catch { /* 保留回溯失败的信息供玩家处理。 */ }
        }
        throw cause
      } finally {
        this.rewinding = false
      }
    },
    /** 保存当前服务端修订，确认成功后显示一秒浮层提示。 */
    async save() {
      if (!this.game || this.saving || this.rewinding || this.pendingConfirmation) return
      const { gameId, revision } = this.game
      this.saving = true
      this.clearMessages()
      try {
        await saveGame(gameId, revision)
        if (this.game?.gameId !== gameId) return

        this.clearSaveToast()
        this.saveToastTimer = window.setTimeout(() => { this.saveToastTimer = null }, 1000)
        this.events.push(event('system', '存档完成', `修订号 ${revision} 已写入服务器。`))
      } catch (cause) {
        if (this.game?.gameId !== gameId) return
        if (cause instanceof ApiError && cause.code === 'REVISION_MISMATCH') {
          await this.load(gameId)
          this.notice = '存档已更新，已刷新最新状态。'
          return
        }
        this.error = cause instanceof Error ? cause.message : '保存失败'
        throw cause
      } finally {
        this.saving = false
      }
    },
    /** 发送自由文本或直接执行已确认的引擎选项。 */
    /** @param input 玩家自由输入或直接选项的展示文字 */
    /** @param choiceId 若为直接执行按钮，传入当前状态提供的行动标识 */
    async speak(input: string, choiceId?: string) {
      if (!this.game || this.acting || this.pendingTurn || this.rewinding) return
      const pending = this.pendingConfirmation
      if (pending && choiceId !== pending.id && choiceId !== pending.confirmation?.cancelChoiceId) return
      this.clearTurnMessages()
      this.pendingTurn = {
        id: createRequestId(), gameId: this.game.gameId, expectedRevision: this.game.revision,
        playerInput: input, choiceId,
      }
      return this.resumeTurn()
    },
    /** 完成或恢复当前回合，重连沿用原标识，待确认时保留已知回执。 */
    async resumeTurn() {
      const pending = this.pendingTurn
      if (!pending || this.acting || this.game?.gameId !== pending.gameId) return
      this.acting = true
      this.clearMessages()
      this.turnError = ''
      let receipt: NarrativeResponse | undefined
      this.lastSubmittedTurnId = pending.id
      const isCurrent = () => this.pendingTurn?.id === pending.id && this.game?.gameId === pending.gameId
      const receive = () => streamNarration(pending, (update) => {
        if (!isCurrent()) return
        if (update.type === 'attempt_failed') this.showRetryHint(`第 ${update.attempt} 次 · ${update.message}`)
        if (update.type === 'committed') {
          receipt = update.result
          this.game = update.result.game
          this.narration = update.result
        }
      })
      try {
        let result: NarrativeResponse
        try {
          result = await receive()
        } catch (cause) {
          if (isCurrent() && cause instanceof ApiError && (cause.status === 0 || cause.code === 'RESULT_UNCONFIRMED')) {
            try { result = await receive() }
            catch (reattachFailure) {
              if (!receipt || isStaleTurn(reattachFailure)) throw reattachFailure
              result = receipt
            }
          } else if (receipt && !isStaleTurn(cause)) result = receipt
          else throw cause
        }
        if (!isCurrent()) return result
        this.game = result.game
        this.narration = result
        this.pendingTurn = null
        if (result.needsInput) { this.notice = "本次未消耗行动，请选择下一步。"; return result }
        const display = { requestId: result.requestId, narration: result.narration, options: result.options, receiptOnly: result.receiptOnly }
        const restored = this.turns.find(turn => turn.id === pending.id)
        const confirmedEvents = result.confirmedEvents.map(item => ({ source: item.domain, type: item.type,
          subject: item.subject, target: item.target ?? '', amount: item.amount, description: item.outcome, details: item.details }))
        if (restored) { restored.display = display; restored.confirmedEvents = confirmedEvents }
        else this.turns.push({ id: pending.id, text: pending.playerInput, editable: !pending.choiceId, display, confirmedEvents })
        if (result.receiptOnly) this.turnError = '本轮结果已保存，GM 暂未生成后续描写。请按系统回执继续。'
        result.confirmedEvents.forEach(item => this.events.push(confirmedEvent(item)))
        return result
      } catch (cause) {
        if (!isCurrent()) return
        if (cause instanceof ApiError && (cause.status === 0 || cause.code === 'RESULT_UNCONFIRMED' || cause.status >= 500)) {
          this.turnError = '暂未确认本轮结果，请查询后继续。'
          return
        }
        this.pendingTurn = null
        if (cause instanceof ApiError && (cause.code === 'REVISION_MISMATCH' || cause.code === 'PENDING_CONFIRMATION')) {
          try { await this.load(pending.gameId) } catch { /* 读取失败可由现有存档提示处理。 */ }
        }
        this.turnError = cause instanceof Error ? cause.message : 'GM 暂时无法回复，原文已恢复。'
      } finally {
        this.acting = false
      }
    },
    /** 清除当前游戏及尚未结束的界面状态。 */
    reset() {
      this.lastSubmittedTurnId = ''
      this.game = null; this.events = []; this.narration = null; this.opening = null; this.turns = []
      this.pendingTurn = null
      this.clearSaveToast()
      this.clearMessages()
      this.clearTurnMessages()
    },
  },
})
