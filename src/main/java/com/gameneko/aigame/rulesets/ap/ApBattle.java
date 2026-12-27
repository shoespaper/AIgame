package com.gameneko.aigame.rulesets.ap;

import java.util.Map;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/** 保存权威战斗快照、单位状态和每次结算的行动记录。 */
public final class ApBattle {
    static final int MAX_ENEMIES = 3;
    static final String UNKNOWN_SILHOUETTE = "unknown";
    private ApBattle() {}

    public enum Result { ACTIVE, VICTORY, DEFEAT, ESCAPED }

    /** 区分已由规则核心确认的战斗行动。 */
    public enum ActionKind { ATTACK, HEAVY, SPELL, SKILL, DEFEND, DODGE, ITEM, FOCUS, NARRATIVE, REST, WAIT, SPECIAL, INSPECT, CHARGE, RELEASE, RETREAT }

    /** 本场战斗的弱点发现与一次性暴击资格。 */
    public enum Weakness { UNSEEN, READY, SPENT }

    /** 已向玩家预告的敌方动作。
     * @param releaseRound 预定释放的敌方轮次，从 1 开始
     * @param releaseCost 释放需要的行动点
     * @param powerPercent 相对于普攻的威力百分比
     * @param cue 对玩家公开的蓄势征兆
     */
    public record PendingCharge(int releaseRound, int releaseCost, int powerPercent, String cue) {}

    /** 保存每名敌人的战术事实和展示外观。
     * @param silhouette 剪影类别。
     * @param weakness 玩家对敌方弱点的利用进度
     * @param chargeUsed 本场是否已经启动过一次蓄势
     * @param pendingCharge 已准备的待释放动作，可为空
     */
    public record Tactics(String silhouette, Weakness weakness, boolean chargeUsed, PendingCharge pendingCharge) {
        /** 为新遭遇创建未发现弱点且尚未蓄势的状态。@param silhouette 剪影类别 */
        static Tactics initial(String silhouette) { return new Tactics(silhouette, Weakness.UNSEEN, false, null); }

        /** 更新本场的弱点进度。
         * @param next 下一弱点状态
         */
        Tactics withWeakness(Weakness next) { return new Tactics(silhouette, next, chargeUsed, pendingCharge); }

        /** 登记或清除已确认的蓄势。
         * @param charge 准备释放的动作，清除时为空
         */
        Tactics withCharge(PendingCharge charge) { return new Tactics(silhouette, weakness, chargeUsed || charge != null, charge); }
    }

