import type { JsonValue } from '../api/types'

/**
 * 规则状态在服务端以通用 JSON（engine-neutral）呈现；本模块集中负责「安全读取 + 中文标签映射」，
 * 避免在组件里散落裸英文字段名。所有取值都做防御性判断，缺失字段时回退到空值或占位文案。
 */

type JsonMap = { [key: string]: JsonValue }

/** 六维属性条目，供角色属性网格渲染。 */
export interface StatEntry { key: string; label: string; value: number }

/** 背包物品视图。 */
export interface ItemView { equipped?: boolean; id: string; name: string; typeLabel: string; damage: string; count: number; effectHint: string }

/** 技能/法术能力视图。 */
export interface AbilityView { name: string; kindLabel: string; effectHint: string }

/** 角色面板视图模型。 */
export interface CharacterView {
  name: string
  gender: string
  age: number
  archetypeLabel: string
  level: number
  xp: number
  xpToNext: number
  stats: StatEntry[]
  hpCurrent: number
  hpMax: number
  spCurrent: number
  spMax: number
}

/** 单个 NPC 视图。 */
export interface NpcView {
  id: string
  name: string
  typeLabel: string
  location: string
  relationship: number
  statusLabel: string
  statusKey: string
  personality: string
  canTrain: boolean
  canCombat: boolean
  sellsItems: boolean
  givesQuests: boolean
}

/** 按身份聚合后的 NPC 分组。 */
export interface NpcGroup { typeKey: string; typeLabel: string; count: number; npcs: NpcView[] }

/** 任务视图。 */
export interface QuestView {
  id: string
  title: string
  statusKey: string
  statusLabel: string
  region: string
  giverName: string
  goal: string
  handInInstructions: string
  deadline: string
  advance: string
  completion: string
  accepted: boolean
  experience: number
}

/** 规则状态面板视图模型。 */
export interface RulesView {
  difficultyLabel: string
  talentLabel: string
  rulesetLabel: string
}

const ARCHETYPE_LABELS: Record<string, string> = { swordsman: '剑士', mage: '法师', ranger: '游侠', alchemist: '炼金术士' }
const DIFFICULTY_LABELS: Record<string, string> = { story: '叙事', adventure: '冒险', hard: '艰难', nightmare: '噩梦' }
const NPC_TYPE_LABELS: Record<string, string> = {
  family: '家人',
  companion: '同伴',
  merchant: '商人',
  instructor: '导师',
  questgiver: '委托人',
  antagonist: '敌对',
  authority: '官员',
  refugee: '难民',
  traveler: '旅人',
  pilgrim: '朝圣者',
  guild_receptionist: '协会接待员',
  frontier_guide: '边境向导',
  other: '其他',
}
const NPC_STATUS_LABELS: Record<string, string> = { ACTIVE: '活跃', DEAD: '死亡', MISSING: '失踪' }
const QUEST_STATUS_LABELS: Record<string, string> = { AVAILABLE: '可接取', ACTIVE: '进行中', COMPLETED: '已完成', FAILED: '已失败' }
const ITEM_TYPE_LABELS: Record<string, string> = { food: '食物', currency: '货币', loot: '战利品', weapon: '武器', armor: '护甲', accessory: '饰品', consumable: '消耗品', material: '材料' }

/** 从标签映射中取中文文案，未知时回退为原始键。 */
/** @param map 键到中文文案的映射 @param key 原始枚举键 */
function label(map: Record<string, string>, key: string): string {
  return key && map[key] ? map[key] : key
}

/**
 * 返回 NPC 类别的中文标签，保留已有中文名称，缺少译名的标识归入「其他」。
 * @param value 规则状态中的 NPC 类别标识或中文名称，可为空
 */
function npcTypeLabel(value: JsonValue | undefined): string {
  const type = asStr(value).trim()
  if (Object.hasOwn(NPC_TYPE_LABELS, type)) return NPC_TYPE_LABELS[type]
  return /\p{Script=Han}/u.test(type) ? type : NPC_TYPE_LABELS.other
}

/** 将 JSON 值安全转换为对象映射，非对象或数组时返回 null。 */
function asMap(value: JsonValue | null | undefined): JsonMap | null {
  return value && typeof value === 'object' && !Array.isArray(value) ? (value as JsonMap) : null
}

/** 将 JSON 值安全转换为数组，非数组时返回空数组。 */
function asList(value: JsonValue | null | undefined): JsonValue[] {
  return Array.isArray(value) ? value : []
}

