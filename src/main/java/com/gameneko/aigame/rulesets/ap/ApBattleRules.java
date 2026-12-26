package com.gameneko.aigame.rulesets.ap;

import com.fasterxml.jackson.databind.JsonNode;
import com.gameneko.aigame.rulesets.ap.ApContent.AbilityMechanic;
import com.gameneko.aigame.rulesets.ap.ApContent.AbilityDefinition;
import com.gameneko.aigame.rulesets.ap.ApContent.DifficultyDefinition;
import com.gameneko.aigame.rulesets.ap.ApContent.MonsterDefinition;
import com.gameneko.aigame.rulesets.ap.ApContent.MonsterTactics;
import com.gameneko.aigame.engine.RulesetResolution;
import com.gameneko.aigame.rulesets.ap.ApBattle.Combatant;
import com.gameneko.aigame.rulesets.ap.ApBattle.CombatStatus;

import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntSupplier;

import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApEvent;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.Ability;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.BattleAction;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.StartBattle;

/** 协调本场战斗的资格、AP、效果、轮转和奖励，不保存状态。 */
final class ApBattleRules {
    static final int RETREAT_COST = 2;
    static final int BASIC_ATTACK_COST = 2;
    private static final int REST_RECOVERY = 3;
    private static final String POISON = ApRulesetRuntime.POISON;
    private static final String VULNERABILITY = ApRulesetRuntime.VULNERABILITY;
    private static final int VULNERABILITY_LOSS = 2;
    private final JsonNode rules;
    private final IntSupplier poisonDuration;
    private final IntSupplier percentRoll;

    /** 创建本场规则服务。@param rules 已确认规则 @param poisonDuration 中毒时长随机源 */
    ApBattleRules(JsonNode rules, IntSupplier poisonDuration) {
        this(rules, poisonDuration, () -> ThreadLocalRandom.current().nextInt(1, 101));
    }

    /** 允许离线验证特殊行动判定的临界值。
     * @param rules 当前规则
     * @param poisonDuration 中毒时长抽取器
     * @param percentRoll 每次实际结算时返回一至一百的整数
     */
    ApBattleRules(JsonNode rules, IntSupplier poisonDuration, IntSupplier percentRoll) {
        this.rules = rules;
        this.poisonDuration = poisonDuration;
        this.percentRoll = percentRoll;
    }
    /** 校验玩家战斗意图。@param state 当前状态 @param action 战斗意图 @param content 素材规则 */
    void validate(ApState state, BattleAction action, ApContent content) { prepareBattleAction(state, action, true, content); }
    /** 完整计算玩家行动和自动轮转。@param state 当前状态 @param action 战斗意图 @param content 素材规则 */
    RulesetResolution<ApState, ApEvent> resolve(ApState state, BattleAction action, ApContent content) {
        return continueBattle(battleAction(state, action, prepareBattleAction(state, action, true, content), content), true, content);
    }
    /** 计算整数比例。@param value 基础值 @param percent 百分比 */
    private int scale(int value, int percent) { return Math.floorDiv(Math.multiplyExact(value, percent), 100); }
    /** 包装单个确认事件。@param state 新状态 @param event 确认事件 */
    private RulesetResolution<ApState, ApEvent> result(ApState state, ApEvent event) { return new RulesetResolution<>(state, List.of(event)); }
    /** 计算本次撤退的阻碍，供选项、模型与实际结算共用。@param state 玩家行动时的权威战斗状态 */
    static String retreatBlock(ApState state) {
        ApBattle.Combatant actor = state.battle().currentActor();
        String route = state.battle().retreatOpen() ? "" : "退路尚未确认畅通。";
        if (actor.currentAp() >= RETREAT_COST) return route;
        String ap = "行动点不足，撤退需要 " + RETREAT_COST + " AP。";
        if (actor.maxAp() > 0) return route + ap + "可选择战斗休息，敌方照常行动。";
        for (ApItem item : state.inventory()) {
            if (item.effects().supplyUnits() <= 0) continue;
            try {
                combatItemCost(state, actor, item.id());
                return route + ap + "饥饿lv3，休息只让过回合。可选择进食「" + item.name() + "」，占一回合，恢复上限后仍需休息。";
            } catch (IllegalArgumentException unavailable) {
                // 使用与实际进食一致的校验，跳过当前不能使用的条目。
            }
        }
        return route + ap + "饥饿lv3，背包无可用食品。让过回合不恢复 AP，敌方照常行动，可能战败。可查看历史记录。";
    }

