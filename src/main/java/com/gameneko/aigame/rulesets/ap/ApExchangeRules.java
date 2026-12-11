package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.engine.ActionProtocol;
import com.gameneko.aigame.engine.RulesetResolution;
import com.gameneko.aigame.engine.EngineActionChoice.AssetExchange;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApEvent;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ExchangeWithNpc;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.InventoryPayment;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
        for (ApItem received : exchange.receive()) next = next.add(received);
        ApState settled = state.withPlayer(state.player().withInventory(next));
        AssetExchange assets = ApExchangePresentation.assets(state, settled, exchange, npc.name());
        String description = "与「" + npc.name() + "」完成交易：玩家交付" + ApExchangePresentation.describe(assets.give())
                + "；获得" + ApExchangePresentation.describe(assets.receive()) + "。本次只交接物品，不应用药品或食品效果，不再扣第二次。";
        return new RulesetResolution<>(settled, List.of(new ApEvent("npc_exchange", 1, 0, description, "player", npc.npcId(),
                null, ApExchangePresentation.details(assets, npc.npcId(), "completed", ""))));
    }
}
