<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { ConfirmedEvent, EngineActionChoice } from '../api/types'
import type { BattlePlayback, BattleView } from './statusPresentation'
import { playBattle } from './battleMotion'

/** 以服务端当前选项为准，点击剪影只切换目标，确认后提交原选项。 */
const props = defineProps<{
  battle: BattleView | null
  playback: BattlePlayback | null
  events?: ConfirmedEvent[]
  choices: EngineActionChoice[]
  inert: boolean
  busy: boolean
  female: boolean
  revision: number
}>()
const emit = defineEmits<{ execute: [choice: EngineActionChoice]; finished: [id: string] }>()
const sprites: Record<string, string> = {
  wolf: '100% 0', boar: '0 50%', spider: '50% 50%', bat: '100% 50%',
  goblin: '0 100%', skeleton: '50% 100%', dragon: '100% 100%',
}
const groups = ['攻击', '技能', '物品', '特殊行动', '防御', '观察', '休息', '撤退']
const enemies = computed(() => props.battle?.units.filter(unit => !unit.player && unit.hp > 0) ?? [])
const player = computed(() => props.battle?.units.find(unit => unit.player))
const target = ref('')
const group = ref('攻击')
const selected = ref('')
const current = computed(() => enemies.value.find(unit => unit.id === target.value))
const category: Record<string, string> = {
  attack: '攻击', use_skill: '技能', cast_spell: '技能', use_item: '物品', special: '特殊行动',
  defend: '防御', inspect: '观察', battle_rest: '休息', retreat: '撤退',
}
/** 从选项命名空间查找当前目标可使用的动作。
 * @param name 菜单分类名称
 */
function available(name: string) {
  return props.choices.filter(choice => {
    const [kind, unit] = choice.id.split(':')
    return category[kind] === name && (kind === 'use_item' || !unit || unit === player.value?.id || unit === target.value)
  })
}
const list = computed(() => available(group.value))
const pending = computed(() => list.value.find(choice => choice.id === selected.value))
/** 切换菜单并撤销上一次确认。@param name 当前菜单 */
function open(name: string) {
  group.value = name
  selected.value = ''
}
/** 玩家手动选择敌人。@param id 本场敌方单位标识 */
function aim(id: string) {
  target.value = id
  selected.value = ''
}
watch([() => props.revision, () => !!props.battle, () => !!props.playback], () => {
  if (props.playback) return
  if (!current.value) aim(enemies.value.length === 1 ? enemies.value[0].id : '')
  open('攻击')
}, { immediate: true })
/** 首次观察结算后直接展示已解锁的行动，读档和回溯不自动切换。 */
watch(() => props.battle?.surveyed, (now, before) => {
  if (now && before === false) open('特殊行动')
})
/** 只提交当前修订仍可用的服务端选项。 */
function execute() {
  if (!pending.value || props.busy || pending.value.presentation?.unavailableReason) return
  emit('execute', pending.value)
  selected.value = ''
}
const icons: Record<string, string> = {
  攻击: 'M3 21l6-6m-5-3 8 8M8 14 17 3l4-1-1 5-10 9',
  技能: 'M12 2v20M3 7l18 10M3 17 21 7M8 4l4 3 4-3M8 20l4-3 4 3',
  物品: 'M9 3h6M10 3v6L5 15q-2 6 4 6h6q6 0 4-6l-5-6V3M6 14q3-2 6 0t6 0M12 15v4m-2-2h4',
  特殊行动: 'M12 2 3 12l9 10 9-10zM12 7v6m0 3v1',
  防御: 'M12 2 3 6v6q1 6 9 10 8-4 9-10V6zM12 6l2 4 4 1-4 1-2 5-2-5-4-1 4-1z',
  观察: 'M2 12Q12-2 22 12 12 26 2 12M16 12a4 4 0 1 1-8 0 4 4 0 1 1 8 0',
  休息: 'M17 3A10 10 0 1 0 21 17 10 10 0 0 1 17 3Z',
  撤退: 'M2 8h7M1 12h6M3 16h6M9 4l8 8-8 8 3-8zM15 4l8 8-8 8',
}
const field = ref<HTMLElement | null>(null)
const line = ref('')
const health = ref(new Map<string, number>())
const roster = computed(() => player.value ? [...enemies.value, player.value] : enemies.value)