/** 将 JSON 值安全转换为字符串。 */
/** @param value 原始值 @param fallback 缺失时的回退值 */
function asStr(value: JsonValue | null | undefined, fallback = ''): string {
  return typeof value === 'string' ? value : fallback
}

/** 将 JSON 值安全转换为数字。 */
/** @param value 原始值 @param fallback 缺失时的回退值 */
function asNum(value: JsonValue | null | undefined, fallback = 0): number {
  return typeof value === 'number' ? value : fallback
}

/** 将 JSON 值安全转换为布尔。 */
function asBool(value: JsonValue | null | undefined): boolean {
  return value === true
}

/** 从规则状态解析角色面板视图模型；没有角色名时返回 null。 */
/** @param state 规则状态根对象 */
export function parseCharacter(state: JsonMap | null): CharacterView | null {
  state = asMap(state?.player)
  if (!state) return null
  const name = asStr(state.characterName).trim()
  if (!name) return null
  const stats: StatEntry[] = [
    { key: 'strength', label: '力量', value: asNum(state.strength) },
    { key: 'dexterity', label: '敏捷', value: asNum(state.dexterity) },
    { key: 'constitution', label: '体质', value: asNum(state.constitution) },
    { key: 'intelligence', label: '智力', value: asNum(state.intelligence) },
    { key: 'wisdom', label: '感知', value: asNum(state.wisdom) },
    { key: 'charisma', label: '魅力', value: asNum(state.charisma) },
  ]
  return {
    name,
    gender: asStr(state.gender, '未知'),
    age: asNum(state.age),
    archetypeLabel: label(ARCHETYPE_LABELS, asStr(state.archetype)),
    level: asNum(state.level, 1),
    xp: asNum(state.xp),
    xpToNext: asNum(state.xpToNext),
    stats,
    hpCurrent: asNum(state.hpCurrent),
    hpMax: asNum(state.hpMax),
    spCurrent: asNum(state.spCurrent),
    spMax: asNum(state.spMax),
  }
}

/** 从规则状态解析背包物品列表。 */
/** @param state 规则状态根对象 */
export function parseInventory(state: JsonMap | null): ItemView[] {
  const player = asMap(state?.player)
  const slots = asMap(player?.equipment)
  return parseItems(player?.inventory).map(item => ({
    ...item, equipped: item.id === slots?.weaponId || item.id === slots?.armorId,
  }))
}

/** 将本轮已结算的行动写成短句，只显示实际发生的效果。
 * @param event 引擎记录的单次行动
 * @param actor 行动者的显示名
 * @param target 按目标实例标识找到的显示名
 */
function battleSentence(event: JsonMap, actor: string, target: string): string {
  const item = asMap(event.itemUse)
  const effect = asStr(event.effect) || asStr(item?.itemName)
  const damage = asNum(event.damage)
  const healing = asNum(event.healing)
  const spirit = asNum(item?.spRecovery)
  switch (event.action) {
    case 'INSPECT': return `${actor}观察了战场，重点留意${target}的动向。`
    case 'DEFEND': return `${actor}正在防御。`
    case 'DODGE': return `${actor}准备闪避。`
    case 'CHARGE': return `${actor}正在蓄力。`
    case 'REST': return `${actor}休息了一回合。`
    case 'RETREAT': return event.outcome === 'ESCAPED' ? `${actor}撤出了战斗。` : ''
    case 'FOCUS': return `${actor}集中精神。`
    case 'WAIT':
    case 'NARRATIVE': return ''
  }

  const move = effect || (event.action === 'RELEASE' ? '扑击' : event.action === 'HEAVY' ? '重击' : '')
  const action = move ? `${actor}使用了「${move}」` : actor
  if (event.outcome === 'DODGE') {
    return move ? `${action}，但被${target}躲开了。` : `${target}躲开了${actor}的攻击。`
  }
  if (event.outcome === 'FAILURE') {
    return damage ? `${action}，虽然失手，仍对${target}造成了 ${damage} 点伤害。` : `${action}，但没能命中${target}。`
  }
  if (damage) {
    if (event.action === 'SPECIAL' && !event.power && event.outcome === 'SUCCESS') {
      return `${action}，对敌方合计造成 ${damage} 点伤害。`
    }
    const verb = event.outcome === 'CRITICAL' ? '击中了弱点，' : move ? '，' : ''
    return `${action}${verb}对${target}造成了 ${damage} 点伤害。`
  }
  const recovery = []
  if (healing) recovery.push(`${healing} 点生命`)
  if (spirit) recovery.push(`${spirit} 点精神`)
  if (recovery.length) return `${action}，恢复了 ${recovery.join('和 ')}。`
  if (!move) return ''
  return event.actorId === event.targetId ? `${action}。` : `${actor}对${target}使用了「${move}」。`
}

