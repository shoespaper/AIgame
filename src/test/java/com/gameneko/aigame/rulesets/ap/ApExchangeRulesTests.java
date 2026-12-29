package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.CharacterFixture;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.ActionSource;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.EngineActionChoice;
import com.gameneko.aigame.engine.EngineResolution;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.InventoryPayment;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.StatusEffect;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 验证药剂和食品交付、固定确认条款、整笔原子性与可机读回执。 */
class ApExchangeRulesTests {
    private final ObjectMapper mapper = new ObjectMapper();
    private ApGameEngineRuntime engine;
    private ApState initial;

    /** 建立无模板玩家和无库存人物。 */
    @BeforeEach
    void setup() throws Exception {
        engine = ApTemplateContent.builtIn(new ApTemplatePolicy(mapper).defaults());
        initial = engine.initialize(CharacterProfile.defaults(), engine.defaultInitializationAnswers(), CharacterFixture.standard());
        initial = initial.withPlayer(initial.player().withInventory(ApInventory.supplies(55, 3, 3))).withVitality(20, 7);
        initial = engine.resolve(initial, new ActionIntent("register_npc", "", List.of(text("npcId", "acen"), text("name", "阿岑"), text("npcType", "药师")))).nextState();
    }

    /** 已登记商人可直接交付此前不存在的新药，取消或确认均不触发药效。 */
    @Test
    void existingMerchantOffersNewMedicineWithoutStock() {
        ApState before = initial.withStatusEffect(new StatusEffect("疲惫", 2, "行动不便"));
        InventoryPayment coins = payment(item(before, "铜币"), 6);
        ActionIntent purchase = new ActionIntent("exchange_with_npc", "", List.of(
                text("npcId", "acen"), list("give", List.of(coins)),
                list("receive", List.of(Map.of("name", "解毒剂", "type", "consumable",
                        "count", 1, "effects", Map.of("clearStatuses", true))))));
        ApState proposed = engine.resolve(before, purchase).nextState();
        assertEquals(before.player(), proposed.player());
        assertEquals(before.npcs(), proposed.npcs());
        assertEquals("acen", proposed.systems().pendingExchange().exchange().npcId());
        assertEquals(before, choose(proposed, false).nextState());

        ApState confirmed = choose(proposed, true).nextState();
        assertNull(confirmed.systems().pendingExchange());
        assertEquals(before.npcs(), confirmed.npcs());
        assertEquals(49, confirmed.player().inventory().copper());
        assertEquals(before.statusEffects(), confirmed.statusEffects());
        assertEquals(item(before, "基础药水"), item(confirmed, "基础药水"));
        ApItem medicine = item(confirmed, "解毒剂");
        assertEquals(1, medicine.count());
        assertTrue(medicine.effects().clearStatuses());
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(confirmed,
                engine.actionChoices(proposed).getFirst().intent()));
    }

    /** 满血时也能赠药，确认才扣除，不恢复玩家生命或改变状态。 */
    @Test
    void giftIsNotSelfUse() throws Exception {
        ApState full = initial.withVitality(initial.hpMax(), initial.spMax()).withSystems(initial.systems().withMealState(1, "1:daylight", false));
        ApItem potion = item(full, "基础药水");
        ApState offered = offer(full, List.of(payment(potion, 1)), List.of());
        assertEquals(full.player(), offered.player());
        EngineActionChoice.Confirmation card = engine.actionChoices(offered).getFirst().confirmation();
        assertTrue(card.exchange().give().getFirst().effectSummary().contains("10"));
        assertEquals(2, card.exchange().give().getFirst().afterCount());
        assertTrue(card.exchange().receive().isEmpty());
        ApState reloaded = mapper.readValue(mapper.writeValueAsString(offered), ApState.class);
        assertEquals(offered, reloaded);
        EngineResolution<ApState> completed = choose(reloaded, true);
        assertEquals(2, completed.nextState().player().inventory().require(potion.id()).count());
        assertEquals(full.hpCurrent(), completed.nextState().hpCurrent());
        assertEquals(full.spCurrent(), completed.nextState().spCurrent());
        assertEquals(full.statusEffects(), completed.nextState().statusEffects());
        assertEquals(1, completed.nextState().systems().hungerLevel());
        assertNull(completed.nextState().systems().pendingExchange());
        assertEquals(offered.systems().pendingExchange().id(), ((InitializationValue.Text) completed.events().getFirst().details().get("exchangeId")).value());
        assertEquals(3, rows(completed, "give").get(0).path("beforeCount").asLong());
        assertEquals(2, rows(completed, "give").get(0).path("afterCount").asLong());
    }

    /** 药水换药膏，回执保存最终 ID 和实际两侧数量。 */
    @Test
    void barterPreservesEffectsAndOtherAssets() {
        ApItem potion = item(initial, "基础药水");
        ApItem ointment = ointment(1);
        ApState offered = offer(initial, List.of(payment(potion, 1)), List.of(ointment));
        EngineResolution<ApState> completed = choose(offered, true);
        ApState after = completed.nextState();
        assertEquals(2, after.player().inventory().require(potion.id()).count());
        assertTrue(after.player().inventory().require(rows(completed, "receive").get(0).path("itemId").asText()).effects().clearStatuses());
        assertEquals(55, after.player().inventory().copper());
        assertEquals(3, after.player().inventory().foodCount());
        assertEquals(initial.hpCurrent(), after.hpCurrent());
        assertEquals(offered.systems().pendingExchange().assets().receive().getFirst().itemId(), rows(completed, "receive").get(0).path("itemId").asText());
        assertEquals(0, rows(completed, "receive").get(0).path("beforeCount").asLong());
        assertEquals(1, rows(completed, "receive").get(0).path("afterCount").asLong());
    }

    /** 接收同质物品时合并到原标识，提案和事件不引用丢弃的临时 ID。 */
    @Test
    void receivingGiftUsesMergedId() {
        ApItem old = ointment(2);
        ApState before = initial.withPlayer(initial.player().withInventory(initial.player().inventory().add(old)));
        ApItem incoming = ointment(1);
        ApState offered = offer(before, List.of(), List.of(incoming));
        assertEquals(old.id(), offered.systems().pendingExchange().assets().receive().getFirst().itemId());
        EngineResolution<ApState> completed = choose(offered, true);
        assertEquals(3, completed.nextState().player().inventory().require(old.id()).count());
        assertEquals(old.id(), rows(completed, "receive").get(0).path("itemId").asText());
        assertEquals(2, rows(completed, "receive").get(0).path("beforeCount").asLong());
    }

    /** 购买多种食物不触发进食或饥饿解除。 */
    @Test
    void buyFoodDoesNotEatIt() {
        ApState hungry = initial.withSystems(initial.systems().withMealState(1, "1:daylight", false));
        ApState offered = offer(hungry, List.of(payment(item(hungry, "铜币"), 3)), List.of(food("面包", 2), food("肉干", 1)));
        ApState after = choose(offered, true).nextState();
        assertEquals(52, after.player().inventory().copper());
        assertEquals(6, after.player().inventory().foodCount());
        assertEquals(1, after.systems().hungerLevel());
        assertEquals(hungry.hpCurrent(), after.hpCurrent());
    }

    /** 出售食品只扣相应份数，收款并入既有铜币条目。 */
    @Test
    void sellingFoodMergesCopper() {
        ApItem food = item(initial, "干粮");
        ApItem copper = item(initial, "铜币");
        EngineResolution<ApState> completed = choose(offer(initial, List.of(payment(food, 2)), List.of(new ApItem("铜币", "currency", "", 4))), true);
        assertEquals(1, completed.nextState().player().inventory().foodCount());
        assertEquals(59, completed.nextState().player().inventory().copper());
        assertEquals(copper.id(), rows(completed, "receive").get(0).path("itemId").asText());
    }

    /** 确认卡明确显示同名药的效果，实际交付只按选择的标识。 */
    @Test
    void sameNameDifferentEffectsAreReviewable() {
        ApItem weak = new ApItem(null, "山草药剂", "consumable", 3, new ApItemEffect(5, 0, false, List.of(), 0, 0, 0), "", 0, 0);
        ApItem strong = new ApItem(null, "山草药剂", "consumable", 1, new ApItemEffect(20, 0, false, List.of(), 0, 0, 0), "", 0, 0);
        ApState state = initial.withPlayer(initial.player().withInventory(initial.player().inventory().add(weak).add(strong)));
        ApState offered = offer(state, List.of(payment(strong, 1)), List.of(ointment(1)));
        assertTrue(engine.actionChoices(offered).getFirst().confirmation().details().getFirst().value().contains("20"));
        ApState after = choose(offered, true).nextState();
        assertEquals(3, after.player().inventory().require(weak.id()).count());
        assertThrows(IllegalArgumentException.class, () -> after.player().inventory().require(strong.id()));
    }

    /** 同种物品双向交付时，两侧回执均描述整笔前后数量。
     * @param giveCount 交付一份或用尽原条目
     */
    @ParameterizedTest
    @ValueSource(ints = {1, 3})
    void bothSidesUseFinalCounts(int giveCount) {
        ApItem old = item(initial, "基础药水");
        ApItem incoming = new ApItem(null, "基础药水", "consumable", 2, ApItemEffect.potion(), "", 0, 0);
        EngineResolution<ApState> completed = choose(offer(initial, List.of(payment(old, giveCount)), List.of(incoming)), true);
        JsonNode give = rows(completed, "give").get(0);
        JsonNode receive = rows(completed, "receive").get(0);
        assertEquals(3, give.path("beforeCount").asLong());
        assertEquals(giveCount == 1 ? 4 : 0, give.path("afterCount").asLong());
        if (giveCount == 1) assertEquals(old.id(), receive.path("itemId").asText());
        else assertNotEquals(old.id(), receive.path("itemId").asText());
        assertEquals(giveCount == 1 ? 3 : 0, receive.path("beforeCount").asLong());
        assertEquals(5 - giveCount, receive.path("afterCount").asLong());
    }

    /** 取消后的前后数量相同，收到的物品不再显示为预计入包。 */
    @Test
    void cancellationHasNoAssetChange() {
        ApState offered = offer(initial, List.of(payment(item(initial, "基础药水"), 1)), List.of(ointment(1)));
        EngineResolution<ApState> cancelled = choose(offered, false);
        assertEquals(initial.player(), cancelled.nextState().player());
        assertEquals(3, rows(cancelled, "give").get(0).path("afterCount").asLong());
        assertEquals(0, rows(cancelled, "receive").get(0).path("afterCount").asLong());
        assertEquals("cancelled", ((InitializationValue.Text) cancelled.events().getFirst().details().get("stage")).value());
    }

    /** 付出条目消失时仍可读取原确认卡，确认后失效而不部分发货。 */
    @Test
    void stalePaymentExpiresWithoutBreakingCard() {
        ApItem potion = item(initial, "基础药水");
        ApState offered = offer(initial, List.of(payment(potion, 1)), List.of(ointment(1)));
        ApState missing = offered.withPlayer(offered.player().withInventory(offered.player().inventory().remove(potion.id(), 3)));
        assertEquals(potion.id(), engine.actionChoices(missing).getFirst().confirmation().exchange().give().getFirst().itemId());
        EngineResolution<ApState> expired = choose(missing, true);
        assertEquals("npc_exchange_expired", expired.events().getFirst().type());
        assertEquals(missing.player(), expired.nextState().player());
        assertNull(expired.nextState().systems().pendingExchange());
    }

    /** 后段付出非法或获得合并超限时不产生部分扣款。 */
    @Test
    void fullTradeIsAtomic() {
        ApItem potion = item(initial, "基础药水");
        ApItem food = item(initial, "干粮");
        assertThrows(IllegalArgumentException.class, () -> offer(initial, List.of(new InventoryPayment("missing-item", 1)), List.of()));
        ApItem equipped = new ApItem(initial.equipment().weaponId(), "短剑", "weapon", 1, ApItemEffect.none(), "", 0, 0);
        ApState armed = initial.withPlayer(initial.player().withInventory(initial.player().inventory().add(equipped)));
        assertThrows(IllegalArgumentException.class, () -> offer(armed, List.of(payment(equipped, 1)), List.of()));
        ApItem spare = new ApItem("短剑", "weapon", "+5", 1);
        ApState two = armed.withPlayer(armed.player().withInventory(armed.player().inventory().add(spare)));
        ApState sold = choose(offer(two, List.of(payment(spare, 1)), List.of()), true).nextState();
        assertEquals(equipped.id(), sold.equipment().weaponId());
        assertEquals(equipped, sold.player().inventory().require(equipped.id()));
        assertThrows(IllegalArgumentException.class, () -> sold.player().inventory().require(spare.id()));
        assertThrows(IllegalArgumentException.class, () -> offer(initial, List.of(payment(potion, 1), payment(food, 4)), List.of(ointment(1))));
        ApItem maximum = ointment(ApItem.MAX_COUNT);
        ApState state = initial.withPlayer(initial.player().withInventory(initial.player().inventory().add(maximum)));
        assertThrows(IllegalArgumentException.class, () -> offer(state, List.of(payment(potion, 1)), List.of(ointment(1))));
        assertEquals(3, state.player().inventory().require(potion.id()).count());
        assertEquals(ApItem.MAX_COUNT, state.player().inventory().require(maximum.id()).count());
    }

    /** 最大合法列表加上必要回执字段仍可通过通用事件边界，不复制完整状态效果。 */
    @Test
    void boundedReceiptsCoverRichItems() {
        List<ApItem> receive = new ArrayList<>();
        List<ApItemEffect.StatusApplication> statuses = new ArrayList<>();
        for (int index = 0; index < 8; index++) statuses.add(new ApItemEffect.StatusApplication("专注".repeat(50), 365, "状态说明".repeat(250)));
        receive.add(new ApItem(null, "状态药", "consumable", 1, new ApItemEffect(1, 1, true, statuses, 0, 0, 0), "", 0, 0));
        for (int index = 1; index < 8; index++) receive.add(new ApItem("材料" + index, "material", "", 1));
        EngineResolution<ApState> completed = choose(offer(initial, List.of(), receive), true);
        assertEquals(8, rows(completed, "receive").size());
        assertTrue(rows(completed, "receive").get(0).path("effectSummary").asText().length() <= 1000);
    }

    /** 交换与确认严格限制来源，战斗中不能用赠礼逃避行动消耗。 */
    @Test
    void validatesSourcesAndCombat() {
        assertThrows(IllegalArgumentException.class, () -> engine.validateActionSource(new ActionIntent("exchange_with_npc", "", List.of()), ActionSource.PLAYER_CHOICE));
        assertThrows(IllegalArgumentException.class, () -> engine.validateActionSource(new ActionIntent("confirm_npc_exchange", "x", List.of()), ActionSource.NARRATIVE_PROPOSAL));
        ApState battle = engine.resolve(initial, new ActionIntent("start_battle", "", List.of(text("monsterId", "basic_attack")))).nextState();
        assertThrows(IllegalArgumentException.class, () -> offer(battle, List.of(payment(item(battle, "基础药水"), 1)), List.of()));
    }

    /** 拒绝旧参数、重复 ID 和伪整数，不能把字符串 JSON 当作交易清单。 */
    @Test
    void strictExchangeProtocol() {
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(initial, new ActionIntent("exchange_with_npc", "", List.of(text("npcId", "acen"), text("giveItem", "药水")))));
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(initial, new ActionIntent("exchange_with_npc", "", List.of(text("npcId", "acen"), text("give", "[]"), text("receive", "[]")))));
        for (Number count : List.<Number>of(0, -1, ApItem.MAX_COUNT + 1, 1.5)) {
            assertThrows(IllegalArgumentException.class, () -> engine.resolve(initial, new ActionIntent("exchange_with_npc", "", List.of(
                    text("npcId", "acen"), list("give", List.of()), list("receive", List.of(Map.of("name", "物品", "type", "material", "count", count, "effects", Map.of())))))));
        }
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(initial, new ActionIntent("exchange_with_npc", "", List.of(
                text("npcId", "acen"), list("give", List.of()), list("receive", List.of(Map.of("name", "物品", "type", "material", "count", 1, "effects", Map.of(), "unknown", true)))))));
        ApItem potion = item(initial, "基础药水");
        assertThrows(IllegalArgumentException.class, () -> offer(initial, List.of(payment(potion, 1), payment(potion, 1)), List.of()));
        JsonNode malformed = mapper.valueToTree(List.of(Map.of("itemId", potion.id(), "count", "1")));
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(initial, new ActionIntent("exchange_with_npc", "", List.of(text("npcId", "acen"), new ActionIntent.Argument("give", new InitializationValue.ListValue(malformed)), list("receive", List.of())))));
    }

    /** 创建模型提出的实际结构化方案。
     * @param state 当前状态
     * @param give 付出清单
     * @param receive 已校验的获得描述
     */
    private ApState offer(ApState state, List<InventoryPayment> give, List<ApItem> receive) {
        List<Map<String, Object>> goods = receive.stream().map(item -> Map.<String, Object>of("name", item.name(), "type", item.type(), "count", item.count(), "effects", item.effects(), "damage", item.damage(), "weaponDamageBonus", item.weaponDamageBonus(), "armorMitigationBonus", item.armorMitigationBonus())).toList();
        return engine.resolve(state, new ActionIntent("exchange_with_npc", "", List.of(text("npcId", "acen"), list("give", give), list("receive", goods)))).nextState();
    }

    /** 执行服务器当前选项绑定的确认或取消。
     * @param state 带待确认方案的状态
     * @param confirm 是否确认
     */
    private EngineResolution<ApState> choose(ApState state, boolean confirm) { return engine.resolve(state, engine.actionChoices(state).get(confirm ? 0 : 1).intent()); }

    /** 读取事件某一侧的通用类型化列表。
     * @param result 实际结算结果
     * @param side give 或 receive
     */
    private JsonNode rows(EngineResolution<ApState> result, String side) { return ((InitializationValue.ListValue) result.events().getFirst().details().get(side)).value(); }

    /** 取已知夹具中的物品。
     * @param state 当前状态
     * @param name 精确显示名称
     */
    private ApItem item(ApState state, String name) { return state.inventory().stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow(); }
    /** 创建付出条目。
     * @param item 当前物品
     * @param count 数量
     */
    private InventoryPayment payment(ApItem item, long count) { return new InventoryPayment(item.id(), count); }
    /** 创建解状态药膏。
     * @param count 数量
     */
    private ApItem ointment(long count) { return new ApItem(null, "解毒药膏", "consumable", count, new ApItemEffect(0, 0, true, List.of(), 0, 0, 0), "", 0, 0); }
    /** 创建食品。
     * @param name 名称
     * @param count 数量
     */
    private ApItem food(String name, long count) { return new ApItem(null, name, "food", count, ApItemEffect.food(), "", 0, 0); }
    /** 创建文本参数。
     * @param name 参数名
     * @param value 文本
     */
    private ActionIntent.Argument text(String name, String value) { return new ActionIntent.Argument(name, new InitializationValue.Text(value)); }
    /** 创建原生列表参数。
     * @param name 参数名
     * @param value 可编码为列表的值
     */
    private ActionIntent.Argument list(String name, Object value) { return new ActionIntent.Argument(name, new InitializationValue.ListValue(mapper.valueToTree(value))); }
}
