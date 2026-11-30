package com.gameneko.aigame.rulesets.ap;

import java.util.ArrayList;
import java.util.List;

/** 保存 AP 专属的任务、NPC、战斗和待确认交易状态。
 * @param questLog 当前委托列表
 * @param npcs 已登记的 NPC 列表
 * @param battle 当前战斗快照，无战斗时可为空
 * @param pendingExchange 当前待确认交易，无待确认方案时可为空
 * @param hungry 当前是否处于自动扣粮产生的饥饿状态
 */
public record ApSystems(List<ApQuest> questLog, List<ApNpc> npcs, ApBattle.Snapshot battle,
                        ApPendingExchange pendingExchange, boolean hungry) {
    /** 复制委托与 NPC 列表，缺省时使用空列表。 */
    public ApSystems {
        questLog = questLog == null ? List.of() : List.copyOf(questLog);
        npcs = npcs == null ? List.of() : List.copyOf(npcs);
    }

    /** 创建尚无规则子系统进度的新局状态。 */
    public static ApSystems empty() { return new ApSystems(List.of(), List.of(), null, null, false); }

    /** 将新发布的委托加入任务列表。
     * @param quest 待登记的任务实例
     */
    public ApSystems withQuest(ApQuest quest) {
        List<ApQuest> next = new ArrayList<>(questLog);
        next.add(quest);
        return withQuests(next);
    }

    /** 按实例标识更新已登记的任务。
     * @param quest 结算后的任务实例
     */
    public ApSystems replaceQuest(ApQuest quest) {
        List<ApQuest> next = questLog.stream().map(value -> value.questId().equals(quest.questId()) ? quest : value).toList();
        return withQuests(next);
    }

    /** 保存结算后的整个任务列表。
     * @param quests 新的任务实例列表
     */
    public ApSystems withQuests(List<ApQuest> quests) { return new ApSystems(quests, npcs, battle, pendingExchange, hungry); }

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
    public ApSystems withNpcs(List<ApNpc> values) { return new ApSystems(questLog, values, battle, pendingExchange, hungry); }

    /** 保存当前战斗快照。
     * @param nextBattle 结算后的战斗快照，无战斗时可为空
     */
    public ApSystems withBattle(ApBattle.Snapshot nextBattle) { return new ApSystems(questLog, npcs, nextBattle, pendingExchange, hungry); }

    /** 设置或清除当前待确认的交换方案。
     * @param exchange 当前交换方案，传空表示清除
     */
    public ApSystems withPendingExchange(ApPendingExchange exchange) {
        return new ApSystems(questLog, npcs, battle, exchange, hungry);
    }

    /** 保存时段口粮结算确定的饥饿状态。
     * @param next 当前时段是否缺少口粮
     */
    public ApSystems withHunger(boolean next) { return new ApSystems(questLog, npcs, battle, pendingExchange, next); }
}