/** 按 AP 战斗规则展示实际参战者，只读取已公开的战术提示。
 * @param state 服务端返回的 AP 规则状态，可为空
 * @param includeEnded 是否读取刚结束的战场以播放末轮
 */
export function parseApBattle(state: JsonMap | null, includeEnded = false) {
  const battle = asMap(asMap(state?.systems)?.battle)
  if (!battle || (!includeEnded && battle.active !== true)) return null
  const tactics = asMap(battle.tactics)
  const units = asList(battle.combatants).flatMap(entry => {
    const unit = asMap(entry)
    const id = asStr(unit?.id)
    if (!unit || !id || typeof unit.player !== 'boolean') return []
    const effects = combatEffects(unit)
    const tactic = asMap(tactics?.[id])
    const charge = asMap(tactic?.pendingCharge)
    const charging = charge ? { cue: asStr(charge.cue), round: asNum(charge.releaseRound) } : null
    if (tactic?.weakness === 'READY') effects.push('弱点已发现 · 普攻命中暴击')
    return [{
      id, charging, silhouette: asStr(tactic?.silhouette, 'unknown'), name: asStr(unit.name), player: unit.player,
      defending: unit.defending === true, effects,
      hp: asNum(unit.hp), maxHp: asNum(unit.maxHp),
      sp: asNum(unit.sp), maxSp: asNum(unit.maxSp),
      ap: asNum(unit.currentAp), maxAp: asNum(unit.maxAp),
    }]
  })
  const log = asList(battle.log).map(asMap)
  const playerId = units.find(unit => unit.player)?.id
  if (!playerId) return null
  const surveyed = log.some(event => event?.actorId === playerId && event.action === 'INSPECT')
  const lastAction = log.map(event => asStr(event?.actorId)).lastIndexOf(playerId)
  const feedback = lastAction < 0 ? [] : log.slice(lastAction).flatMap(event => {
    if (!event) return []
    const actor = units.find(unit => unit.id === event.actorId)
    const target = units.find(unit => unit.id === event.targetId)
    if (!actor || !target) return []
    const text = battleSentence(event, actor.name, target.name)
    return text ? [{
      actorId: actor.id, targetId: target.id, text, action: asStr(event.action), outcome: asStr(event.outcome),
      damage: asNum(event.damage), healing: asNum(event.healing), spirit: asNum(asMap(event.itemUse)?.spRecovery),
      collective: event.action === 'SPECIAL' && !event.power && event.outcome === 'SUCCESS' && !!event.damage,
    }] : []
  })
  return { round: asNum(battle.round), name: asStr(battle.encounterName), units, feedback, surveyed,
    logSize: log.length, lastAction, result: asStr(battle.result) }
}

/** 只在当前提交收到新日志时暂存动作前后的展示快照。 */
export type BattleView = NonNullable<ReturnType<typeof parseApBattle>>
export interface BattlePlayback { id: string; before: BattleView; after: BattleView }

/** 判断玩家是否已战败且生命耗尽。@param state 当前规则状态 */
export function isApDefeated(state: JsonMap | null): boolean {
  const battle = asMap(asMap(state?.systems)?.battle)
  return battle?.result === 'DEFEAT' && battle.active === false && asMap(state?.player)?.hpCurrent === 0
}

/** 从战斗中的玩家单位读取当前和最大 AP。
 * @param state 服务端返回的 AP 规则状态，可为空
 */
export function parseApBattlePoints(state: JsonMap | null): { current: number; max: number; base: number } | null {
  const battle = asMap(asMap(state?.systems)?.battle)
  if (battle?.active !== true) return null
  const player = asList(battle.combatants).map(asMap).find(unit => unit?.player === true)
  if (!player || typeof player.currentAp !== 'number' || typeof player.maxAp !== 'number') return null
  return { current: player.currentAp, max: player.maxAp, base: asNum(state?.baseBattleAp, player.maxAp) }
}

