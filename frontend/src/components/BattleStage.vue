<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { EngineActionChoice } from '../api/types'
import type { parseApBattle } from './statusPresentation'

/** 以服务端当前选项为准，点击剪影只切换目标，确认后提交原选项。 */
const props = defineProps<{
  battle: ReturnType<typeof parseApBattle>
  choices: EngineActionChoice[]
  inert: boolean
  busy: boolean
  female: boolean
  revision: number
}>()
const emit = defineEmits<{ execute: [choice: EngineActionChoice] }>()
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
watch(() => props.revision, () => {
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
</script>

<template>
  <section v-if="battle" :inert="inert" class="arena" aria-label="战斗指令" tabindex="-1">
    <header><b>第 {{ battle.round }} 轮</b><span>{{ busy ? '结算与描写中…' : '我方行动' }}</span>
      <span>{{ current ? '目标 · ' + current.name : '点击敌人选定目标' }}</span></header>
    <div class="battle-field">
      <div class="enemies">
        <button v-for="enemy in enemies" :key="enemy.id" type="button" class="unit"
          :disabled="busy" :aria-pressed="target === enemy.id" @click="aim(enemy.id)">
          <span class="stats"><b>{{ enemy.name }}</b>
            <span v-if="enemy.charging" class="charge" role="status" :title="enemy.charging.cue">
              ◆ 蓄力中 · 第 {{ enemy.charging.round }} 轮释放
            </span>
            <span>HP {{ enemy.hp }}/{{ enemy.maxHp }}　AP {{ enemy.ap }}/{{ enemy.maxAp }}</span>
            <i :style="{ width: enemy.hp / enemy.maxHp * 100 + '%' }" />
            <span v-for="effect in enemy.effects" :key="effect" class="effect">{{ effect }}</span>
          </span>
          <span class="figure" :style="{backgroundPosition: sprites[enemy.silhouette] ?? sprites.wolf}" />
        </button>
      </div>
      <button v-if="player" class="unit hero" type="button" :disabled="busy" @click="open('攻击')">
        <span class="stats"><b>{{ player.name }} · 我方</b>
          <span>HP {{ player.hp }}/{{ player.maxHp }}　SP {{ player.sp }}/{{ player.maxSp }}</span>
          <i :style="{width: player.hp / player.maxHp * 100 + '%'}" />
          <strong>AP {{ player.ap }}/{{ player.maxAp }}</strong>
          <span v-for="effect in player.effects" :key="effect" class="effect">{{ effect }}</span>
        </span>
        <span class="figure" :style="{backgroundPosition: female ? '50% 0' : '0 0'}" />
      </button>
      <div v-if="battle.feedback.length" class="feedback" aria-live="polite">
        <span v-for="line in battle.feedback" :key="line.actorId">{{ line.text }}</span>
      </div>
      <slot />
    </div>
    <nav aria-label="行动类别">
      <button v-for="name in groups" :key="name" type="button" :aria-pressed="name === group"
        :disabled="busy" @click="open(name)">{{ name }}</button>
      <slot name="tools" />
    </nav>
    <div class="plans" aria-live="polite">
      <template v-if="pending">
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
.arena { display:flex; flex-direction:column; flex:1; width: 100%; color: #e9eef4; container-type: inline-size; }
header,nav,.plans,.feedback { display:flex; align-items:center; flex-wrap:wrap; gap:6px; background:#101b29e8; padding:7px 10px; font-size:13px; }
.feedback { align-self:flex-start; max-width:100%; color:#ffdb97; gap:3px 14px; line-height:1.55; border-radius:6px; padding:5px 10px; margin-bottom:5px }
.feedback span { min-width:0; overflow-wrap:anywhere }
header { border-radius:8px 8px 0 0; gap:16px }
header span:last-child { margin-left:auto; color:#ffdb97 }
.battle-field { display:flex; flex:1; flex-direction:column; background:radial-gradient(ellipse at 48% 48%,#b1c7c79e,#75959c70 65%,#3343545c); padding:8px 1%; }
.enemies { display:flex; width:75%; gap:1%; align-items:flex-start; margin-bottom:auto }
button { font:inherit;color:inherit; cursor:pointer; background:#223348; border:1px solid #48586c; padding:6px 10px; border-radius:6px; }
button:disabled { opacity:.62;cursor:default }
button:enabled:is(:hover,:focus-visible),button[aria-pressed=true] { border-color:#f4ce8a; color:#ffe2ac }
.unit { width:32%; max-width:160px; border:0; background:none; padding:0; position:relative; font-size:clamp(11px,1.6cqw,14px); --side:#ffab9b }
.unit:disabled {opacity:1}
.unit::before { content:''; position:absolute; bottom:0; left:8%; width:84%; height:9%; border-radius:50%; background:#14203485 }
.unit[aria-pressed=true] .stats { box-shadow:inset 0 0 0 1px #ffdc92 }
.unit[aria-pressed=true]::before { box-shadow:0 0 0 2px #ffdc92,0 0 16px #f7ca77 }
.figure { display:block; width:100%; aspect-ratio:1; background:url('../assets/battle-silhouettes.png') 0 0/300% 300%; filter:drop-shadow(0 0 3px #c4d7e6a6) }
.stats { display:grid; padding:4px 7px; border-radius:6px; background:#0e1725ed; overflow-wrap:anywhere; font-variant-numeric:tabular-nums; text-align:left; }
.stats b { color:var(--side) }
.charge,.effect { justify-self:start; padding:1px 6px; margin:2px 0; border:1px solid #679490; border-radius:5px; background:#1c393d; color:#bcf5ed; line-height:1.45; }
.charge { color:#ffe0a4; background:#592d17; border-color:#ec9f54; font-weight:700; }
.stats i { height:4px; border-radius:4px; margin:4px 0; background:var(--side) }
.hero { align-self:flex-end; display:flex; align-items:flex-end; justify-content:flex-end; width:auto; max-width:100%; margin:5px 1% 8px 0; --side:#87e6cf }
.hero .stats { width:min(165px,48cqw); flex-shrink:0 }
.hero .figure { width:min(22cqw,175px); margin-top:max(-11cqw,-90px) }
.hero::before { left:auto; right:min(2cqw,15px); width:min(18cqw,145px); height:min(2cqw,15px) }
.hero strong,em {color:#ffd996;font-style:normal}
nav { flex-wrap:nowrap; overflow-x:auto; gap:clamp(3px,.6cqw,8px); padding:7px; scrollbar-width:thin }
nav button, nav :slotted(button) { flex:1 0 auto; white-space:nowrap; padding:6px clamp(4px,1cqw,12px); font-size:clamp(12px,1.65cqw,14px); line-height:1.4 }
nav :slotted(button) { color:#b7dcd9; border:1px solid #416369; background:#152931; border-radius:6px; cursor:pointer }
nav :slotted(button:hover), nav :slotted(button:focus-visible) { color:#ffe2ac; border-color:#f4ce8a }
.plans {border-top:1px solid #38465a; border-radius:0 0 8px 8px; min-height:52px}
.plans button {text-align:left; overflow-wrap:anywhere}
.plans .discover { width:100%; background:transparent; border:0; padding:2px 0; color:#ffdb97 }
.plans span {flex:1 1 180px}
.plans .confirm:enabled:hover,.plans .confirm {background:#f4ce8a; color:#151e29}
em {display:block}
@container (max-width:600px) {
  .enemies {width:100%}
  .hero .figure {width:min(32cqw,125px);margin-top:0}
  .hero::before {width:min(26cqw,100px);right:3cqw;height:10px}
  .stats {padding:3px}
  nav {padding-inline:3px}
}
</style>