    /** 准备战斗动作，一次性检查行动者、目标和模板资源消耗。
     * @param state 当前 AP 状态
     * @param action 待执行的类型化战斗动作
     * @param playerAction 是否由玩家发起；否则为引擎执行的敌方动作
     * @param content 本次战斗的已确认素材，可为空
     */
    private PreparedBattleAction prepareBattleAction(ApState state, BattleAction action, boolean playerAction, ApContent content) {
        ApBattle.Snapshot battle = state.battle();
        if (battle == null || !battle.active()) throw new IllegalArgumentException("没有进行中的战斗");
        ApBattle.Combatant actor = battle.currentActor();
        if (!actor.alive() || actor.player() != playerAction) throw new IllegalArgumentException("当前不是该行动者的回合");
        ApBattle.ActionKind kind = action.action();
        if (kind == null) throw new IllegalArgumentException("缺少战斗动作");
        if (playerAction && kind == ApBattle.ActionKind.WAIT) throw new IllegalArgumentException("待机仅供敌方使用");
        if (kind == ApBattle.ActionKind.SPECIAL && !ApManeuver.valueOf(action.abilityId()).unlocked(battle.surveyed())) {
            throw new IllegalArgumentException("请先观察战场，再使用这项特殊行动。");
        }
        Ability ability = kind == ApBattle.ActionKind.SKILL || kind == ApBattle.ActionKind.SPELL
                ? combatAbility(state, actor, action) : null;
        int cost = switch (kind) {
            case ATTACK, DEFEND, DODGE, INSPECT -> BASIC_ATTACK_COST;
            case RETREAT -> RETREAT_COST;
            case HEAVY -> 3;
            case ITEM -> combatItemCost(state, actor, action.itemId());
            case FOCUS, NARRATIVE -> 1;
            case SPECIAL -> ApManeuver.valueOf(action.abilityId()).cost;
            case REST, WAIT -> 0;
            case CHARGE -> Objects.requireNonNull(monsterTactics(content, actor)).chargeCost();
            case RELEASE -> Objects.requireNonNull(battle.tactics().get(actor.id()).pendingCharge()).releaseCost();
            case SPELL, SKILL -> Math.max(1, Objects.requireNonNull(ability).apCost());
        };
        if (kind == ApBattle.ActionKind.REST && actor.maxAp() > 0 && actor.currentAp() == actor.maxAp()) {
            throw new IllegalArgumentException("行动点已满，无需战斗休息");
        }
        if (kind == ApBattle.ActionKind.RETREAT) {
            if (!actor.player()) throw new IllegalArgumentException("仅玩家可撤退");
            String reason = retreatBlock(state);
            if (!reason.isEmpty()) throw new IllegalArgumentException(reason);
        }
        if (actor.currentAp() < cost) throw new IllegalArgumentException("行动点不足");
        if (ability != null && actor.sp() < ability.spCost()) throw new IllegalArgumentException("法力不足");

        ApBattle.Combatant target = null;
        boolean targetsOpponent = kind == ApBattle.ActionKind.SPECIAL || kind == ApBattle.ActionKind.ATTACK || kind == ApBattle.ActionKind.HEAVY
                || kind == ApBattle.ActionKind.INSPECT || kind == ApBattle.ActionKind.RELEASE
                || (ability != null && targetsOpponent(ability));
        if (targetsOpponent) {
            List<Combatant> opponents = battle.combatants().stream().filter(unit -> unit.player() != actor.player() && unit.alive()).toList();
            target = ability != null && (action.targetId() == null || action.targetId().isBlank()) && opponents.size() == 1
                    ? opponents.getFirst() : target(battle, action.targetId());
            if (target == null || target.player() == actor.player()) {
                throw new IllegalArgumentException("无效的战斗目标：" + action.targetId());
            }
            if (kind == ApBattle.ActionKind.INSPECT && !battle.canInspect(target.id())) {
                throw new IllegalArgumentException("已观察过该目标，待其受伤或改变战斗姿态后再复查。");
            }
        } else if (ability != null && action.targetId() != null && !action.targetId().isBlank()
                && !action.targetId().equals(actor.id())) {
            throw new IllegalArgumentException("该能力只能以自身为目标");
        }
        return new PreparedBattleAction(actor, target, ability, cost);
    }

    /** 返回能力是否指向战斗中的敌方单位。
     * @param ability 已学或解析了绑定模板的能力
     */
    static boolean targetsOpponent(Ability ability) {
        return switch (ability.mechanic().category()) {
            case DAMAGE, ATTACK_MODIFIER, DAMAGE_DEBUFF, DOT, DEBUFF -> true;
            default -> false;
        };
    }

    /** 校验战斗道具并计算消耗。仅在饥饿使上限归零时允许花一回合免AP进食。
     * @param state 当前 AP 状态
     * @param actor 当前行动者
     * @param itemId 当前背包条目的稳定标识
     */
    private static int combatItemCost(ApState state, ApBattle.Combatant actor, String itemId) {
        if (!actor.player()) throw new IllegalArgumentException("只有玩家可使用背包道具");
        ApItem item = ApItemUseRules.requireUsable(state.player().withVitality(actor.hp(), actor.sp()), itemId);
        return actor.maxAp() == 0 && item.effects().supplyUnits() > 0 ? 0 : 1;
    }

    /** 以已学实例标识确定能力，并按实例绑定的模板读取本次计算所需的参数。
     * @param state 当前 AP 角色状态
     * @param actor 本次行动者
     * @param action 指定技能实例及其施放类型的动作
     */
    private Ability combatAbility(ApState state, ApBattle.Combatant actor, BattleAction action) {
        Ability learned = findAbility(state, action.abilityId());
        if (learned == null) throw new IllegalArgumentException("未学习能力：" + action.abilityId());
        String expected = action.action() == ApBattle.ActionKind.SKILL ? "skill" : "spell";
        if (!expected.equals(learned.kind())) throw new IllegalArgumentException("施放动作与已学能力类别不符");
        Ability ability = learned;
        String templateId = learned.templateId();
        if (rules.isObject() || templateId != null) {
            if (templateId == null || templateId.isBlank()) throw new IllegalArgumentException("已学能力缺少 AP 模板绑定");
            AbilityDefinition definition = ApTemplateContent.ability(learned.id(), learned.name(), learned.description(),
                    rules.path(templateId), templateId);
            if (!expected.equals(definition.kind())) throw new IllegalArgumentException("绑定模板的能力类别已不匹配");
            ability = ApRulesetRuntime.learnedAbility(definition, templateId);
        }
        if (!"active".equals(ability.mechanic().activation())) throw new IllegalArgumentException("被动能力不可主动施放");
        if (ability.mechanic().oncePerCombat() && actor.usedAbilities().contains(ability.id())) {
            throw new IllegalArgumentException("该能力在当前战斗已使用");
        }
        return ability;
    }

    /** 按指定怪物素材生成战斗，若敌方先动则自动结算其行动。
     * @param state 当前 AP 状态
     * @param start 已校验的遭遇名称和怪物素材标识
     * @param content 包含已确认怪物素材的世界定义
     */
    RulesetResolution<ApState, ApEvent> startBattle(ApState state, StartBattle start, ApContent content) {
        List<Combatant> units = new ArrayList<>();
        units.add(playerCombatant(state));
        Map<String, ApBattle.Tactics> tactics = new HashMap<>();
        List<ApRulesetRuntime.Opponent> enemies = new ArrayList<>();
        enemies.add(new ApRulesetRuntime.Opponent(start.monsterId(), start.silhouette()));
        enemies.addAll(start.others());
        int serial = 0;
        for (ApRulesetRuntime.Opponent enemy : enemies) {
            String id = "enemy-" + ++serial;
            units.add(monsterCombatant(content.monsters().get(enemy.monsterId()), state.difficulty(),
                    serial == 1 ? start.loot() : List.of(), id, enemies.size() > 1 ? " · " + serial : ""));
            tactics.put(id, ApBattle.Tactics.initial(enemy.silhouette()));
        }
        units.sort(Comparator.comparingInt(Combatant::speed).reversed().thenComparing(Combatant::id));
        List<String> order = units.stream().map(Combatant::id).toList();
        ApBattle.Snapshot battle = new ApBattle.Snapshot(1, 0, order, units, List.of(), true,
                ApBattle.Result.ACTIVE, start.encounterName(), tactics, start.retreatOpen());
        List<ApEvent> encounters = units.stream().filter(unit -> !unit.player()).map(unit ->
                new ApEvent("battle_started", 1, "遭遇了「" + unit.name() + "」。"
                        + (start.retreatOpen() ? "已确认退路畅通。" : "尚未确认可用退路。"), "player", unit.id())).toList();
        return continueBattle(new RulesetResolution<>(state.withSystems(state.systems().withBattle(battle)), encounters), false, content);
    }