/** 读取动画中的临时生命值，播放结束后立即使用正式状态。
 * @param unit 参战单位
 */
function life(unit: BattleView['units'][number]) {
  return props.playback ? health.value.get(unit.id) ?? unit.hp : unit.hp
}

/** 跳过演出，保留本轮已保存的结果。 */
function skip() {
  if (props.playback) emit('finished', props.playback.id)
}

watch(() => props.playback, async (replay, _, onCleanup) => {
  if (!replay) return
  const root = field.value
  if (!root || props.inert || !root.animate) return skip()
  const controller = new AbortController()
  onCleanup(() => {
    controller.abort()
    root.querySelectorAll('.art').forEach(node => node.remove())
    root.querySelectorAll('.body, .figure').forEach(node => {
      node.getAnimations().forEach(motion => { if (!('animationName' in motion)) motion.cancel() })
    })
    health.value.clear()
    line.value = ''
  })
  try {
    await playBattle(root, replay, props.events ?? [], controller.signal, (text, hp) => {
      line.value = text
      health.value = new Map(hp)
    })
  } finally {
    if (!controller.signal.aborted) emit('finished', replay.id)
  }
}, { flush: 'post' })
watch(() => props.inert, hidden => { if (hidden) skip() })
</script>

<template>
  <section v-if="battle" :inert="inert" class="arena" aria-label="战斗指令" tabindex="-1">
    <header>
      <b>{{ battle.name || '遭遇战' }}</b>
      <span>第 {{ battle.round }} 轮</span>
      <span>{{ playback ? '行动回放' : busy ? '结算与描写中…' : '我方行动' }}</span>
      <button v-if="playback" type="button" @click="skip">跳过动画</button>
      <slot name="tools" />
    </header>
    <div ref="field" class="battle-field" :class="{ crowded: enemies.length > 2 }">
      <button v-for="unit in roster" :key="unit.id" type="button" class="unit"
        :class="{ hero: unit.player, fallen: !life(unit), flying: unit.silhouette === 'bat' }"
        :aria-pressed="unit.player ? undefined : target === unit.id" :disabled="busy"
        @click="unit.player ? open('攻击') : aim(unit.id)">
        <span class="stats">
          <strong>{{ unit.name }}{{ unit.player ? ' · 我方' : '' }}</strong>
          <i><u :style="{ width: life(unit) / Math.max(1, unit.maxHp) * 100 + '%' }" /></i>
          <span>HP {{ life(unit) }}/{{ unit.maxHp }}　AP {{ unit.ap }}/{{ unit.maxAp }}</span>
          <span v-if="unit.player">SP {{ unit.sp }}/{{ unit.maxSp }}</span>
          <em v-if="unit.charging" role="status" :title="unit.charging.cue">◆ 蓄力中 · 第 {{ unit.charging.round }} 轮释放</em>
          <span v-for="effect in unit.effects" :key="effect" class="effect">{{ effect }}</span>
        </span>
        <span class="body" :data-unit="unit.id" aria-hidden="true">
          <span class="figure" :style="{ backgroundPosition: unit.player ? (female ? '50% 0' : '0 0') : sprites[unit.silhouette] ?? sprites.wolf }" />
        </span>
      </button>
    </div>
    <div v-if="playback || battle.feedback.length" class="feedback" aria-live="polite">
      <span v-if="playback">{{ line }}</span>
      <template v-else>
        <span v-for="entry in battle.feedback" :key="entry.actorId">{{ entry.text }}</span>
      </template>
    </div>
    <slot />
    <nav aria-label="行动类别">
      <button v-for="name in groups" :key="name" type="button" :aria-pressed="name === group"
        :disabled="busy" @click="open(name)">
        <svg aria-hidden="true" viewBox="0 0 24 24"><path :d="icons[name]" /></svg>{{ name }}
      </button>
    </nav>
    <div class="plans" aria-live="polite">
      <span v-if="busy">{{ playback ? '本轮已结算' : '等待本轮结果…' }}</span>
      <template v-else-if="pending">
        <span>{{ pending.label }} · 占用一回合</span>
        <button type="button" :disabled="busy" class="confirm" @click="execute">确认执行</button>
        <button type="button" @click="selected = ''">取消</button>
      </template>
      <template v-else>
        <button v-if="group === '特殊行动' && !battle.surveyed" type="button" class="discover"
          :disabled="busy" @click="open('观察')">观察战场可解锁险攻和决胜机会 ›</button>
        <button v-for="choice in list" :key="choice.id" type="button"
          :disabled="busy || !!choice.presentation?.unavailableReason" @click="selected = choice.id">
          {{ choice.label }}<em v-if="choice.presentation?.unavailableReason">{{ choice.presentation.unavailableReason }}</em>
        </button>
        <span v-if="!list.length">{{ !current && ['攻击','技能','观察','特殊行动'].includes(group)
          ? '先点选上方的敌人。' : '当前没有可用的' + group + '，请检查行动点或选择其他行动。' }}</span>
      </template>
    </div>
  </section>
  <slot v-else />
