<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { ApiError, gmApi, loadGame } from '../api/client'
import type { GmChange, GmOverview } from '../api/types'
import { useGameStore } from '../stores/game'

const props = defineProps<{ gameId: string; excerpt: string; busy: boolean }>()
const emit = defineEmits<{ writing: [value: boolean] }>()
const store = useGameStore()
const api = gmApi(props.gameId)
const panel = ref<HTMLDialogElement>()
const input = ref<HTMLTextAreaElement>()
const log = ref<HTMLElement>()
const records = ref(false)
const overview = ref<GmOverview>()
const selected = ref<string | null>()
const replace = ref<GmChange>()
const plan = ref<GmChange>()
const messages = ref<{ role: 'player' | 'gm'; text: string; revision: number; evidence?: string[]; stale?: boolean; suggestion?: boolean }[]>([])
const conversationStart = ref(0)
const draft = ref('')
const error = ref('')
const status = ref('')
const asking = ref(false)
const writing = ref(false)
const uncertain = ref(false)
const revision = computed(() => store.game?.revision ?? -1)
const last = computed(() => store.turns.at(-1))
const turn = computed(() => selected.value === undefined ? last.value : store.turns.find(t => t.id === selected.value))
const reference = computed(() => turn.value?.display ?? store.opening)
const quote = computed(() => selected.value === undefined && !store.narration?.needsInput && !props.busy
  ? props.excerpt : reference.value?.narration ?? '')
const locked = computed(() => props.busy || writing.value || asking.value || store.loading)
const pending = computed(() => !!plan.value || !!draft.value || asking.value)
const titles = { OPTION: "修正特殊行动", REPAIR: '修复背包数量', TEXT: '修改本回合正文', RULE: '本局叙事约定', DISABLE: '停用叙事约定' }
const labels = { OPTION: "确认替换选项", REPAIR: '确认修复背包', TEXT: '只改正文', RULE: '记住这条约定', DISABLE: '确认停用' }
let active = true
let request = 0

/** 按完整字符比较两段正文，突出修改位置并允许展开全文。 */
const difference = computed(() => {
  const change = plan.value
  if (!change || change.kind !== 'TEXT') return
  const before = Array.from(change.before)
  const after = Array.from(change.after)
  const length = Math.min(before.length, after.length)
  let start = 0
  let end = 0
  while (start < length && before[start] === after[start]) start++
  while (end < length - start && before.at(-1 - end) === after.at(-1 - end)) end++
  return {
    prefix: (start > 18 ? '…' : '') + before.slice(Math.max(0, start - 18), start).join(''),
    suffix: before.slice(before.length - end, before.length - end + 18).join('') + (end > 18 ? '…' : ''),
    before: before.slice(start, before.length - end).join(''),
    after: after.slice(start, after.length - end).join(''),
  }
})