    /** 从唯一玩家状态建立本场战斗投影。
     * @param state 当前 AP 权威状态
     */
    private ApBattle.Combatant playerCombatant(ApState state) {
        int power = state.strength() + weaponDamage(state);
        int mitigation = Math.floorDiv(state.constitution(), 3) + armorMitigation(state);
        int baseAp = state.getBaseBattleAp();
        int maxAp = switch (state.systems().hungerLevel()) {
            case 3 -> 0;
            case 2 -> Math.max(1, baseAp / 2);
            default -> baseAp;
        };
        return new ApBattle.Combatant("player", state.characterName(), true, "", state.hpCurrent(), state.hpMax(), state.spCurrent(), state.spMax(), power, mitigation, state.dexterity() + state.level(), maxAp, maxAp, 0, 0, false, false, List.of(), 0, 0, List.of(), Set.of());
    }

    /** 按模板和难度生成执行普通攻击的怪物战斗单位。
     * @param monster 已确认的怪物素材数值
     * @param difficulty AP 难度标识
     * @param id 本场唯一单位标识
     * @param suffix 同场区分后缀
     * @param loot 本场固定掉落物品
     */
    private ApBattle.Combatant monsterCombatant(MonsterDefinition monster, String difficulty, List<ApItem> loot, String id, String suffix) {
        DifficultyDefinition preset = ApRulesetRuntime.difficultyPresets().get(difficulty);
        int hp = Math.max(1, scale(monster.maxHp(), preset.enemyHpMultiplierPercent()));
        int power = scale(monster.attackPower(), preset.enemyPowerMultiplierPercent());
        int ap = Math.max(BASIC_ATTACK_COST, scale(monster.maxAp(), preset.enemyApMultiplierPercent()));
        int xp = scale(10, preset.experienceMultiplierPercent());
        int copper = scale(1, preset.goldMultiplierPercent());
        return new ApBattle.Combatant(id, monster.name() + suffix, false, monster.id(), hp, hp, 0, 0,
                power, 0, 6, ap, ap, 0, 0, false, false, List.of(), xp, copper, loot, Set.of());
    }