</template>


<style scoped>
.arena {
  --gold:#f5d797; --edge:#d7bb824f; --base:#121a23;
  display:flex; flex-direction:column; flex:1; width:100%; min-width:0; container-type:inline-size;
  color:#f4efde; border:1px solid var(--edge); border-radius:10px; overflow:hidden;
  box-shadow:0 16px 45px #0005; font:14px/1.5 system-ui,"Microsoft YaHei",sans-serif;
}
header,.feedback,.plans {display:flex; flex-wrap:wrap; align-items:center; gap:6px 14px; padding:10px 2%; background:var(--base)}
header {border-bottom:1px solid var(--edge); font-size:13px}
header b {color:var(--gold); letter-spacing:1px; overflow-wrap:anywhere}
header span:last-of-type {margin-right:auto}
button,header :slotted(button) {
  font:inherit; color:inherit; cursor:pointer; background:#ffffff06; padding:8px 12px;
  border:1px solid var(--edge); border-radius:5px; transition:background .16s,border-color .16s;
}
header button,header :slotted(button) {background:none; padding:3px 5px; color:#cdd6de; border-color:transparent}
button:enabled:is(:hover,:focus-visible),header :slotted(button:hover) {border-color:var(--gold); color:var(--gold)}
button:disabled {opacity:.62;cursor:default}
.battle-field {
  display:flex; flex:1; align-items:center; gap:3%; padding:16px 4% 22px; isolation:isolate; overflow:hidden;
  min-height:clamp(310px,43dvh,490px); background:linear-gradient(#09111d80,#92adb82b 51%,#09111eab);
  box-shadow:inset 0 0 70px #070e167d;
}
.unit {width:25%; flex:none; padding:0; border:0; background:none; --hp:#ff8b78; color:white; transition:opacity .25s}
.unit:disabled {opacity:1}
.unit.fallen {opacity:.27}
.unit.hero {width:30%; margin-left:auto; align-self:flex-end; --hp:#7ae3bf}
.crowded .unit:not(.hero) {width:20%}
.unit:enabled:hover {color:white}
.stats {
  display:grid; width:min(188px,100%); margin:auto; text-align:left; padding:7px 10px; gap:2px;
  background:#09111de8; border:1px solid #ffffff38; border-radius:5px; font-size:clamp(11px,1.38cqw,13px);
  overflow-wrap:anywhere; font-variant-numeric:tabular-nums;
}
.stats strong {letter-spacing:1px; font-size:clamp(13px,1.65cqw,16px)}
.stats i {display:block; margin:4px 0; height:5px; background:#ffffff30}
.stats u {display:block; height:100%; background:var(--hp); transition:width .35s; box-shadow:0 0 7px var(--hp)}
em {display:block; color:#ffc07d; font-style:normal}
.effect {color:#ace5de}
.body {display:block; position:relative; margin:auto; width:min(100%,23dvh); aspect-ratio:1}
.hero .body {width:min(100%,27dvh)}
.flying {align-self:flex-start}
.flying .body {width:min(90%,19dvh)}
.body::before {content:""; position:absolute; inset:82% 5% 6%; background:#03061280; border-radius:50%; box-shadow:0 0 10px #0008}
.hero .body::before {top:91%; bottom:-2%}
.flying .body::before {transform:translateY(115%)}
.figure {
  display:block; width:100%; height:100%; background:url('../assets/battle-silhouettes.png') 0 0/300% 300%;
  filter:drop-shadow(0 0 3px #cfeaffaa); transform-origin:bottom; animation:breathe 3s ease-in-out infinite alternate;
}
.flying .figure {animation:float 2s ease-in-out infinite alternate}
.unit[aria-pressed=true] .stats {border-color:#ffdb8a}
.unit[aria-pressed=true] strong::before {content:"◆ ";color:#ffdb8a}
.unit[aria-pressed=true] .body::before {outline:2px solid #ffd88b; box-shadow:0 0 18px #ffcf68}
.unit:enabled:hover .figure {filter:drop-shadow(0 0 7px white)}
@keyframes breathe {to{transform:scaleY(.976)}}
@keyframes float {to{transform:translateY(-8%)}}
.feedback {color:var(--gold); padding:6px 3%; font-size:13px; background:#0d1520eb; overflow-wrap:anywhere}
nav {background:var(--base); display:grid; grid-template-columns:repeat(8,minmax(0,1fr)); padding:12px 2%; gap:7px}
nav button {display:flex; align-items:center; justify-content:center; padding:11px 1px; gap:5px; font-weight:bold; white-space:nowrap}
nav svg {width:21px; height:21px; fill:none; stroke:var(--gold); stroke-width:1.65; stroke-linecap:round; stroke-linejoin:round}
nav button[aria-pressed=true],nav button[aria-pressed=true]:enabled:hover,.plans .confirm,.plans .confirm:enabled:hover {background:var(--gold);color:var(--base)}
nav button[aria-pressed=true] svg {stroke:currentColor}
.plans {border-top:1px solid var(--edge); min-height:64px; background:#101821}
.plans span {flex:1 1 165px; overflow-wrap:anywhere}
.plans button {text-align:left; overflow-wrap:anywhere; max-width:100%}
.plans .discover {width:100%; border:0; background:none; padding:0; color:var(--gold)}
.plans .confirm {font-weight:bold; padding-inline:22px}
.body :deep(.art) {position:absolute; inset:0; pointer-events:none; z-index:5; display:block}
.body :deep(.art svg) {display:block; width:100%; height:100%; overflow:visible; fill:none; stroke:currentColor; stroke-width:1.3; stroke-linejoin:round}
.body :deep(.guard) {left:-42%; right:42%; color:#aff5ff; filter:drop-shadow(0 0 7px #259cff)}
.unit:not(.hero) .body :deep(.guard) {left:42%; right:-42%}
.body :deep(.seal) {top:78%; height:33%; filter:drop-shadow(0 0 5px currentColor)}
.body :deep(.mote) {inset:auto; width:9%; height:9%; filter:drop-shadow(0 0 4px currentColor)}
.body :deep(.wind) {color:#ffe5a6; filter:drop-shadow(0 0 3px #ffb568)}
.body :deep(.slash) {filter:drop-shadow(0 0 6px currentColor)}
.body :deep(.result-number) {
  display:grid; place-content:center; font:bold clamp(17px,3cqw,32px) Georgia,"Microsoft YaHei",sans-serif;
  white-space:nowrap; text-shadow:0 2px 5px #12121e,0 0 10px currentColor;
}
@container(max-width:850px) {
  nav {grid-template-columns:repeat(4,minmax(0,1fr)); padding:8px; gap:5px}
  nav button {padding:8px 0}
  .stats {padding:5px}
}
@container(max-width:650px) {
  header {gap:4px 8px; font-size:12px}
  .battle-field {flex-wrap:wrap; align-content:space-between; padding:12px 2%; gap:12px 2%; min-height:320px}
  .unit,.crowded .unit:not(.hero) {width:32%; align-self:flex-start}
  .unit.hero {width:73%; display:flex; align-items:flex-end; margin-left:auto}
  .hero .body {width:min(51%,125px); margin:0}
  .hero .stats {width:49%; margin:0 0 0 auto}
  .body {width:min(100%,124px)}
  .flying .body {width:min(85%,110px)}
  .plans {padding:8px; gap:6px}
  .stats {padding:4px}
  nav button {font-size:13px}
  nav svg {width:17px; height:17px}
}
@container(max-width:380px) {
  nav button {flex-direction:column; gap:2px; font-size:12px}
}
@media(prefers-reduced-motion:reduce) {
  .figure,.flying .figure {animation:none}
  .stats u,.unit,button {transition:none}
}
</style>