/** 判断某回合是否有正文修订。@param id 已归档回合标识 */
function revised(id?: string) {
  return !!id && !!overview.value?.changes.some(change => change.kind === 'TEXT' && change.turnId === id)
}
/** 当前存档是否仍然挂载。 */
function current() { return active && store.game?.gameId === props.gameId }
/** 加载修订和输入限制，避免过期请求覆盖新版本。 */
async function refresh() {
  const serial = ++request
  try {
    const result = await api.overview()
    if (current() && serial === request) overview.value = result
  } catch (cause) {
    if (current() && serial === request) error.value = message(cause)
  }
}
/** 从失败中给出可读提示。@param cause 请求异常 */
function message(cause: unknown) {
  return cause instanceof ApiError && cause.code === 'REVISION_MISMATCH'
    ? '存档已在其他窗口变化，请重新读取后再核对。' : cause instanceof Error ? cause.message : '服务暂不可用，请稍后再试。'
}
/** 保留主输入，打开或恢复本页对话。@param id 指定历史回合，空值表示开场，省略表示继续当前询问 */
async function open(id?: string | null) {
  if (id !== undefined && !locked.value && !uncertain.value) {
    if (selected.value !== id) cancel()
    selected.value = id
  }
  records.value = false
  if (!panel.value?.open) panel.value?.showModal()
  void refresh()
  await scroll()
  input.value?.focus()
}
/** 展示本局已确认的约定和修改。 */
function openRecords() {
  records.value = true
  if (!panel.value?.open) panel.value?.showModal()
  void refresh()
}
/** 收起时保留私聊与提问框。 */
function close() {
  if (!writing.value) panel.value?.close()
}
/** 滚到最近消息。 */
async function scroll() {
  await nextTick()
  if (log.value) log.value.scrollTop = log.value.scrollHeight
}
/** 撤下本地卡片并通知服务端。 */
function cancel() {
  if (plan.value) void api.cancel(plan.value.id).catch(() => {})
  plan.value = undefined
  replace.value = undefined
  status.value = ''
}
/** 取消当前建议后明确告知玩家本次没有保存。 */
function decline() {
  cancel()
  status.value = '已取消这项建议，没有保存任何改动。'
  void scroll()
}
/** 切回最新正文引用。 */
function useCurrent() {
  cancel()
  selected.value = undefined
}
/** 预览停用或将目标带到讨论中。@param item 现有约定 @param disable 是否停用 */
async function manage(item: GmChange, disable: boolean) {
  cancel()
  error.value = ''
  records.value = false
  if (!disable) {
    replace.value = item
    await scroll()
    input.value?.focus()
    return
  }
  asking.value = true
  const at = revision.value
  try {
    const change = await api.disable(item.id, at)
    if (current() && revision.value === at) plan.value = change
  } catch (cause) { error.value = message(cause) }
  finally { asking.value = false; await scroll() }
}
/** 发出剧情外问题，原有预览立即作废。 */
async function ask() {
  const question = draft.value.trim()
  if (!question || locked.value || !overview.value || uncertain.value) return
  const target = replace.value
  cancel()
  replace.value = target
  const at = revision.value
  const conversation = messages.value.slice(conversationStart.value).filter(m => !m.stale)
    .slice(-overview.value.historyLimit).map(({ role, text }) => ({ role, text }))
  const sent = { role: 'player' as const, text: question, revision: at }
  messages.value.push(sent)
  asking.value = true
  error.value = ''
  draft.value = ''
  void scroll()
  try {
    const result = await api.ask({ expectedRevision: at, turnId: turn.value?.id, question, conversation,
      excerpt: quote.value, replaceRuleId: target?.id })
    if (!current()) return
    const stale = revision.value !== at
    messages.value.push({ role: 'gm', text: result.answer, evidence: result.evidence, revision: at, stale, suggestion: !!result.proposal })
    if (!stale) plan.value = result.proposal
    if (plan.value) replace.value = undefined
  } catch (cause) {
    messages.value.pop()
    draft.value = question
    error.value = message(cause)
  } finally {
    asking.value = false
    await scroll()
    if (panel.value?.open && !plan.value) input.value?.focus()
  }
}
/** 确认操作与重新取回回执共用标识，失败后避免误报保存结果。 */
async function confirm() {
  const item = plan.value
  if (!item || locked.value) return
  writing.value = true
  emit('writing', true)
  error.value = ''
  let committed = false
  try {
    try { await api.confirm(item) }
    catch (cause) {
      if (!(cause instanceof ApiError) || (cause.status !== 0 && cause.status < 500)) throw cause
      await api.confirm(item)
    }
    committed = true
    const game = await loadGame(props.gameId)
    if (!current()) return
    store.applyPlayState(game)
    plan.value = undefined
    uncertain.value = false
    status.value = game.revision === item.revision ? titles[item.kind] + '已保存，未推进回合。' : '已读取最新存档，请核对修订记录。'
    store.notice = status.value
    await refresh()
  } catch (cause) {
    uncertain.value = committed || !(cause instanceof ApiError) || cause.status === 0 || cause.status >= 500
    error.value = uncertain.value ? '暂未取回保存结果，请用同一标识核对。' : message(cause)
    if (!uncertain.value) plan.value = undefined
  } finally {
    writing.value = false
    emit('writing', false)
    await scroll()
  }
}
/** 输入法组词和换行时不提交。@param event 提问框键盘事件 */
function keydown(event: KeyboardEvent) {
  if (event.key !== 'Enter' || event.shiftKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  void ask()
}
watch(revision, () => {
  if (writing.value) return
  conversationStart.value = messages.value.length
  const expired = !!plan.value
  cancel()
  selected.value = undefined
  if (expired) error.value = '存档已变化，旧预览失效。请重新核对。'
  if (store.rewinding || panel.value?.open) void refresh()
}, { flush: 'sync' })
watch(() => props.busy, busy => { if (!busy && panel.value?.open) void refresh() })
onBeforeUnmount(() => { active = false })
void refresh()
defineExpose({ open, openRecords, revised, pending })
</script>

<template>
  <dialog id="gm-dialog" ref="panel" aria-labelledby="gm-title" @cancel.prevent="close">
    <header>
      <div><h2 id="gm-title">询问 GM</h2><small>不推进剧情 · 不消耗行动</small></div>
      <button class="quiet-button" type="button" @click="records ? open() : openRecords()">{{ records ? '返回对话' : '约定与修订' }}</button>
      <button class="quiet-button fold" type="button" aria-label="收起询问窗口" title="收起 · Esc" :disabled="writing" @click="close">−</button>
    </header>
    <section v-show="records" class="gm-body">
      <h3>本局叙事约定</h3>
      <p v-if="!overview?.rules.length">还没有约定。可以告诉 GM 以后希望怎样叙述。</p>
      <article v-for="rule in overview?.rules" :key="rule.id">
        <p>{{ rule.after }}</p>
        <div class="actions">
          <button class="quiet-button" :disabled="locked || uncertain || !overview?.writable" @click="manage(rule, false)">替换</button>
          <button class="quiet-button" :disabled="locked || uncertain || !overview?.writable" @click="manage(rule, true)">停用</button>
        </div>
      </article>
      <h3>修订记录</h3>
      <p v-if="!overview?.changes.length">暂无修订。</p>
      <details v-for="change in overview?.changes.slice().reverse()" :key="change.id">
        <summary>{{ titles[change.kind] }} · 修订 {{ change.revision }}</summary>
        <p v-if="change.before">原内容　{{ change.before }}</p>
        <p v-if="change.after">新内容　{{ change.after }}</p>
      </details>
    </section>
    <section v-show="!records" ref="log" class="gm-body" tabindex="0" aria-label="剧情外对话">
      <button v-if="selected !== undefined" class="quiet-button" :disabled="locked || uncertain" @click="useCurrent">改用当前段落</button>
      <blockquote v-if="reference">
        <small>{{ turn ? '引用 · ' + turn.text : '引用 · 开场' }}</small>
        <p>{{ quote }}</p>
      </blockquote>
      <small>对话只在当前页面保留，不进入剧情历史。模型调用会留诊断日志。</small>
      <p v-if="!messages.length" class="bubble">想核对哪一句？可以问我刚才的依据，也可以告诉我哪里写错了。修改会先给你预览。</p>
      <div aria-live="polite" role="log">
        <div v-for="(entry, index) in messages" :key="index">
          <p class="bubble" :class="entry.role"><small v-if="entry.suggestion" class="suggestion">GM 的建议 · 保存结果以系统回执为准</small>{{ entry.text }}</p>
          <small v-if="entry.stale || entry.revision !== revision">基于修订 {{ entry.revision }}</small>
          <details v-if="entry.evidence?.length"><summary>查看结算依据</summary><p v-for="(fact, n) in entry.evidence" :key="n">{{ fact }}</p></details>
        </div>
        <p v-if="asking">GM 正在核对…</p>
        <p v-if="status" class="success">{{ status }}</p>
      </div>
      <article v-if="plan" class="plan">
        <small>{{ uncertain ? '等待核对保存结果' : '修改预览 · 尚未保存' }}</small>
        <h3>{{ titles[plan.kind] }}</h3>
        <template v-if="difference">
          <small>原文</small><p>{{ difference.prefix }}<del>{{ difference.before }}</del>{{ difference.suffix }}</p>
          <small>改为</small><p>{{ difference.prefix }}<ins>{{ difference.after }}</ins>{{ difference.suffix }}</p>
          <details><summary>查看修订后的全文</summary><p>{{ plan.after }}</p></details>
        </template>
        <template v-else>
          <small v-if="plan.before">当前</small><p v-if="plan.before">{{ plan.before }}</p>
          <small v-if="plan.after">改为</small><p v-if="plan.after" class="success">{{ plan.after }}</p>
        </template>
        <small v-if="plan.kind === 'OPTION'">仅修正该做法，不消耗回合，不改变判定。</small>
        <small v-else-if="plan.kind === 'REPAIR'">只修复这一条目的数量，不会再次回血、消耗行动或推进时间。</small>
        <small v-else>{{ plan.kind === 'TEXT' ? '仅替换本轮正文，清除旧文字建议，保留原文与结算。' : '仅影响本局后续叙事。' }}</small>
        <div class="actions" aria-label="确认修改">
          <button v-if="!uncertain" type="button" class="secondary-button" :disabled="locked" @click="decline">取消</button>
          <button type="button" class="primary-button" :disabled="locked" @click="confirm">{{ writing ? '核对中…' : uncertain ? '核对保存结果' : labels[plan.kind] }}</button>
        </div>
      </article>
    </section>
    <p v-if="error" class="failure" role="alert">{{ error }}
      <button v-if="!overview" class="quiet-button" @click="refresh">重新读取</button>
    </p>
    <form v-show="!records" @submit.prevent="ask">
      <p v-if="replace"><small>替换「{{ replace.after }}」</small><button type="button" class="quiet-button" @click="cancel">取消</button></p>
      <textarea ref="input" v-model="draft" :maxlength="overview?.questionLimit" rows="2" aria-label="询问 GM"
        :disabled="asking || writing || uncertain" placeholder="问问刚才的细节，或告诉我哪里写错了…" @keydown="keydown"></textarea>
      <footer><small>{{ props.busy ? '等待当前回合完成' : store.narration?.needsInput ? '当前引用上一条归档记录' : !overview?.writable ? '可咨询，战斗中可质疑特殊行动' : 'Shift + Enter 换行' }}</small>
        <button class="primary-button" :disabled="locked || uncertain || !overview || !draft.trim()">提问 ↑</button></footer>
    </form>
  </dialog>
</template>

<style scoped>
#gm-dialog { position: fixed; inset: auto 24px 72px auto; margin: 0; color: var(--text); width: min(430px, 100vw); max-width: 100vw;
  height: min(690px, calc(100dvh - 100px)); max-height: 100dvh; padding: 0; background: #111d24; border: 1px solid #52636b;
  border-radius: 16px; overflow: hidden; box-shadow: 0 18px 66px #03080dbc; font-size: 14px; line-height: 1.65; }
#gm-dialog[open] { display: flex; flex-direction: column; }
#gm-dialog::backdrop { background: #050b1238; }
header, footer, .actions { display: flex; align-items: center; gap: 8px; justify-content: space-between; }
header, form { padding: 13px 16px; background: #17252e; }
header { border-bottom: 1px solid var(--line); }
header div { margin-right: auto; }
.fold { font-size: 20px; }
h2,h3,p,blockquote { margin: 0; }
h2 { font-size: 17px; }
h3 { font-size: 14px; margin: 10px 0; color: var(--accent-strong); }
small, summary { color: var(--muted); font-size: 12px; }
.gm-body { padding: 16px; overflow: auto; overflow-wrap: anywhere; flex: 1; overscroll-behavior: contain; }
blockquote { padding: 9px 12px; border-left: 2px solid var(--accent); background: #1a2831; margin-bottom: 12px; font-size: 13px; max-height: 150px; overflow: auto; }
blockquote small { color: var(--accent-strong); }
p { white-space: pre-wrap; overflow-wrap: anywhere; }
.bubble { padding: 9px 13px; margin: 12px 18px 4px 0; background: #1e2e38; border-radius: 2px 12px 12px; }
.player { background: #27413e; margin: 12px 0 4px 32px; border-radius: 12px 2px 12px 12px; }
.suggestion { display: block; color: var(--accent-strong); margin-bottom: 4px; }
details { padding: 8px 0; border-bottom: 1px solid var(--line); }
summary { cursor: pointer; }
article { border-bottom: 1px solid var(--line); padding: 8px 0; }
.plan { margin-top: 14px; border: 1px solid #756546; border-radius: 10px; background: #1d292e; padding: 0 14px 14px; }
del { color: #efb7a8; }
ins { color: #99dfc6; text-underline-offset: 3px; }
.success { color: #99dfc6; margin: 8px 0; }
.actions { justify-content: end; margin-top: 10px; flex-wrap: wrap; }
.failure { color: #ffb9a8; padding: 8px 16px; max-height: 100px; overflow: auto; }
form { border-top: 1px solid var(--line); }
textarea { resize: vertical; width: 100%; min-height: 56px; max-height: 20dvh; }
footer { margin-top: 7px; }
@media (max-width: 650px), (max-height: 560px) {
  #gm-dialog { inset: auto 0 0 auto; height: 94dvh; border-radius: 16px 16px 0 0; }
  form { padding-bottom: max(10px, env(safe-area-inset-bottom)); }
  textarea { font-size: 16px; }
}
@media (max-height: 450px) {
  form { display: flex; gap: 6px; padding: 6px; }
  footer small, header small { display: none; }
  header { padding-block: 4px; }
}
</style>