/** 从权威状态读取角色状态和当前战斗效果。
 * @param state 服务端 AP 状态，可为空
 */
export function parseApStatuses(state: JsonMap | null): string[] {
  const statuses: string[] = []
  const hungerLevel = asNum(asMap(state?.systems)?.hungerLevel)
  if (hungerLevel > 0) {
    const effect = hungerLevel === 3 ? ' · AP上限为0，不能接新任务' : hungerLevel === 2 ? ' · AP上限减半' : ''
    statuses.push(`饥饿lv${hungerLevel}${effect}`)
  }
  for (const entry of asList(asMap(state?.player)?.statusEffects)) {
    const effect = asMap(entry)
    const name = asStr(effect?.name)
    if (!name) continue
    const duration = asNum(effect?.duration)
    statuses.push([name, duration > 0 ? `剩 ${duration} 天` : '', asStr(effect?.penalty)].filter(Boolean).join(' · '))
  }
  const battle = asMap(asMap(state?.systems)?.battle)
  if (battle?.active !== true) return statuses
  const player = asList(battle.combatants).map(asMap).find(unit => unit?.player === true)
  return player ? statuses.concat(combatEffects(player)) : statuses
}

/** 为战况栏和角色侧栏生成一致的战斗效果说明。
 * @param unit 当前战斗快照中的参战单位
 */
function combatEffects(unit: JsonMap): string[] {
  const statuses: string[] = []
  if (unit.defending === true) statuses.push(unit.player ? '防御 · 下次行动前直接受击基础减免 ×2' : '防御 · 直接伤害减半')
  if (unit.dodging === true) statuses.push(unit.player ? '闪避中' : '闪避 · 35% 避开一次直接攻击')
  if (asNum(unit.guard) > 0) statuses.push(`防护 +${unit.guard}`)
  if (asNum(unit.exposedRounds) > 0) statuses.push('暴露 · 受击威力提高')
  for (const entry of asList(unit.statuses)) {
    const status = asMap(entry)
    const amount = asNum(status?.amount)
    const duration = asNum(status?.duration)
    if (status?.effect === 'poison') statuses.push(`中毒 · 行动前扣最大生命 ${amount}%，剩 ${duration} 次`)
    else if (status?.effect === 'vulnerability') statuses.push(`破绽 · 下次行动前直接受击基础减免 −${amount}`)
    else if (asStr(status?.name)) statuses.push(asStr(status?.name))
  }
  return statuses
}

/** 将统一背包转换为界面物品列表。
 * @param value 规则状态中的库存数组，可为空
 */
function parseItems(value: JsonValue | undefined): ItemView[] {
  return asList(value).map((entry) => {
    const item = asMap(entry)
    return {
      id: asStr(item?.id),
      name: asStr(item?.name),
      typeLabel: label(ITEM_TYPE_LABELS, asStr(item?.type)),
      damage: asStr(item?.damage),
      count: asNum(item?.count),
      effectHint: [asNum(asMap(item?.effects)?.hpRecovery) ? `恢复HP ${asNum(asMap(item?.effects)?.hpRecovery)}` : '',
        asNum(asMap(item?.effects)?.spRecovery) ? `恢复SP ${asNum(asMap(item?.effects)?.spRecovery)}` : '',
        asNum(asMap(item?.effects)?.supplyUnits) ? '提供1份补给' : '',
        asBool(asMap(item?.effects)?.clearStatuses) ? '清除状态' : '',
        asNum(item?.weaponDamageBonus) ? `伤害 +${asNum(item?.weaponDamageBonus)}` : '',
        asNum(item?.armorMitigationBonus) ? `减伤 +${asNum(item?.armorMitigationBonus)}` : ''].filter(Boolean).join(' · '),
    }
  }).filter((item) => item.name)
}

/** 从规则状态解析技能与法术（合并展示，法术加标签）。 */
/** @param state 规则状态根对象 */
export function parseAbilities(state: JsonMap | null): AbilityView[] {
  state = asMap(state?.player)
  if (!state) return []
  const read = (value: JsonValue, kindLabel: string): AbilityView[] => asList(value).map((entry) => {
    const ability = asMap(entry)
    return { name: asStr(ability?.name), kindLabel, effectHint: asStr(ability?.effectHint) || asStr(ability?.description) }
  }).filter((ability) => ability.name)
  return [...read(state.skills, '技能'), ...read(state.spells, '法术')]
}

