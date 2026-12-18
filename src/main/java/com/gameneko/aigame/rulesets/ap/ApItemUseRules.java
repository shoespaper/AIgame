package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.StatusEffect;
import java.util.ArrayList;
import java.util.List;

/** 统一校验和计算玩家使用具体背包物品的结果，不保存状态或调用模型。 */
public final class ApItemUseRules {
    /** 阻止实例化无状态规则组件。 */
    private ApItemUseRules() {}

    /** 校验物品效果及使用条件，返回当前精确物品。
     * @param player 当前玩家
     * @param itemId 背包条目 ID
     */
    public static ApItem requireUsable(ApPlayer player, String itemId) {
        ApItem item = player.inventory().require(itemId);
        if (player.equipment().contains(itemId) && item.count() == 1) throw new IllegalArgumentException("不能消耗正在装备的最后一件物品");
        if (!item.effects().usable()) throw new IllegalArgumentException("指定物品没有已实现的主动效果");
        if (item.effects().requiresMissingHp() && player.hpCurrent() >= player.hpMax()) throw new IllegalArgumentException("生命已满，不能使用该物品");
        return item;
    }

    /** 原子计算一次扣物品和恢复结果，原玩家不变。
     * @param player 当前玩家
     * @param itemId 本次明确选择的物品 ID
     */
    public static Result use(ApPlayer player, String itemId) {
        ApItem item = requireUsable(player, itemId);
        ApPlayer next = player.recover(item.effects().hpRecovery(), item.effects().spRecovery());
        List<StatusEffect> statuses = item.effects().clearStatuses() ? new ArrayList<>() : new ArrayList<>(next.statusEffects());
        item.effects().statusApplications().forEach(status -> statuses.add(new StatusEffect(status.name(), status.duration(), status.penalty())));
        next = next.withStatuses(statuses).withInventory(player.inventory().remove(itemId, 1));
        return new Result(next, item, next.hpCurrent() - player.hpCurrent(), next.spCurrent() - player.spCurrent());
    }

    /** 保存规则结果及实际恢复量。
     * @param player 结算后的唯一玩家
     * @param item 本次消耗的物品快照
     * @param hp 实际恢复生命量
     * @param sp 实际恢复法力量
     */
    public record Result(ApPlayer player, ApItem item, int hp, int sp) {
        /** 返回可机读的物品消耗与实际恢复证据。 */
        public ApItemUseReceipt receipt() {
            long remaining = player.inventory().items().stream().filter(entry -> entry.id().equals(item.id())).mapToLong(ApItem::count).sum();
            return new ApItemUseReceipt(item.id(), item.name(), 1, hp, sp, remaining);
        }
        /** 生成与本次实际消耗、恢复量和饮食结果一致的描述。
         * @param previous 消费前的AP子系统状态，用于确定饥饿前态
         */
        public String description(ApSystems previous) {
            boolean food = item.effects().supplyUnits() > 0;
            String detail = (food ? "食用" : "使用") + "「" + item.name() + "」（ID：" + item.id() + "）×1，";
            if (item.effects().hpRecovery() > 0) detail += "实际恢复 " + hp + " 点生命。";
            if (item.effects().spRecovery() > 0) detail += "实际恢复 " + sp + " 点法力。";
            detail += "该条目本次完整消耗一份，当前背包剩余 " + receipt().remainingCount() + " 份，其他物品未消耗。";
            if (food) detail += "完成本餐进食，饥饿lv" + previous.hungerLevel() + "→lv0；不预支下一餐，也不补满当前AP。";
            if (item.effects().clearStatuses()) detail += "清除角色异常状态；非食品不会因此清除饥饿或完成本餐。";
            return detail;
        }
    }
}
