package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.engine.ActionProtocol;
import com.gameneko.aigame.engine.RulesetResolution;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApEvent;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ExchangeWithNpc;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.InventoryPayment;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 原子计算已确认交易的玩家付出与获得，不维护或检查 NPC 库存。 */
final class ApExchangeRules {
    /** 阻止实例化无状态规则组件。 */
    private ApExchangeRules() {}

    /** 验证并计算完整交换结果，不修改原状态。
     * @param state 当前权威状态
     * @param exchange 经玩家确认的固定方案
     */
    static RulesetResolution<ApState, ApEvent> resolve(ApState state, ExchangeWithNpc exchange) {
        ApNpc npc = state.npcs().stream().filter(candidate -> candidate.npcId().equals(exchange.npcId())
                && candidate.status() == ApNpc.Status.ACTIVE).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("NPC 未登记或当前不可互动"));
        if (exchange.give().size() > ActionProtocol.MAX_ENTRIES || exchange.receive().size() > ActionProtocol.MAX_ENTRIES
                || exchange.give().isEmpty() && exchange.receive().isEmpty()) throw new IllegalArgumentException("交易条目数无效");
        Set<String> givenIds = new HashSet<>();
        ApInventory next = state.player().inventory();
        for (InventoryPayment payment : exchange.give()) {
            if (!givenIds.add(payment.itemId())) throw new IllegalArgumentException("同侧不能重复交付同一物品 ID");
            ApItem item = next.require(payment.itemId());
            if ((item.name().equals(state.equipment().weapon()) || item.name().equals(state.equipment().armor()))
                    && payment.count() == item.count()) throw new IllegalArgumentException("不能交出正在装备的最后一件物品");
            next = next.remove(payment.itemId(), payment.count());
        }
        String give = describeGive(state, exchange.give());
        for (ApItem received : exchange.receive()) next = next.add(received);
        ApInventory settled = next;
        String received = exchange.receive().stream().map(item -> {
            ApItem merged = settled.items().stream().filter(candidate -> candidate.sameKind(item)).findFirst().orElseThrow();
            return "「" + item.name() + "」×" + item.count() + "（ID：" + merged.id() + "）";
        }).collect(Collectors.joining("、"));
        String description = "与「" + npc.name() + "」完成交易：玩家交付" + give + "，获得" + (received.isEmpty() ? "无" : received) + "。";
        return new RulesetResolution<>(state.withPlayer(state.player().withInventory(next)),
                List.of(new ApEvent("npc_exchange", 1, description, "player", npc.npcId())));
    }

    /** 格式化玩家交付，名称来自当前背包。
     * @param state 当前背包所属的状态
     * @param payments 玩家付出清单
     */
    static String describeGive(ApState state, List<InventoryPayment> payments) {
        return payments.isEmpty() ? "无" : payments.stream().map(payment -> "「" + state.player().inventory().require(payment.itemId()).name()
                + "」×" + payment.count()).collect(Collectors.joining("、"));
    }

    /** 格式化已固定的玩家获得内容。
     * @param items 经规则校验的物品清单
     */
    static String describeReceive(List<ApItem> items) {
        return items.isEmpty() ? "无" : items.stream().map(item -> "「" + item.name() + "」×" + item.count()
                + "（恢复生命 " + item.effects().hpRecovery() + "，法力 " + item.effects().spRecovery()
                + "，补给 " + item.effects().supplyUnits() + "）").collect(Collectors.joining("、"));
    }
}