/** 从规则状态解析 NPC 并按身份分组。 */
/** @param state 规则状态根对象 */
export function parseNpcGroups(state: JsonMap | null): NpcGroup[] {
  if (!state) return []
  const systems = asMap(state.systems)
  const npcs = asList(systems?.npcs).map((entry): NpcView | null => {
    const npc = asMap(entry)
    if (!npc) return null
    const name = asStr(npc.name).trim()
    if (!name) return null
    const statusKey = asStr(npc.status, 'ACTIVE')
    return {
      id: asStr(npc.npcId) || name,
      name,
      typeLabel: npcTypeLabel(npc.type),
      location: asStr(npc.location),
      relationship: asNum(npc.relationship),
      statusKey,
      statusLabel: label(NPC_STATUS_LABELS, statusKey),
      personality: asStr(npc.personality),
      canTrain: asBool(npc.canTrain),
      canCombat: asBool(npc.canCombat),
      sellsItems: asBool(npc.sellsItems),
      givesQuests: asBool(npc.givesQuests),
    }
  }).filter((npc): npc is NpcView => npc !== null)
  const groups = new Map<string, NpcGroup>()
  for (const npc of npcs) {
    const typeKey = npc.typeLabel
    const group = groups.get(typeKey) ?? { typeKey, typeLabel: typeKey, count: 0, npcs: [] }
    group.npcs.push(npc)
    groups.set(typeKey, group)
  }
  return [...groups.values()].map((group) => ({ ...group, count: group.npcs.length }))
}

/** 按阶段展示合同约定的物品，保留同名异效的区别。
 * @param value 某一阶段的奖励条目
 */
function rewardNames(value: JsonValue | undefined): string {
  return parseItems(value).map(item =>
    `${item.name} ×${item.count}${item.effectHint || item.damage ? '（' + (item.effectHint || item.damage) + '）' : ''}`
  ).join('、')
}

/** 从规则状态解析任务列表。 */
/** @param state 规则状态根对象 */
export function parseQuests(state: JsonMap | null): QuestView[] {
  if (!state) return []
  const systems = asMap(state.systems)
  const npcNames = new Map<string, string>()
  for (const entry of asList(systems?.npcs)) {
    const npc = asMap(entry)
    npcNames.set(asStr(npc?.npcId), asStr(npc?.name))
  }
  return asList(systems?.questLog).map((entry) => {
    const quest = asMap(entry)
    const statusKey = asStr(quest?.status, 'AVAILABLE')
    const reward = asMap(quest?.reward)
    const due = asMap(quest?.due)
    const periods: Record<string, string> = { morning: '上午', afternoon: '下午', evening: '晚上' }
    const days = asNum(quest?.deadlineDays)
    const failure = asStr(quest?.failureReason)
    return {
      id: asStr(quest?.questId),
      title: asStr(quest?.title) || asStr(quest?.questId),
      statusKey,
      statusLabel: failure === 'deadline_expired' ? '已逾期' : failure === 'abandoned' ? '已放弃' : label(QUEST_STATUS_LABELS, statusKey),
      region: asStr(quest?.region),
      giverName: npcNames.get(asStr(quest?.questGiverNpcId)) || '未知',
      goal: asStr(quest?.goal),
      handInInstructions: asStr(quest?.handInInstructions),
      deadline: due ? `第 ${asNum(due.day)} 天${periods[asStr(due.period)]}结束前` : days ? `自接取日起 ${days} 天（含当天）` : '无期限',
      advance: rewardNames(reward?.advance),
      completion: rewardNames(reward?.completion),
      experience: asNum(reward?.experience),
      accepted: !!quest?.accepted,
    }
  }).filter((quest) => quest.id)
}

/** 从规则状态与世界状态解析规则状态面板。 */
/** @param state 规则状态根对象 @param rulesetId 规则集标识 */
export function parseRules(state: JsonMap | null, rulesetId: string | null): RulesView {
  state = asMap(state?.player)
  const talent = asMap(state?.uniqueTalent)
  const talentName = asStr(talent?.name)
  const talentAwakened = asBool(talent?.awakened)
  return {
    difficultyLabel: label(DIFFICULTY_LABELS, asStr(state?.difficulty)),
    talentLabel: talentName ? `${talentName} · ${talentAwakened ? '已觉醒' : '未觉醒'}` : '无',
    rulesetLabel: rulesetId ? rulesetId.toUpperCase() : '纯叙事',
  }
}