    /** 应用已通过校验的战斗动作并记录实际效果。
     * @param state 当前 AP 状态
     * @param action 待执行的战斗动作
     * @param prepared 本次校验后的行动者、目标、模板能力与消耗
     * @param content 已确认的怪物素材，可为空
     */
    private RulesetResolution<ApState, ApEvent> battleAction(ApState state, BattleAction action,
                                                            PreparedBattleAction prepared, ApContent content) {
        ApBattle.Snapshot battle = state.battle();
        ApBattle.ActionKind kind = action.action();
        ApBattle.Combatant actor = prepared.actor();
        ApBattle.Combatant target = prepared.target();
        String enemyId = actor.player() ? (target == null ? "" : target.id()) : actor.id();
        Map<String, ApBattle.Tactics> byEnemy = new HashMap<>(battle.tactics());
        ApBattle.Tactics tactics = byEnemy.get(enemyId);
        Ability ability = prepared.ability();
        List<ApBattle.Combatant> values = new ArrayList<>(battle.combatants());
        int cost = prepared.apCost();
        int spCost = ability == null ? 0 : ability.spCost();
        int guardBefore = actor.guard();
        int powerUsed = 0;
        int apRestored = 0;
        int damage = 0;
        int hpRestored = 0;
        ApItemUseReceipt itemUse = null;
        int spRestored = 0;
        String outcome = "";
        String effect = "";
        String eventType = "battle_action";
        String detail = "";
        List<ApEvent> statusEvents = new ArrayList<>();
        if (kind == ApBattle.ActionKind.SPECIAL) {
            ApManeuver maneuver = ApManeuver.valueOf(action.abilityId());
            int roll = percentRoll.getAsInt();
            boolean success = roll <= maneuver.chance;
            outcome = success ? "SUCCESS" : "FAILURE";
            effect = maneuver.title;
            detail = "成功率 " + maneuver.chance + "%，掷出 " + roll + (success ? "，成功。" : "，失手。");
            actor = actor.withAp(actor.currentAp() - cost);
            values = replace(values, actor);
            if (maneuver == ApManeuver.FINISH && success) {
                for (Combatant enemy : battle.combatants()) {
                    if (enemy.player() || !enemy.alive()) continue;
                    damage += enemy.hp();
                    values = replace(values, applyDirectHit(enemy, new DamageResult(enemy.hp(), "HIT", ""), enemy.hp()));
                }
                detail += "击败全部敌人，合计造成 " + damage + " 点伤害。";
            } else {
                powerUsed = scale(actor.power(), success ? maneuver.power : maneuver.miss);
                if (powerUsed > 0) {
                    DamageResult hit = damage(powerUsed, target);
                    damage = Math.min(target.hp(), hit.damage());
                    detail += hit.description();
                    if ("DODGE".equals(hit.outcome())) outcome = "DODGE";
                    values = replace(values, applyDirectHit(target, hit, damage));
                }
                detail += "对「" + target.name() + "」造成 " + damage + " 点伤害。";
            }
        } else if (kind == ApBattle.ActionKind.ATTACK || kind == ApBattle.ActionKind.HEAVY || kind == ApBattle.ActionKind.RELEASE) {
            int power = switch (kind) {
                case HEAVY -> scale(actor.power(), 150);
                case RELEASE -> scale(actor.power(), tactics.pendingCharge().powerPercent());
                default -> actor.power();
            };
            powerUsed = power;
            DamageResult hit = damage(power, target);
            int appliedDamage = hit.damage();
            outcome = hit.outcome();
            if (kind == ApBattle.ActionKind.ATTACK && actor.player() && appliedDamage > 0 && tactics.weakness() == ApBattle.Weakness.READY) {
                tactics = tactics.withWeakness(ApBattle.Weakness.SPENT);
                appliedDamage = scale(appliedDamage, 150);
                outcome = "CRITICAL";
                eventType = "battle_critical";
                detail = "命中了已识别的弱点，触发暴击。";
            }
            if (kind == ApBattle.ActionKind.RELEASE) {
                tactics = tactics.withCharge(null);
                eventType = "battle_charge_released";
            }
            damage = Math.min(target.hp(), appliedDamage);
            detail += hit.description();
            target = applyDirectHit(target, hit, damage);
            MonsterDefinition monster = !actor.player() && content != null ? content.monsters().get(actor.monsterType()) : null;
            if (!actor.player() && kind == ApBattle.ActionKind.ATTACK && damage > 0 && target.alive()
                    && monster != null && monster.poisonous()) {
                target = applyStrikeStatus(state, actor, target, POISON, statusEvents);
            }
            actor = actor.update(actor.hp(), actor.sp(), actor.power(), actor.mitigation(), actor.currentAp() - cost, actor.guard(), action.action() == ApBattle.ActionKind.HEAVY ? 1 : actor.exposedRounds(), actor.defending(), actor.dodging(), actor.statuses(), actor.usedAbilities());
            values = replace(replace(values, actor), target);
        } else if (action.action() == ApBattle.ActionKind.DEFEND) {
            actor = actor.update(actor.hp(), actor.sp(), actor.power(), actor.mitigation(), actor.currentAp() - cost,
                    actor.guard(), actor.exposedRounds(), true, false, actor.statuses(), actor.usedAbilities());
            values = replace(values, actor);
            detail = actor.player() ? "至下次自身行动前，直接受击基础减免翻倍。" : "至下次自身行动前，直接伤害减半。";
        } else if (kind == ApBattle.ActionKind.WAIT) {
            detail = "保持警戒，本轮没有攻击或恢复。";
        } else if (kind == ApBattle.ActionKind.REST) {
            apRestored = Math.min(REST_RECOVERY, actor.maxAp() - actor.currentAp());
            actor = actor.withAp(actor.currentAp() + apRestored);
            values = replace(values, actor);
            eventType = "battle_rest";
            if (!actor.player() && tactics.pendingCharge() != null) {
                tactics = tactics.withCharge(null);
                detail = "行动点不足，取消蓄势。";
            }
            detail += actor.maxAp() == 0 ? "饥饿lv3，休息让过本回合，AP仍为0/0。"
                    : "休息恢复了 " + apRestored + " 点行动点。";
        } else if (kind == ApBattle.ActionKind.INSPECT) {
            MonsterTactics known = monsterTactics(content, target);
            actor = actor.withAp(actor.currentAp() - cost);
            values = replace(values, actor);
            eventType = "battle_inspected";
            boolean found = known != null && !known.weaknessHint().isBlank();
            if (found && tactics.weakness() == ApBattle.Weakness.UNSEEN) {
                tactics = tactics.withWeakness(ApBattle.Weakness.READY);
                detail = known.weaknessHint() + "下一次命中的普通攻击将触发一次弱点暴击。";
            } else if (!found) {
                detail = "没有发现可利用的弱点。";
            }
            if (!battle.surveyed()) detail += "已观察整个战场，本场可使用险攻，情境合适时还可决胜。";
            ApBattle.PendingCharge pending = tactics.pendingCharge();
            detail += pending != null
                    ? "已识别蓄势：第 " + pending.releaseRound() + " 轮敌方行动时将尝试扑击。" + pending.cue()
                    : "当前未发现蓄势。" + (known == null ? "" : known.attackHabit());
        } else if (kind == ApBattle.ActionKind.CHARGE) {
            MonsterTactics known = Objects.requireNonNull(monsterTactics(content, actor));
            int releaseRound = Math.addExact(battle.round(), 1);
            tactics = tactics.withCharge(new ApBattle.PendingCharge(releaseRound, known.releaseCost(),
                    known.releasePowerPercent(), known.chargeCue()));
            actor = actor.withAp(actor.currentAp() - cost);
            values = replace(values, actor);
            eventType = "battle_charge";
            detail = known.chargeCue() + "已开始蓄势，将在第 " + releaseRound + " 轮的敌方回合尝试扑击。";
        } else if (kind == ApBattle.ActionKind.NARRATIVE || kind == ApBattle.ActionKind.RETREAT) {
            actor = actor.withAp(actor.currentAp() - cost);
            values = replace(values, actor);
            if (kind == ApBattle.ActionKind.RETREAT) {
                eventType = "battle_retreated";
                outcome = "ESCAPED";
                detail = "已成功撤出本场战斗。";
            }
        } else if (action.action() == ApBattle.ActionKind.DODGE) {
            actor = actor.update(actor.hp(), actor.sp(), actor.power(), actor.mitigation(), actor.currentAp() - cost,
                    actor.guard(), actor.exposedRounds(), false, true, actor.statuses(), actor.usedAbilities());
            values = replace(values, actor);
            detail = "进入闪避姿态，至下次自身行动前可尝试避开一次直接攻击。";
        } else if (action.action() == ApBattle.ActionKind.FOCUS) {
            spRestored = Math.min(2, actor.maxSp() - actor.sp());
            actor = actor.update(actor.hp(), actor.sp() + spRestored, actor.power(), actor.mitigation(), actor.currentAp() - cost, actor.guard(), actor.exposedRounds(), actor.defending(), actor.dodging(), actor.statuses(), actor.usedAbilities());
            values = replace(values, actor);
        } else if (action.action() == ApBattle.ActionKind.ITEM) {
            ApItemUseRules.Result used = ApItemUseRules.use(state.player().withVitality(actor.hp(), actor.sp()), action.itemId());
            effect = used.item().name();
            hpRestored = used.hp();
            spRestored = used.sp();
            detail = used.description(state.systems());
            itemUse = used.receipt();
            List<ApBattle.CombatStatus> statuses = used.item().effects().clearStatuses() ? List.of() : actor.statuses();
            actor = actor.update(used.player().hpCurrent(), used.player().spCurrent(), actor.power(), actor.mitigation(),
                    actor.currentAp() - cost, actor.guard(), actor.exposedRounds(), actor.defending(), actor.dodging(), statuses, actor.usedAbilities());
            state = state.withPlayer(used.player());
            if (used.item().effects().supplyUnits() > 0) {
                state = state.withSystems(state.systems().satisfyMeal());
                actor = actor.withApLimit(state.getBaseBattleAp());
            }
            values = replace(values, actor);
        } else if (ability != null) {
            AbilityMechanic mechanic = ability.mechanic();
            Set<String> usedAbilities = new HashSet<>(actor.usedAbilities());
            if (mechanic.oncePerCombat()) usedAbilities.add(ability.id());
            List<ApBattle.CombatStatus> statuses = new ArrayList<>(actor.statuses());
            int nextGuard = actor.guard();
            int nextHp = actor.hp();
            switch (mechanic.category()) {
                case DAMAGE, ATTACK_MODIFIER, DAMAGE_DEBUFF, DOT -> {
                    int basePower = ability.templateId() != null || ability.power() > 0 ? ability.power()
                            : mechanic.power() > 0 ? mechanic.power() : actor.power();
                    int power = scale(basePower, mechanic.powerMultiplierPercent());
                    if (mechanic.category() == AbilityMechanic.Category.ATTACK_MODIFIER && mechanic.powerMultiplierPercent() == 100) power = scale(actor.power(), 150);
                    powerUsed = power;
                    DamageResult hit = damage(power, target);
                    damage = Math.min(target.hp(), hit.damage()); outcome = hit.outcome();
                    detail += hit.description();
                    target = applyDirectHit(target, hit, damage);
                    if (damage > 0 && target.alive() && (POISON.equals(mechanic.effect()) || VULNERABILITY.equals(mechanic.effect()))) {
                        target = applyStrikeStatus(state, actor, target, mechanic.effect(), statusEvents);
                    } else if (damage > 0 && target.alive()
                            && (mechanic.category() == AbilityMechanic.Category.DAMAGE_DEBUFF || mechanic.category() == AbilityMechanic.Category.DOT)) {
                        String statusEffect = mechanic.effect().isBlank() ? "hp_drain" : mechanic.effect();
                        List<ApBattle.CombatStatus> targetStatuses = new ArrayList<>(target.statuses());
                        targetStatuses.add(new ApBattle.CombatStatus(ability.name(), statusEffect, mechanic.amount(), Math.max(1, mechanic.duration())));
                        target = target.update(target.hp(), target.sp(), target.power(), target.mitigation(), target.currentAp(), target.guard(), target.exposedRounds(), target.defending(), target.dodging(), targetStatuses, target.usedAbilities());
                    }
                    values = replace(values, target);
                    if (mechanic.activation().equals("active") && mechanic.category() == AbilityMechanic.Category.ATTACK_MODIFIER) actor = actor.update(actor.hp(), actor.sp(), actor.power(), actor.mitigation(), actor.currentAp(), actor.guard(), 1, actor.defending(), actor.dodging(), statuses, usedAbilities);
                }
                case HEAL, SELF_HEAL -> {
                    hpRestored = Math.min(mechanic.healAmount(), actor.maxHp() - actor.hp());
                    nextHp += hpRestored;
                    if (mechanic.clearStatuses()) statuses.clear();
                }
                case DEBUFF -> {
                    List<ApBattle.CombatStatus> targetStatuses = new ArrayList<>(target.statuses());
                    String statusEffect = mechanic.effect().isBlank() ? "exposed" : mechanic.effect();
                    if (statusEffect.endsWith("_drain") && statusEffect.startsWith("mitigation")) {
                        int applied = Math.min(target.mitigation(), mechanic.amount());
                        target = target.update(target.hp(), target.sp(), target.power(), target.mitigation() - applied, target.currentAp(), target.guard(), target.exposedRounds(), target.defending(), target.dodging(), targetStatuses, target.usedAbilities());
                        statusEffect = "mitigation_restore";
                        targetStatuses.add(new ApBattle.CombatStatus(ability.name(), statusEffect, applied, Math.max(1, mechanic.duration())));
                    } else targetStatuses.add(new ApBattle.CombatStatus(ability.name(), statusEffect, mechanic.amount(), Math.max(1, mechanic.duration())));
                    target = target.update(target.hp(), target.sp(), target.power(), target.mitigation(), target.currentAp(), target.guard(), target.exposedRounds(), target.defending(), target.dodging(), targetStatuses, target.usedAbilities());
                    values = replace(values, target);
                }
                case SELF_BUFF -> {
                    if ("guard".equals(mechanic.buffStat())) nextGuard += mechanic.buffAmount();
                    statuses.add(new ApBattle.CombatStatus(ability.name(), "barrier", mechanic.buffAmount(), Math.max(1, mechanic.duration())));
                }
                default -> { }
            }
            actor = actor.update(nextHp, actor.sp() - spCost, actor.power(), actor.mitigation(), actor.currentAp() - cost, nextGuard,
                    actor.exposedRounds(), actor.defending(), actor.dodging(), statuses, usedAbilities);
            values = replace(values, actor);
            effect = ability.name();
            if (outcome.isBlank()) outcome = "ABILITY";
        }
        String targetId = target == null ? actor.id() : target.id();
        ApBattle.BattleEvent event = new ApBattle.BattleEvent(battle.round(), actor.id(), action.action(), targetId,
                cost, spCost, powerUsed, damage, hpRestored, outcome, effect, itemUse);
        List<ApBattle.BattleEvent> log = new ArrayList<>(battle.log());
        log.add(event);
        ApBattle.Result result = kind == ApBattle.ActionKind.RETREAT ? ApBattle.Result.ESCAPED : battleResult(values);
        if (tactics != null) byEnemy.put(enemyId, tactics);
        ApBattle.Snapshot nextBattle = battle.with(battle.round(), battle.turnIndex(), values, log,
                result == ApBattle.Result.ACTIVE, result, byEnemy);
        ApState next = state.withVitality(playerHp(values, state.hpCurrent()), playerSp(values, state.spCurrent()))
                .withSystems(state.systems().withBattle(nextBattle));
        int guard = actor.guard() - guardBefore;
        String actionName = switch (action.action()) {
            case ATTACK -> "普通攻击";
            case DEFEND -> "防御";
            case DODGE -> "闪避";
            case WAIT -> "待机";
            case NARRATIVE -> "叙事行动";
            case SPECIAL -> effect;
            case REST -> "战斗休息";
            case INSPECT -> "战术观察";
            case CHARGE -> "蓄势";
            case RELEASE -> "扑击";
            case RETREAT -> "撤退";
            case SKILL, SPELL, ITEM -> effect;
            default -> action.action().name().toLowerCase(Locale.ROOT);
        };
        String description = actor.name() + "使用「" + actionName + "」，消耗 " + cost + " 点行动力、" + spCost + " 点法力。" + detail;
        if (kind != ApBattle.ActionKind.SPECIAL && target != null && !outcome.isBlank()) description += "对「" + target.name() + "」造成 " + damage + " 点伤害。";
        if (hpRestored > 0) description += "恢复 " + hpRestored + " 点生命。";
        if (spRestored > 0) description += "恢复 " + spRestored + " 点法力。";
        if (guard > 0) description += "获得 " + guard + " 点护盾。";
        if (result == ApBattle.Result.VICTORY) description += "敌方已被击败。";
        if (result == ApBattle.Result.DEFEAT) description += "玩家已被击败。";
        long amount = kind == ApBattle.ActionKind.REST ? apRestored
                : target != null ? damage : Math.max(hpRestored + spRestored, guard);
        List<ApEvent> confirmed = new ArrayList<>();
        confirmed.add(new ApEvent(eventType, amount, 0, description, actor.id(), targetId, itemUse));
        confirmed.addAll(statusEvents);
        return new RulesetResolution<>(next, confirmed);
    }

