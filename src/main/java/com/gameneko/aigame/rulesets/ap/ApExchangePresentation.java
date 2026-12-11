package com.gameneko.aigame.rulesets.ap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.engine.ActionProtocol;
import com.gameneko.aigame.engine.EngineActionChoice.AssetChange;
import com.gameneko.aigame.engine.EngineActionChoice.AssetExchange;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ExchangeWithNpc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 由 AP 权威物品生成确认卡和本次交换事实，不计算或保存第二份库存。 */
final class ApExchangePresentation {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 阻止实例化展示工具。 */
    private ApExchangePresentation() {}

    /** 按整笔交换的前后快照生成双方清单。
     * @param before 交换前状态
     * @param after 试算或提交后的完整状态
     * @param exchange 固定交换条款
     * @param counterparty 对手方显示名称
     */
    static AssetExchange assets(ApState before, ApState after, ExchangeWithNpc exchange, String counterparty) {
        List<AssetChange> give = exchange.give().stream().map(payment -> change(
                before.player().inventory().require(payment.itemId()), payment.count(), before, after)).toList();
        List<AssetChange> receive = new ArrayList<>();
        for (ApItem item : exchange.receive()) {
            ApItem finalItem = after.inventory().stream().filter(candidate -> candidate.sameKind(item)).findFirst().orElseThrow();
            receive.add(change(finalItem, item.count(), before, after));
        }
        return new AssetExchange(counterparty, give, receive);
    }

    /** 在取消或失效时保留原条款展示，但两侧数量均使用当前实际持有量。
     * @param offered 已固定的确认卡
     * @param state 当前未发生交付的状态
     */
    static AssetExchange unchanged(AssetExchange offered, ApState state) {
        return new AssetExchange(offered.counterparty(), offered.give().stream().map(item -> unchanged(item, state)).toList(),
                offered.receive().stream().map(item -> unchanged(item, state)).toList());
    }

    /** 生成可被通用事件及叙事快照直接传递的本次事实。
     * @param assets 两侧物品及前后数量
     * @param npcId 实际对手方标识
     * @param stage proposed、completed、cancelled 或 expired
     * @param exchangeId 固定方案标识，底层试算时为空字符串
     */
    static Map<String, InitializationValue> details(AssetExchange assets, String npcId, String stage, String exchangeId) {
        return Map.of("counterparty", new InitializationValue.Text(assets.counterparty()),
                "npcId", new InitializationValue.Text(npcId), "stage", new InitializationValue.Text(stage),
                "exchangeId", new InitializationValue.Text(exchangeId),
                "give", new InitializationValue.ListValue(MAPPER.valueToTree(assets.give())),
                "receive", new InitializationValue.ListValue(MAPPER.valueToTree(assets.receive())));
    }

    /** 同步描述名称、数量、效果和最终余量，供确认明细及回执复用。
     * @param items 某一侧的交付清单
     */
    static String describe(List<AssetChange> items) {
        return items.isEmpty() ? "无" : items.stream().map(item -> "「" + item.name() + "」×" + item.count()
                + (item.effectSummary().isBlank() ? "" : "（" + item.effectSummary() + "）")
                + "，背包 " + item.beforeCount() + "→" + item.afterCount()).collect(Collectors.joining("；"));
    }

    /** 统一概述已实现效果与装备属性，保持回执文本在通用协议边界内。
     * @param item 经物品协议校验的实际条目
     */
    static String effects(ApItem item) {
        ApItemEffect effect = item.effects();
        List<String> parts = new ArrayList<>();
        if (effect.hpRecovery() > 0) parts.add("使用时恢复 " + effect.hpRecovery() + " 点生命");
        if (effect.spRecovery() > 0) parts.add("使用时恢复 " + effect.spRecovery() + " 点法力");
        if (effect.clearStatuses()) parts.add("使用时清除状态");
        if (effect.supplyUnits() > 0) parts.add("每份提供 1 份补给");
        if (effect.requiresMissingHp()) parts.add("满血时不可使用");
        if (item.weaponDamageBonus() > 0) parts.add("武器伤害 +" + item.weaponDamageBonus());
        else if (!item.damage().isBlank()) parts.add("伤害 " + item.damage());
        if (item.armorMitigationBonus() > 0) parts.add("护甲减伤 +" + item.armorMitigationBonus());
        for (ApItemEffect.StatusApplication status : effect.statusApplications()) parts.add(status.name() + "·" + status.duration() + "轮");
        String text = String.join("；", parts);
        return text.length() <= ActionProtocol.MAX_TEXT ? text : text.substring(0, ActionProtocol.MAX_TEXT - 1) + "…";
    }

    /** 建立一项实际交付的变化。
     * @param item 实际付出或最终合并的物品
     * @param count 本侧交付数量
     * @param before 整笔提交前状态
     * @param after 整笔提交后状态
     */
    private static AssetChange change(ApItem item, long count, ApState before, ApState after) {
        return new AssetChange(item.id(), item.name(), item.type(), effects(item), count,
                quantity(before, item.id()), quantity(after, item.id()));
    }

    /** 保留某一条款并映射为无交付的实际数量。
     * @param item 固定方案中的条目
     * @param state 当前权威状态
     */
    private static AssetChange unchanged(AssetChange item, ApState state) {
        long count = quantity(state, item.itemId());
        return new AssetChange(item.itemId(), item.name(), item.category(), item.effectSummary(), item.count(), count, count);
    }

    /** 从唯一背包读取条目数量，用尽或尚未获得时为零。
     * @param state 权威状态
     * @param itemId 稳定物品标识
     */
    private static long quantity(ApState state, String itemId) {
        return state.inventory().stream().filter(item -> item.id().equals(itemId)).mapToLong(ApItem::count).sum();
    }
}