    /** 保存一场遭遇当前的权威战斗状态。
     * @param round 当前轮次，从 1 开始
     * @param turnIndex 当前行动者在行动顺序中的索引
     * @param turnOrder 战斗单位标识组成的行动顺序
     * @param combatants 当前战斗单位状态
     * @param log 已确认的战斗动作
     * @param active 战斗是否仍在进行
     * @param result 当前战斗结果
     * @param encounterName 遭遇名称
     * @param tactics 本场观察和蓄势状态
     * @param retreatOpen 遭遇开始时确认的退路是否畅通
     */
    public record Snapshot(int round, int turnIndex, List<String> turnOrder,
                           List<Combatant> combatants, List<BattleEvent> log,
                           boolean active, Result result, String encounterName, Map<String, Tactics> tactics, boolean retreatOpen) {
        public Snapshot {
            tactics = Map.copyOf(tactics);
            if (round < 1 || turnIndex < 0) throw new IllegalArgumentException("Invalid combat turn");
            turnOrder = turnOrder == null ? List.of() : List.copyOf(turnOrder);
            combatants = combatants == null ? List.of() : List.copyOf(combatants);
            log = log == null ? List.of() : List.copyOf(log);
            result = result == null ? Result.ACTIVE : result;
            encounterName = encounterName == null ? "Encounter" : encounterName;
            if (active && turnIndex >= turnOrder.size()) throw new IllegalArgumentException("Combat turn index is outside initiative order");
        }

        public Combatant combatant(String id) {
            return combatants.stream().filter(value -> value.id().equals(id)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Unknown combatant: " + id));
        }

        /** 从本场已确认行动判断是否解锁战场机会，回溯后随日志恢复。 */
        public boolean surveyed() {
            return log.stream().anyMatch(event -> event.action() == ActionKind.INSPECT && "player".equals(event.actorId()));
        }

        /** 判断指定敌人是否已经被重点观察。@param enemyId 场内敌人唯一标识 */
        public boolean inspected(String enemyId) {
            return log.stream().anyMatch(event -> event.action() == ActionKind.INSPECT
                    && "player".equals(event.actorId()) && enemyId.equals(event.targetId()));
        }

        /** 目标受创或改变姿态后可以复查，避免原地反复观察同一目标。@param enemyId 敌人实例标识 */
        public boolean canInspect(String enemyId) {
            for (BattleEvent event : log.reversed()) {
                if (enemyId.equals(event.targetId())) {
                    if (event.action() == ActionKind.INSPECT) return false;
                    if (event.damage() > 0) return true;
                }
                if (enemyId.equals(event.actorId()) && switch (event.action()) {
                    case CHARGE, RELEASE, DODGE, DEFEND -> true;
                    default -> false;
                }) return true;
            }
            return true;
        }

        public Combatant currentActor() { return combatant(turnOrder.get(turnIndex)); }

        /** 保留遭遇标识信息并替换战斗结算后的状态。
         * @param nextRound 结算后的轮次
         * @param nextTurnIndex 结算后行动者索引
         * @param nextCombatants 结算后的战斗单位
         * @param nextLog 累积的确认动作
         * @param nextActive 结算后战斗是否仍在进行
         * @param nextResult 结算后的战斗结果
         * @param nextTactics 更新后的观察和蓄势状态
         */
        public Snapshot with(int nextRound, int nextTurnIndex, List<Combatant> nextCombatants,
                             List<BattleEvent> nextLog, boolean nextActive, Result nextResult, Map<String, Tactics> nextTactics) {
            Map<String, Tactics> remaining = new HashMap<>(nextTactics);
            for (Combatant unit : nextCombatants) {
                if (!nextActive || !unit.alive()) remaining.computeIfPresent(unit.id(), (id, value) -> value.withCharge(null));
            }
            List<Combatant> units = nextActive ? nextCombatants : nextCombatants.stream().map(Combatant::afterBattle).toList();
            return new Snapshot(nextRound, nextTurnIndex, turnOrder, units, nextLog,
                    nextActive, nextResult, encounterName, remaining, retreatOpen);
        }
    }

    public record Combatant(String id, String name, boolean player, String monsterType,
                            int hp, int maxHp, int sp, int maxSp, int power, int mitigation,
                            int speed, int maxAp, int currentAp, int guard, int exposedRounds,
                            boolean defending, boolean dodging, List<CombatStatus> statuses,
                            long experienceReward, long copperReward, List<ApItem> lootItems,
                            Set<String> usedAbilities) {
        public Combatant {
            if (id == null || id.isBlank() || name == null || name.isBlank()) throw new IllegalArgumentException("Combatant identity is required");
            if (maxHp <= 0 || hp < 0 || hp > maxHp || sp < 0 || sp > maxSp || power < 0 || maxAp < 0
                    || currentAp < 0 || currentAp > maxAp || mitigation < 0 || guard < 0 || exposedRounds < 0) {
                throw new IllegalArgumentException("Invalid combatant values");
            }
            monsterType = monsterType == null ? "" : monsterType;
            statuses = statuses == null ? List.of() : List.copyOf(statuses);
            lootItems = lootItems == null ? List.of() : List.copyOf(lootItems);
            usedAbilities = usedAbilities == null ? Set.of() : Set.copyOf(usedAbilities);
        }

        public boolean alive() { return hp > 0; }

        /** 替换当前行动点并沿用行动点上下限。
         * @param ap 结算后的行动点
         */
        Combatant withAp(int ap) {
            return update(hp, sp, power, mitigation, ap, guard, exposedRounds, defending, dodging, statuses, usedAbilities);
        }

        /** 调整状态恢复后的AP上限，保留当前AP，不凭空补满。
         * @param limit 当前规则确认的正整数有效上限
         */
        Combatant withApLimit(int limit) {
            return new Combatant(id, name, player, monsterType, hp, maxHp, sp, maxSp, power, mitigation, speed,
                    limit, Math.min(currentAp, limit), guard, exposedRounds, defending, dodging, statuses,
                    experienceReward, copperReward, lootItems, usedAbilities);
        }

        /** 保存战斗单位当前的战斗状态列表。
         * @param next 当前有效状态
         */
        Combatant withStatuses(List<CombatStatus> next) {
            return update(hp, sp, power, mitigation, currentAp, guard, exposedRounds, defending, dodging, next, usedAbilities);
        }

        /** 清理已结束战斗的临时状态并保留结算后的资源和奖励。 */
        private Combatant afterBattle() {
            return update(hp, sp, power, mitigation, currentAp, 0, 0, false, false, List.of(), usedAbilities);
        }

        /** 用一次结算后的数值更新战斗单位，归一化各资源的边界。
         * @param nextHp 生命点数
         * @param nextSp 法力点数
         * @param nextPower 普通攻击威力
         * @param nextMitigation 减伤点数
         * @param nextAp 剩余行动点
         * @param nextGuard 临时防护点数
         * @param nextExposed 破绽剩余轮数
         * @param nextDefending 是否处于主动防御状态
         * @param nextDodging 是否处于闪避状态
         * @param nextStatuses 当前战斗状态列表
         * @param nextUsed 当前战斗中已使用的限次能力标识
         */
        public Combatant update(int nextHp, int nextSp, int nextPower, int nextMitigation,
                                int nextAp, int nextGuard, int nextExposed, boolean nextDefending,
                                boolean nextDodging, List<CombatStatus> nextStatuses, Set<String> nextUsed) {
            return new Combatant(id, name, player, monsterType, Math.max(0, Math.min(maxHp, nextHp)), maxHp,
                    Math.max(0, Math.min(maxSp, nextSp)), maxSp, Math.max(0, nextPower),
                    Math.max(0, nextMitigation), speed, maxAp, Math.max(0, Math.min(maxAp, nextAp)),
                    Math.max(0, nextGuard), Math.max(0, nextExposed), nextDefending, nextDodging,
                    nextStatuses, experienceReward, copperReward, lootItems, nextUsed);
        }
    }

    public record CombatStatus(String name, String effect, int amount, int duration) {
        public CombatStatus {
            name = name == null ? "effect" : name;
            effect = effect == null ? "" : effect;
            if (duration == 0) throw new IllegalArgumentException("Combat status duration must not be zero");
        }
    }

    /** 记录单次已确认战斗动作，与后续敌方行动分开。
     * @param round 行动所在轮次，从一开始
     * @param actorId 行动者稳定标识
     * @param action 战斗动作类型
     * @param targetId 目标稳定标识
     * @param apCost 实际行动点消耗
     * @param spCost 实际法力消耗
     * @param power 实际攻击强度
     * @param damage 实际造成伤害
     * @param healing 实际恢复生命
     * @param outcome 判定结果
     * @param effect 效果展示名称
     * @param itemUse 物品使用证据，其余动作为空
     */
    public record BattleEvent(int round, String actorId, ActionKind action, String targetId,
                              int apCost, int spCost, int power, int damage, int healing,
                              String outcome, String effect, ApItemUseReceipt itemUse) {
        /** 校验战斗日志数值，物品使用证据可为空。 */
        public BattleEvent {
            if (round < 1 || apCost < 0 || spCost < 0 || damage < 0 || healing < 0) {
                throw new IllegalArgumentException("Invalid battle event values");
            }
            outcome = outcome == null ? "" : outcome;
            effect = effect == null ? "" : effect;
        }
    }
}