    /** 结算直接命中并消耗破绽，防御持续到自身行动前。
     * @param target 受击目标
     * @param hit 直接攻击的判定
     * @param damage 实际生命损失
     */
    private static Combatant applyDirectHit(Combatant target, DamageResult hit, int damage) {
        boolean landed = !"DODGE".equals(hit.outcome());
        List<CombatStatus> statuses = landed ? target.statuses().stream()
                .filter(status -> !VULNERABILITY.equals(status.effect())).toList() : target.statuses();
        return target.update(target.hp() - damage, target.sp(), target.power(), target.mitigation(), target.currentAp(),
                target.guard(), target.exposedRounds(), target.defending(), false, statuses, target.usedAbilities());
    }

    /** 对存活且刚被命中的目标施加单份破绽或中毒。
     * @param state 当前 AP 角色状态，提供本局难度
     * @param actor 施加状态的战斗单位
     * @param target 被命中的存活目标
     * @param effect 稳定的破绽或中毒标识
     * @param events 累积待返回的状态确认事件
     */
    private Combatant applyStrikeStatus(ApState state, Combatant actor, Combatant target, String effect,
                                       List<ApEvent> events) {
        boolean poison = POISON.equals(effect);
        int amount = poison ? ApRulesetRuntime.difficultyPresets().get(state.difficulty()).poisonPercent() : VULNERABILITY_LOSS;
        int ticks = poison ? poisonDuration.getAsInt() : 2;
        int duration = target.statuses().stream().filter(status -> effect.equals(status.effect()))
                .mapToInt(CombatStatus::duration).max().orElse(0);
        int remaining = Math.max(ticks, duration);
        String name = poison ? "中毒" : "破绽";
        List<CombatStatus> statuses = new ArrayList<>(target.statuses());
        statuses.removeIf(status -> effect.equals(status.effect()));
        statuses.add(new CombatStatus(name, effect, amount, remaining));
        String detail = poison ? "，每次行动前扣最大生命的 " + amount + "%，剩 " + remaining + " 次。" : "，下次直接受击减免降低 " + amount + " 点。";
        events.add(new ApEvent(poison ? "battle_poison_applied" : "battle_vulnerability_applied", remaining,
                "「" + target.name() + "」获得" + name + detail, actor.id(), target.id()));
        return target.withStatuses(statuses);
    }

