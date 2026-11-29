package com.gameneko.aigame.rulesets.ap;

import java.util.ArrayList;
import java.util.List;

/** 保存 AP 专属的任务、NPC、战斗、威胁和待确认交易状态。 */
public record ApSystems(List<ApQuest> questLog, List<ApNpc> npcs, ApBattle.Snapshot battle, int threatDays, int threatStage,
                        ApPendingExchange pendingExchange) {
    public ApSystems {
        questLog = questLog == null ? List.of() : List.copyOf(questLog);
        npcs = npcs == null ? List.of() : List.copyOf(npcs);
    }

    /** 按已选难度结算一天的威胁增长。
     * @param interval 每一级威胁增长需要的游戏天数
     * @param lastStage 最高威胁等级的序号
     */
    public ApSystems advanceThreat(long interval, int lastStage) {
        int days = threatDays + 1;
        return days >= interval ? new ApSystems(questLog, npcs, battle, 0, Math.min(lastStage, threatStage + 1), pendingExchange)
                : new ApSystems(questLog, npcs, battle, days, threatStage, pendingExchange);
    }

    /** 创建尚无规则子系统进度的新局状态。 */
    public static ApSystems empty() { return new ApSystems(List.of(), List.of(), null, 0, 0, null); }

    /** 将新发布的委托加入任务列表。
     * @param quest 待登记的任务实例
     */
    public ApSystems withQuest(ApQuest quest) {
        List<ApQuest> next = new ArrayList<>(questLog);
        next.add(quest);
        return new ApSystems(next, npcs, battle, threatDays, threatStage, pendingExchange);
    }

    /** 按实例标识更新已登记的任务。
     * @param quest 结算后的任务实例
     */
    public ApSystems replaceQuest(ApQuest quest) {
        List<ApQuest> next = questLog.stream().map(value -> value.questId().equals(quest.questId()) ? quest : value).toList();
        return new ApSystems(next, npcs, battle, threatDays, threatStage, pendingExchange);
    }

    /** 保存结算后的整个任务列表。
     * @param quests 新的任务实例列表
     */
    public ApSystems withQuests(List<ApQuest> quests) { return new ApSystems(quests, npcs, battle, threatDays, threatStage, pendingExchange); }

    /** 将新登记的 NPC 加入列表。
     * @param npc 新登记的 NPC 实例
     */
    public ApSystems withNpc(ApNpc npc) {
        List<ApNpc> next = new ArrayList<>(npcs);
        next.add(npc);
        return withNpcs(next);
    }

    /** 按实例标识替换已登记的 NPC。
     * @param npc 结算后的 NPC 实例
     */
    public ApSystems replaceNpc(ApNpc npc) { return withNpcs(npcs.stream().map(value -> value.npcId().equals(npc.npcId()) ? npc : value).toList()); }

    /** 保存结算后的整个 NPC 列表。
     * @param values 新的 NPC 实例列表
     */
    public ApSystems withNpcs(List<ApNpc> values) { return new ApSystems(questLog, values, battle, threatDays, threatStage, pendingExchange); }

    /** 保存当前战斗快照。
     * @param nextBattle 结算后的战斗快照，无战斗时可为空
     */
    public ApSystems withBattle(ApBattle.Snapshot nextBattle) { return new ApSystems(questLog, npcs, nextBattle, threatDays, threatStage, pendingExchange); }

    /** 设置或清除当前待确认的交换方案。
     * @param exchange 当前交换方案，传空表示清除
     */
    public ApSystems withPendingExchange(ApPendingExchange exchange) {
        return new ApSystems(questLog, npcs, battle, threatDays, threatStage, exchange);
    }
}