    /** 查询战斗单位是否持有指定的状态。
     * @param unit 当前战斗单位
     * @param effect 状态稳定标识
     */
    private static boolean hasStatus(Combatant unit, String effect) {
        return unit.statuses().stream().anyMatch(status -> effect.equals(status.effect()));
    }

    /** 自动轮转到玩家下一次行动，或在当前结算内发放胜利奖励。
     * @param initial 开战或单次玩家行动后的状态和确认事件
     * @param playerActed 是否已消耗当前玩家回合的行动机会
     * @param content 已确认的怪物素材，可为空
     */
    private RulesetResolution<ApState, ApEvent> continueBattle(RulesetResolution<ApState, ApEvent> initial,
                                                               boolean playerActed, ApContent content) {
        ApState state = initial.nextState();
        List<ApEvent> events = new ArrayList<>(initial.events());
        if (playerActed && state.battle().active()) {
            RulesetResolution<ApState, ApEvent> turn = advanceBattle(state);
            state = turn.nextState();
            events.addAll(turn.events());
        }
        while (state.battle().active() && !state.battle().currentActor().player()) {
            BattleAction action = enemyAction(state.battle(), content);
            RulesetResolution<ApState, ApEvent> acted = battleAction(state, action,
                    prepareBattleAction(state, action, false, content), content);
            state = acted.nextState();
            events.addAll(acted.events());
            if (state.battle().active()) {
                RulesetResolution<ApState, ApEvent> turn = advanceBattle(state);
                state = turn.nextState();
                events.addAll(turn.events());
            }
        }
        if (!state.battle().active() && state.battle().result() != ApBattle.Result.ESCAPED) {
            RulesetResolution<ApState, ApEvent> settled = settleBattle(state);
            state = settled.nextState();
            events.addAll(settled.events());
        }
        return new RulesetResolution<>(state, events);
    }

    /** 优先兑现蓄势、检查蓄势资格和行动点，再根据本轮攻防选择敌方唯一行动。
     * @param battle 当前由存活敌方行动的战斗快照
     * @param content 已确认的怪物素材，可为空
     */
    private BattleAction enemyAction(ApBattle.Snapshot battle, ApContent content) {
        ApBattle.Combatant actor = battle.currentActor();
        ApBattle.PendingCharge pending = battle.tactics().get(actor.id()).pendingCharge();
        if (pending != null) {
            return actor.currentAp() >= pending.releaseCost()
                    ? new BattleAction(ApBattle.ActionKind.RELEASE, "player", "", "")
                    : new BattleAction(ApBattle.ActionKind.REST, "", "", "");
        }
        MonsterTactics known = monsterTactics(content, actor);
        if (known != null && !battle.tactics().get(actor.id()).chargeUsed()
                && 100L * actor.hp() <= (long) known.chargeHpPercent() * actor.maxHp()
                && actor.currentAp() >= known.chargeCost() + known.releaseCost()) {
            return new BattleAction(ApBattle.ActionKind.CHARGE, "", "", "");
        }
        if (actor.currentAp() < BASIC_ATTACK_COST) return new BattleAction(ApBattle.ActionKind.REST, "", "", "");

        // 有同伴已经出手，或交锋后自身刚受伤时，才考虑放缓攻势。
        boolean covered = false;
        boolean hit = false;
        for (ApBattle.BattleEvent event : battle.log().reversed()) {
            if (event.actorId().equals(actor.id())) break;
            if ("player".equals(event.actorId())) {
                hit = actor.id().equals(event.targetId()) && event.damage() > 0;
                break;
            }
            if (event.round() == battle.round() && (event.action() == ApBattle.ActionKind.ATTACK
                    || event.action() == ApBattle.ActionKind.RELEASE)) covered = true;
        }
        if (covered || (hit && battle.round() > 1)) {
            int roll = percentRoll.getAsInt();
            if (roll <= 10) return new BattleAction(ApBattle.ActionKind.WAIT, "", "", "");
            if (roll <= 25) return new BattleAction(ApBattle.ActionKind.DODGE, "", "", "");
            if (roll <= 45) return new BattleAction(ApBattle.ActionKind.DEFEND, "", "", "");
        }
        return new BattleAction(ApBattle.ActionKind.ATTACK, "player", "", "");
    }

    /** 读取当前怪物素材配置的战术规则。
     * @param content 已确认的素材集合，可为空
     * @param enemy 本场的敌方单位
     */
    private MonsterTactics monsterTactics(ApContent content, ApBattle.Combatant enemy) {
        MonsterDefinition monster = content == null ? null : content.monsters().get(enemy.monsterType());
        return monster == null ? null : monster.tactics();
    }

    /** 检查行动前状态结算后是否仍能行动。@param units 最新单位列表 @param id 单位标识 */
    private boolean alive(List<Combatant> units, String id) {
        return units.stream().anyMatch(unit -> unit.id().equals(id) && unit.alive());
    }

    /** 推进到下一个存活单位，处理轮次效果并保留剩余 AP。
     * @param state 当前 AP 状态
     */
    private RulesetResolution<ApState, ApEvent> advanceBattle(ApState state) {
        ApBattle.Snapshot battle = state.systems().battle();
        int next = battle.turnIndex(); int round = battle.round();
        List<ApEvent> events = new ArrayList<>();
        List<Combatant> refreshed = new ArrayList<>(battle.combatants());
        ApBattle.Result outcome;
        do {
            next = (next + 1) % battle.turnOrder().size();
            boolean newRound = next == 0;
            if (newRound) round++;
            String selected = battle.turnOrder().get(next);
            for (Combatant unit : List.copyOf(refreshed)) {
                if (unit.alive()) refreshed = replace(refreshed, tickCombatant(unit, newRound, unit.id().equals(selected), events));
            }
            outcome = battleResult(refreshed);
        } while (outcome == ApBattle.Result.ACTIVE && !alive(refreshed, battle.turnOrder().get(next)));
        boolean active = outcome == ApBattle.Result.ACTIVE;
        ApBattle.Snapshot snapshot = battle.with(round, next, refreshed, battle.log(), active, outcome, battle.tactics());
        ApState updated = state.withVitality(playerHp(refreshed, state.hpCurrent()), playerSp(refreshed, state.spCurrent()))
                .withSystems(state.systems().withBattle(snapshot));
        if (!active) {
            events.add(new ApEvent(outcome == ApBattle.Result.VICTORY ? "battle_victory" : "battle_defeat", 0,
                    outcome == ApBattle.Result.VICTORY ? "敌方已被击败。" : "玩家已被击败。", "", ""));
            return new RulesetResolution<>(updated, events);
        }
        ApBattle.Combatant actor = snapshot.currentActor();
        events.add(new ApEvent("battle_turn", round, "第 " + round + " 轮，轮到「" + actor.name() + "」行动。",
                actor.id(), ""));
        return new RulesetResolution<>(updated, events);
    }

    /** 确认战斗结束并结算一次战利奖励。
     * @param state 当前 AP 状态
     */
    private RulesetResolution<ApState, ApEvent> settleBattle(ApState state) {
        ApBattle.Snapshot battle = state.battle();
        if (battle.result() == ApBattle.Result.VICTORY) {
            long xp = battle.combatants().stream().filter(c -> !c.player()).mapToLong(ApBattle.Combatant::experienceReward).sum();
            long copper = battle.combatants().stream().filter(c -> !c.player()).mapToLong(ApBattle.Combatant::copperReward).sum();
            ApPlayer rewarded = state.player().withInventory(state.player().inventory().addAll(ApInventory.supplies(copper, 0, 0).items()));
            ApState next = state.withPlayer(xp > 0 ? rewarded.gainExperience(xp) : rewarded);
            List<ApEvent> events = new ArrayList<>();
            for (ApItem loot : battle.combatants().stream().filter(c -> !c.player()).flatMap(c -> c.lootItems().stream()).toList()) {
                next = next.withPlayer(next.player().withInventory(next.player().inventory().add(new ApItem(null, loot.name(), loot.type(), loot.count(), loot.effects(), loot.damage(), loot.weaponDamageBonus(), loot.armorMitigationBonus()))));
                ApItem merged = next.inventory().stream().filter(item -> item.sameKind(loot)).findFirst().orElseThrow();
                events.add(new ApEvent("battle_loot", loot.count(), "获得「" + loot.name() + "」×" + loot.count() + "（ID：" + merged.id() + "）。", "player", merged.id()));
            }
            events.add(new ApEvent("battle_settled", xp, "战斗获胜，获得 " + xp + " 点经验和 " + copper + " 枚铜币。", "player", ""));
            return new RulesetResolution<>(next, events);
        }
        return result(state, new ApEvent("battle_settled", 0, "战斗已结束，未获得胜利奖励。", "player", ""));
    }

    /** 根据存活阵营判定战斗是否结束。
     * @param combatants 当前参战者列表
     */
    private ApBattle.Result battleResult(List<ApBattle.Combatant> combatants) {
        boolean playerAlive = combatants.stream().anyMatch(c -> c.player() && c.alive());
        boolean enemiesAlive = combatants.stream().anyMatch(c -> !c.player() && c.alive());
        return !playerAlive ? ApBattle.Result.DEFEAT : !enemiesAlive ? ApBattle.Result.VICTORY : ApBattle.Result.ACTIVE;
    }

    /** 根据攻击威力和目标防御状态计算伤害。
     * @param power 本次实际攻击威力
     * @param target 受到攻击的存活战斗单位
     */
    private DamageResult damage(int power, ApBattle.Combatant target) {
        if (target.dodging() && (target.player() ? target.speed() >= power : percentRoll.getAsInt() <= 35)) {
            return new DamageResult(0, "DODGE", "「" + target.name() + "」闪避成功。");
        }
        boolean vulnerable = hasStatus(target, VULNERABILITY);
        int base = Math.max(0, target.mitigation() - (vulnerable ? VULNERABILITY_LOSS : 0));
        int mitigation = base * (target.player() && target.defending() ? 2 : 1) + target.guard();
        String description = vulnerable ? "命中破绽，基础减免降低 " + (target.mitigation() - base) + " 点。" : "";
        if (target.player() && target.defending()) description += "防御使基础减免从 " + base + " 翻倍至 " + base * 2 + "，持续至下次行动前。";
        int effectivePower = target.exposedRounds() > 0 ? scale(power, 150) : power;
        int value = Math.max(1, effectivePower - mitigation);
        boolean overwhelm = mitigation > 0 && effectivePower > mitigation * 3;
        if (overwhelm) value = Math.multiplyExact(value, 2);
        if (!target.player() && target.defending()) {
            value = Math.max(1, value / 2);
            description += "敌方防御使直接伤害减半，最低为1点。";
        }
        return new DamageResult(value, overwhelm ? "OVERWHELM" : "HIT", description);
    }

    /** 推进状态效果，轮到该单位时清除上一行动保留的防御姿态。
     * @param combatant 当前战斗单位
     * @param newRound 是否开始新的战斗轮次
     * @param active 是否轮到该单位行动
     * @param events 累积的战斗确认事件
     */
    private ApBattle.Combatant tickCombatant(ApBattle.Combatant combatant, boolean newRound, boolean active, List<ApEvent> events) {
        int hp = combatant.hp();
        int ap = combatant.currentAp();
        int mitigation = combatant.mitigation();
        int exposed = Math.max(0, combatant.exposedRounds() - (newRound ? 1 : 0));
        List<ApBattle.CombatStatus> statuses = new ArrayList<>();
        if (active && combatant.defending()) {
            events.add(new ApEvent("battle_defense_expired", 0,
                    "「" + combatant.name() + "」的防御姿态已结束。", combatant.id(), combatant.id()));
        }
        for (ApBattle.CombatStatus status : combatant.statuses()) {
            if (POISON.equals(status.effect()) || VULNERABILITY.equals(status.effect())) {
                if (!active) {
                    statuses.add(status);
                    continue;
                }
                int remaining = status.duration() - 1;
                if (POISON.equals(status.effect())) {
                    int damage = Math.min(hp, Math.max(1, (int) ((long) combatant.maxHp() * status.amount() / 100)));
                    hp -= damage;
                    events.add(new ApEvent("battle_poison_tick", damage,
                            "「" + combatant.name() + "」在行动前受到 " + damage + " 点毒伤，剩 " + remaining + " 次。",
                            combatant.id(), combatant.id()));
                } else if (remaining == 0) {
                    events.add(new ApEvent("battle_vulnerability_expired", 0,
                            "「" + combatant.name() + "」的破绽已消失。", combatant.id(), combatant.id()));
                }
                if (remaining > 0) statuses.add(new CombatStatus(status.name(), status.effect(), status.amount(), remaining));
                continue;
            }
            int nextDuration = status.duration() > 0 && newRound ? status.duration() - 1 : status.duration();
            if (newRound && "hp_drain".equals(status.effect())) hp = Math.max(0, hp - status.amount());
            if (newRound && "ap_drain".equals(status.effect())) ap = Math.max(0, ap - status.amount());
            if (newRound && "mitigation_restore".equals(status.effect()) && nextDuration <= 0) mitigation += status.amount();
            if (nextDuration != 0) statuses.add(new ApBattle.CombatStatus(status.name(), status.effect(), status.amount(), nextDuration));
        }
        return combatant.update(hp, combatant.sp(), combatant.power(), mitigation, ap,
                newRound && combatant.guard() > 0 ? Math.max(0, combatant.guard() - 1) : combatant.guard(), exposed,
                !active && combatant.defending(), !active && combatant.dodging(), statuses, combatant.usedAbilities());
    }

    /** 从参战者中读取玩家生命。
     * @param combatants 当前参战者列表
     * @param fallback 不存在玩家投影时的回退数值
     */
    private int playerHp(List<ApBattle.Combatant> combatants, int fallback) { return combatants.stream().filter(ApBattle.Combatant::player).mapToInt(ApBattle.Combatant::hp).findFirst().orElse(fallback); }

    /** 从参战者中读取玩家法力。
     * @param combatants 当前参战者列表
     * @param fallback 不存在玩家投影时的回退数值
     */
    private int playerSp(List<ApBattle.Combatant> combatants, int fallback) { return combatants.stream().filter(ApBattle.Combatant::player).mapToInt(ApBattle.Combatant::sp).findFirst().orElse(fallback); }

    /** 按稳定标识查找存活战斗目标。
     * @param battle 当前战斗快照
     * @param id 稳定目标或能力标识
     */
    private ApBattle.Combatant target(ApBattle.Snapshot battle, String id) { return id == null ? null : battle.combatants().stream().filter(c -> c.id().equals(id) && c.alive()).findFirst().orElse(null); }

    /** 按参战者标识替换本场投影。
     * @param values 当前参战者列表
     * @param replacement 更新后的参战者投影
     */
    private List<ApBattle.Combatant> replace(List<ApBattle.Combatant> values, ApBattle.Combatant replacement) { return values.stream().map(c -> c.id().equals(replacement.id()) ? replacement : c).toList(); }

    /** 按实例标识查找已学技能或法术。
     * @param state 当前 AP 权威状态
     * @param id 稳定目标或能力标识
     */
    private Ability findAbility(ApState state, String id) { return state.skills().stream().filter(a -> a.id().equals(id)).findFirst().orElseGet(() -> state.spells().stream().filter(a -> a.id().equals(id)).findFirst().orElse(null)); }

    /** 读取当前装备武器的伤害加成。
     * @param state 当前 AP 权威状态
     */
    private int weaponDamage(ApState state) { return state.inventory().stream().filter(i -> i.id().equals(state.equipment().weaponId()) && "weapon".equals(i.type())).mapToInt(i -> i.weaponDamageBonus() > 0 ? i.weaponDamageBonus() : parseDamage(i.damage(), 3)).findFirst().orElse(3); }

    /** 读取当前护甲的减伤加成。
     * @param state 当前 AP 权威状态
     */
    private int armorMitigation(ApState state) { return state.inventory().stream().filter(i -> i.id().equals(state.equipment().armorId()) && "armor".equals(i.type())).mapToInt(i -> i.armorMitigationBonus()).findFirst().orElse(state.archetype().equals("swordsman") || "custom".equals(state.archetype()) ? 1 : 0); }

    /** 读取装备伤害加成，无法解析时采用基础值。
     * @param raw 物品伤害文本
     * @param fallback 基础伤害
     */
    private int parseDamage(String raw, int fallback) {
        try { return Integer.parseInt(raw == null ? "" : raw.replace("+", "").trim()); }
        catch (NumberFormatException invalid) { return fallback; }
    }

    private record PreparedBattleAction(ApBattle.Combatant actor, ApBattle.Combatant target, Ability ability, int apCost) {}

    private record DamageResult(int damage, String outcome, String description) {}
}
